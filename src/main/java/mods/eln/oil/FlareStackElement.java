package mods.eln.oil;

import mods.eln.fluid.FluidSpecies;
import mods.eln.fluid.FuelRegistry;
import mods.eln.i18n.I18N;
import mods.eln.misc.Direction;
import mods.eln.misc.LRDU;
import mods.eln.node.NodePeriodicPublishProcess;
import mods.eln.node.transparent.TransparentNode;
import mods.eln.node.transparent.TransparentNodeDescriptor;
import mods.eln.node.transparent.TransparentNodeElement;
import mods.eln.sim.ElectricalLoad;
import mods.eln.sim.ThermalLoad;
import mods.eln.sim.fluid.EaUnits;
import mods.eln.sim.fluid.FluidDevice;
import mods.eln.sim.fluid.FluidNode;
import mods.eln.sim.fluid.SpeciesRegistry;
import mods.eln.sim.fluid.Water;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;

import java.io.DataOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * FlareStackDescriptor: a fluid node behind its front flange (EA pipes, half way up the block). Its tip burns all the gas
 * pushed out of it (steam and air just go up the stack), and its bottom liquid layer at up to BURN_RATE mB/s (water
 * boils away). Its tip is a relief vent inside the fluid step, holding the vessel at the air's pressure plus
 * FluidDevice.Vent.BREATHE_PA (its float shuts it when the liquid nears the top); a vacuum breaker lets air in as it
 * burns liquid down. Tells the client what burns, for the visuals. (The tip once let the gas over the air's pressure out
 * between fluid steps: beside a network stepped in the background it read a pressure one step old, vented every other
 * step, and each vent was a shock its network took the solver's whole iteration limit to absorb.)
 */
public class FlareStackElement extends TransparentNodeElement implements FluidDevice {
    /** Its vessel (mB of liquid's volume, as its old tank) and its height in the block (m); the flange half way up. */
    public static final double VESSEL_MB = FlareStackDescriptor.TANK_MB;
    static final double VESSEL_M3 = VESSEL_MB * EaUnits.KG_PER_MB_WATER / Water.RHO_L, VESSEL_H = 1.0, FLANGE_Y = 0.5;
    /**
     * Its flange's conductance (as the oil devices' ports), the vacuum breaker's (small: a vent, not an opening), and the
     * tip's: a relief vent holding the vessel at the air's pressure plus BREATHE_PA inside the fluid step, wide enough for
     * a plant's flues (300 Pa over passes some 20 g/s of flue gas).
     */
    static final double PORT_K = 6e-11, TIP_K = 1e-11, TIP_RELIEF_K = 1e-9;
    /** The liquid share of the vessel at which the gas vent's float has shut (it closes over the 2 % under it). */
    static final double FLOAT_SHUT = 0.97;

    public FluidNode vessel;
    private FluidDevice.Vent tip, airIn;
    /** Its fluid capability (buckets, other mods' pipes): a view of the vessel. */
    private final mods.eln.fluid.NodeFluidView view = new mods.eln.fluid.NodeFluidView(new mods.eln.fluid.NodeFluidView.Spec().intake().liquidShare(0.95));

    /** A save's vessel, or an old save's tank and its flange's PortBridge stub, put into the vessel when it is made. */
    private double[] loaded, legacyStub;
    private net.neoforged.neoforge.fluids.FluidStack legacyTank;

    public double burnRate;   // mB/s, averaged over whole seconds
    double carry, meterBurnt, meterTime;
    /** What it burnt (kg) since it was made: gas, and liquid (tests weigh it against what went in). */
    public double gasBurntKg, liquidBurntKg;
    String burning = "";
    /**
     * What it burns or lets off most of, as the client is told ("" for nothing), and whether that goes up without a
     * flame (Baughn 2026-11-11: the flare shouldn't "burn" water; 2026-11-13: a flue's smoke goes up as smoke): a
     * plume, and no "Burning" line.
     */
    public String burning() {
        return burning;
    }

    public boolean plume() {
        return !burning.isEmpty() && !mods.eln.anim.Plume.burnt(burning).flame();
    }

    public FlareStackElement(TransparentNode node, TransparentNodeDescriptor d) {
        super(node, d);
        slowProcessList.add(new NodePeriodicPublishProcess(node, 1, 0.5));
    }

    @Override
    public Object fluidLevel() {
        return node.coordonate.dimention;
    }

    /** Its flange's name (the HUD line). */
    static final String INLET_LABEL = I18N.tr("Flare inlet");

    @Override
    public List<FluidPort> fluidPorts() {
        if (vessel == null) return List.of();
        int face = front.toEnumFacing().get3DDataValue();
        return List.of(new FluidPort(vessel, node.coordonate.pos().asLong(), face, FLANGE_Y / VESSEL_H, PORT_K, TankElement.sideSpot(face, 8)).labelled(INLET_LABEL));
    }

    @Override
    public List<FluidDevice.Vent> fluidVents() {
        if (tip == null) return List.of();
        return List.of(tip, airIn);
    }

    /**
     * Set the tip's two vents: the relief vent's float (shut as the liquid nears the top) and set point, the air-in vent
     * opening as the vessel falls BREATHE_PA under the air. The relief regulator opens some 500 Pa over the air (its
     * smoothing, Network.REG_W of the set point) and passes a plant's flue gas a few hundred Pa above that.
     */
    private void setTip(FluidNode v) {
        double dp = v.P() - Water.P_ATM;
        tip.open = Math.max(0, Math.min(1, (FLOAT_SHUT - v.liquidVolume() / v.volume) / 0.02));
        tip.setPa = Water.P_ATM + FluidDevice.Vent.BREATHE_PA;
        airIn.open = FluidDevice.Vent.breatheIn(dp);
    }

    @Override
    public void beforeFluidStep(double dt) {
        if (vessel == null) return;
        view.sync(vessel, mods.eln.sim.Ambient.kelvin(node.coordonate));
        burn(vessel, dt);
        setTip(vessel);
    }

    @Override
    public void afterFluidStep(double dt) {
        if (vessel == null) return;
        tipped(dt);
        view.show(vessel);
    }

    /** What went out of the tip in this step (its edge's flows over the tick), each species by its share; what burns, burns. */
    private double tipMb;
    private int tipMost = -1;
    private double tipMostMb;

    /** Its tip's relief vent's edge (tests), or null before its network is built. */
    public mods.eln.sim.fluid.FluidEdge tipEdge() {
        return tip == null ? null : tip.edge;
    }

    private void tipped(double dt) {
        tipMb = 0;
        tipMost = -1;
        tipMostMb = 0;
        if (tip == null || tip.edge == null || tip.edge.fSpecies == null) return;
        double[] f = tip.edge.fSpecies;
        for (int id = 0; id < f.length; id++) {
            double kg = f[id] * dt;
            if (!(kg > 0) || id == SpeciesRegistry.AIR) continue;
            double per = FluidSpecies.kgPerMb(id, true);
            if (id != SpeciesRegistry.WATER) gasBurntKg += kg;
            tipMb += kg / per;
            if (kg / per > tipMostMb) {
                tipMost = id;
                tipMostMb = kg / per;
            }
        }
    }

    /**
     * Before a step: count what went out of its tip in the last one (tipped: what burns, burns; steam and air just go
     * up), then burn up to BURN_RATE x dt mB of the bottom liquid layer whole, between steps (drainLayer: every species
     * in it by its share; water just boils away up the stack).
     */
    void burn(FluidNode v, double dt) {
        double budget = FlareStackDescriptor.BURN_RATE * dt + carry, start = budget;
        int most = -1;
        boolean mostVapour = false;
        double mostMb = 0;
        // (its tip: the gas over the air's pressure leaves by it inside the fluid step, a relief vent; what went out in the
        // last step is counted here, steam and air going up the stack unburnt)
        double gasMb = tipMb;
        if (tipMost >= 0) {
            most = tipMost;
            mostVapour = true;
            mostMb = tipMostMb;
        }
        int id = bottomLayer(v);
        if (id >= 0 && budget > 0) {
            double per = FluidSpecies.kgPerMb(id, false);
            double kg = id == SpeciesRegistry.WATER ? v.mLiquid() : EaUnits.layerLiquid(v, id);
            double mb = Math.min(budget, kg / per);
            double got = id == SpeciesRegistry.WATER ? EaUnits.drainLiquid(v, mb * per) : EaUnits.drainLayer(v, id, mb * per);
            liquidBurntKg += got;
            mb = got / per;
            budget -= mb;
            if (mb > mostMb) { most = id; mostVapour = false; mostMb = mb; }
        }
        double burnt = start - budget + gasMb;
        // (a fraction of a mB carries to the next step only while it burns: an empty flare doesn't save up)
        carry = start - budget > 0 ? Math.min(1, budget) : 0;
        meterBurnt += burnt;
        meterTime += dt;
        if (meterTime >= 1) {
            burnRate = meterBurnt / meterTime;
            meterBurnt = 0;
            meterTime = 0;
        }
        String what = most < 0 || mostMb < 1e-3 ? "" : name(most, mostVapour);
        if (!what.equals(burning)) {
            burning = what;
            needPublish();
        }
    }

    /**
     * The fluid name of species id in that phase (or its other phase's: gasoline vapour burns as gasoline); a species
     * without a fluid (flue gas) goes by its key's path.
     */
    static String name(int id, boolean vapour) {
        var f = FluidSpecies.fluid(id, vapour);
        if (f == null) f = FluidSpecies.fluid(id, !vapour);
        if (f != null) return FuelRegistry.INSTANCE.fluidName(f);
        String key = SpeciesRegistry.get().byId(id).key;
        return key.substring(key.indexOf(':') + 1);
    }

    /** The bottom liquid layer's main species (-1: none; a layer under a milligram doesn't count). */
    static int bottomLayer(FluidNode v) {
        for (int l = 0; l < v.layers(); l++) {
            int best = -1;
            double most = 0, total = 0;
            for (int id = 0; id < v.speciesBound(); id++)
                if (v.layerOf(id) == l) {
                    total += v.liquid(id);
                    if (v.liquid(id) > most) {
                        best = id;
                        most = v.liquid(id);
                    }
                }
            if (total > 1e-6) return best;
        }
        return -1;
    }

    /** Put mB of fluid into its vessel at the ambient, as a bucket would (a mixture alias dead: crude as its cuts). */
    public void putFluid(net.minecraft.world.level.material.Fluid fluid, int mB) {
        if (vessel == null) return;
        var ph = FluidSpecies.of(fluid);
        if (ph == null) return;
        EaUnits.add(vessel, ph.id(), mB * FluidSpecies.kgPerMb(ph.id(), ph.vapour()), mods.eln.sim.Ambient.kelvin(node.coordonate), ph.vapour());
        view.show(vessel);
    }

    /** Its liquid (mB of liquid's volume). */
    public double liquidMb() {
        return vessel == null ? 0 : vessel.liquidVolume() * Water.RHO_L / EaUnits.KG_PER_MB_WATER;
    }

    @Override
    public void connectJob() {
        super.connectJob();
        if (vessel != null) mods.eln.fluid.FluidWorld.add(this);
    }

    @Override
    public void disconnectJob() {
        super.disconnectJob();
        mods.eln.fluid.FluidWorld.remove(this);
    }

    @Override
    public void networkSerialize(DataOutputStream stream) {
        super.networkSerialize(stream);
        try {
            stream.writeUTF(burning);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    @Override
    public ElectricalLoad getElectricalLoad(Direction side, LRDU lrdu) {
        return null;
    }

    @Override
    public ThermalLoad getThermalLoad(Direction side, LRDU lrdu) {
        return null;
    }

    @Override
    public int getConnectionMask(Direction side, LRDU lrdu) {
        return 0;
    }

    @Override
    public String multiMeterString(Direction side) {
        return "";
    }

    @Override
    public String thermoMeterString(Direction side) {
        return null;
    }

    @Override
    public void initialize() {
        makeVessel(mods.eln.sim.Ambient.kelvin(node.coordonate));
        connect();
    }

    /** The vessel, from its save, or an old save's tank and stub, or air at the ambient. */
    private void makeVessel(double amb) {
        FluidNode v = new FluidNode(VESSEL_M3, node.coordonate.y, VESSEL_H, false);
        if (loaded != null) {
            mods.eln.fluid.FluidSaves.restore(v, loaded);
            v.update();
        } else {
            v.fill(0, Water.P_ATM, amb);
            if (legacyTank != null && !legacyTank.isEmpty()) {
                var ph = FluidSpecies.of(legacyTank.getFluid());
                if (ph != null) EaUnits.add(v, ph.id(), legacyTank.getAmount() * FluidSpecies.kgPerMb(ph.id(), ph.vapour()), amb, ph.vapour());
            }
            if (legacyStub != null) {
                FluidNode stub = new FluidNode(mods.eln.fluid.PortBridge.STUB_VOLUME, 0, 0.1, false);
                mods.eln.fluid.FluidSaves.restore(stub, legacyStub);
                stub.update();
                if (stub.mWater > 0) EaUnits.add(v, SpeciesRegistry.WATER, stub.mWater, amb, false);
                var reg = SpeciesRegistry.get();
                for (int j = 2; j < stub.speciesBound(); j++) {
                    double m = stub.liquid(j) + stub.vapour(j);
                    if (m > 0) EaUnits.add(v, j, m, amb, reg.byId(j).gas());
                }
            }
        }
        loaded = null;
        legacyTank = null;
        legacyStub = null;
        vessel = v;
        tip = new FluidDevice.Vent(v, 1.0, TIP_RELIEF_K);
        tip.setPa = Water.P_ATM + FluidDevice.Vent.BREATHE_PA;
        tip.gasOnly = true;
        airIn = new FluidDevice.Vent(v, 1.0, TIP_K);
        airIn.inward = true;
        setTip(v);
        view.show(v);
    }

    @Override
    public boolean onBlockActivated(Player player, Direction side, float vx, float vy, float vz) {
        return false;
    }

    @Override
    public Object getFluidHandler() {
        return view;
    }

    @Override
    public void writeToNBT(CompoundTag nbt) {
        super.writeToNBT(nbt);
        if (vessel != null) {
            mods.eln.fluid.FluidWorld.writeBackOf(vessel);
            mods.eln.fluid.FluidSaves.put(nbt, "vessel", vessel);
        }
        nbt.putDouble("carry", carry);
    }

    @Override
    public void readFromNBT(CompoundTag nbt) {
        super.readFromNBT(nbt);
        loaded = mods.eln.fluid.FluidSaves.array(nbt, "vessel");
        if (loaded == null) {
            // (an old save: its 4-bucket fluid tank and its flange's PortBridge stub go into the vessel when it is made)
            var old = new mods.eln.fluid.ElementFluidHandler(FlareStackDescriptor.TANK_MB);
            old.readFromNBT(nbt, "tank");
            legacyTank = old.getFluid().copy();
            legacyStub = mods.eln.fluid.FluidSaves.array(nbt, "inlet");
        }
        carry = nbt.getDoubleOr("carry", 0.0);
    }

    @Override
    public Map<String, String> getWaila() {
        var info = mods.eln.compat.jade.ProbeLines.of();
        if (!plume()) info.headline(I18N.tr("Burning"), String.format("%.0f mB/s", burnRate));
        else if (mods.eln.anim.Plume.burnt(burning) == mods.eln.anim.Plume.STEAM)
            info.headline(I18N.tr("Boiling off"), String.format(I18N.tr("%.0f mB/s water"), burnRate));
        else info.headline(I18N.tr("Venting"), String.format(I18N.tr("%.0f mB/s smoke"), burnRate));
        if (vessel != null) {
            info.headline(I18N.tr("Contents"), EaUnits.composition(vessel));
            info.headline(I18N.tr("Tank"), mods.eln.sim.fluid.EaUnits.tank(liquidMb(), VESSEL_MB));
        }
        return info;
    }
}
