package mods.eln.oil;

import mods.eln.fluid.FluidWorld;
import mods.eln.i18n.I18N;
import mods.eln.misc.Direction;
import mods.eln.misc.LRDU;
import mods.eln.misc.Utils;
import mods.eln.node.NodeBase;
import mods.eln.node.NodePeriodicPublishProcess;
import mods.eln.node.transparent.TransparentNode;
import mods.eln.node.transparent.TransparentNodeDescriptor;
import mods.eln.node.transparent.TransparentNodeElement;
import mods.eln.sim.ElectricalLoad;
import mods.eln.sim.ThermalLoad;
import mods.eln.sim.fluid.EaUnits;
import mods.eln.sim.fluid.FluidDevice;
import mods.eln.sim.fluid.FluidEdge;
import mods.eln.sim.fluid.FluidNode;
import mods.eln.sim.fluid.Water;
import mods.eln.sim.mna.component.Resistor;
import mods.eln.sim.nbt.NbtElectricalGateInput;
import mods.eln.sim.nbt.NbtElectricalLoad;
import net.minecraft.nbt.CompoundTag;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * InlinePumpDescriptor: an inlet and an outlet node (small, lumped into the pipes on them) and a one-way link between
 * them with the pump's head as its boost, as the condenser's condensate pump (CondenserElement). Each fluid step sets
 * its speed (signal x supply), head and opening; the electrical load draws the power for what it moved.
 */
public class InlinePumpElement extends TransparentNodeElement implements FluidDevice, mods.eln.node.PoweredDevice {
    final InlinePumpDescriptor desc;
    public static final double NODE_VOLUME = 0.00002, PORT_K = BoilerElement.PORT_K;
    /** The height of its line (voxels): low, as the tanks' low ports. */
    public static final int LINE_Y = 4;
    public final NbtElectricalLoad load = new NbtElectricalLoad("load");
    public final Resistor resistor = new Resistor(load, null);
    /** The resistor follows the demand averaged over a second (it hunts with the flow). */
    final mods.eln.sim.AveragedDraw draw = new mods.eln.sim.AveragedDraw(resistor);
    public final NbtElectricalGateInput speed = new NbtElectricalGateInput("speed");
    public FluidNode inlet, outlet;
    private double[] loadedIn, loadedOut;
    private Link pump, purge;
    private List<FluidPort> ports = List.of();
    /** Speed now (0..1), cavitating, the water moved (kg/s, averaged) and the power wanted (W). */
    public double share;
    public boolean cavitating, gasBound, steamBound;
    public double kgPerS, wantW;
    double meterKg, meterTime;
    public double totalKg;

    public InlinePumpElement(TransparentNode node, TransparentNodeDescriptor d) {
        super(node, d);
        desc = (InlinePumpDescriptor) d;
        electricalLoadList.add(load);
        electricalLoadList.add(speed);
        electricalComponentList.add(resistor);
        slowProcessList.add(new NodePeriodicPublishProcess(node, 2, 1));
    }

    /** Its speed now (0..1): the signal (or full, with none) as far as the supply allows. */
    double speedNow() {
        double signal = speed.normalizedOr(1);
        return Math.max(0, Math.min(1, signal)) * Math.max(0, Math.min(1, load.getU() / desc.nominalU));
    }

    /** Is its inlet gas-bound (mostly air or steam: an unprimed line)? */
    static boolean gasBound(FluidNode in) {
        return in.mLiquid() / Water.RHO_L / in.volume < InlinePumpDescriptor.MIN_LIQUID;
    }

    /** Is its inlet water too close to boiling (under NPSH_PA over its vapour pressure)? */
    static boolean cavitates(FluidNode in) {
        return in.P() - Water.psat(in.T()) < InlinePumpDescriptor.NPSH_PA;
    }

    @Override
    public void beforeFluidStep(double dt) {
        if (pump == null) return;
        share = speedNow();
        boolean was = cavitating;
        var in = FluidWorld.nodeFor(inlet);
        // gas at its inlet (air, or steam): it moves it as it moves water, with its full head (Baughn 2026-11-15: "as
        // implausible as it may be, I think it ought to work equally well on gas and liquid"; the core's anyPhase pump).
        // Water too close to boiling at its inlet still cavitates, a vapour lock: it moves next to nothing
        boolean gas = share > 0.05 && gasBound(in);
        gasBound = gas;
        steamBound = gas && in.pVapour() > 0.5 * in.P();   // (the gas is its own vapour: Jade says steam)
        cavitating = share > 0.05 && !gas && cavitates(in);
        // (the affinity laws: flow with the speed, head with its square; cavitating, a vapour lock passes next to nothing)
        pump.speed = cavitating ? 0.05 * share : share;
        pump.h0 = Math.max(1, (cavitating ? 0.02 : 1) * InlinePumpDescriptor.HEAD_PA * share * share);
        // (gas-bound: its casing vent passes the gas at the top on too, so the water behind it comes in)
        purge.open = gas ? share : 0;
        purge.boost = 0.02 * InlinePumpDescriptor.HEAD_PA * share * share;
        if (was != cavitating) needPublish();
    }

    @Override
    public void afterFluidStep(double dt) {
        if (pump == null) return;
        double kg = pump.edge == null ? 0 : Math.max(0, pump.edge.fLiquid);   // (kg/s this step)
        totalKg += kg * dt;
        meterKg += kg * dt;
        meterTime += dt;
        if (meterTime >= 1) {
            kgPerS = meterKg / meterTime;
            meterKg = meterTime = 0;
            needPublish();
        }
        // the power for what it moved (hydraulic / efficiency), plus its idling, at its speed
        // (the core's pump put that power into the fluid: the hydraulic power over its efficiency)
        double shaft = pump.edge == null ? 0 : Math.max(0, pump.edge.work);
        wantW = share <= 0.01 ? 0 : Math.min(1.2 * InlinePumpDescriptor.NOMINAL_P, shaft + InlinePumpDescriptor.IDLE_W * share);
        double u = load.getU();
        draw.step(wantW, u, dt);
        if (cavitating && node.coordonate.world() instanceof net.minecraft.server.level.ServerLevel sl && sl.getGameTime() % 8 == 0)
            sl.playSound(null, node.coordonate.pos(), mods.eln.sound.ElnSounds.event("eln:pump_cavitation"), net.minecraft.sounds.SoundSource.BLOCKS,
                0.5f, 0.9f + 0.2f * (float) Math.random());   // (the rattle of cavitation)
    }

    @Override
    public Object fluidLevel() {
        return node.coordonate.dimention;
    }

    @Override
    public List<FluidPort> fluidPorts() {
        return ports;
    }

    @Override
    public List<Link> fluidLinks() {
        return pump == null ? List.of() : List.of(pump, purge);
    }

    void makePorts() {
        long at = node.coordonate.pos().asLong();
        // (low on its flanks, LINE_Y voxels up: a pump wants its suction flooded, so it sits under what it draws from)
        int in = front.left().toEnumFacing().get3DDataValue(), out = front.right().toEnumFacing().get3DDataValue();
        ports = List.of(new FluidPort(inlet, at, in, 0.5, PORT_K, mods.eln.oil.TankElement.sideSpot(in, LINE_Y)).labelled(I18N.tr("Suction")),   // in: its left flank
            new FluidPort(outlet, at, out, 0.5, PORT_K, mods.eln.oil.TankElement.sideSpot(out, LINE_Y)).labelled(I18N.tr("Discharge")));           // out: its right
    }

    @Override
    public void connectJob() {
        super.connectJob();
        if (inlet != null) {
            makePorts();
            FluidWorld.add(this);
        }
    }

    @Override
    public void disconnectJob() {
        super.disconnectJob();
        FluidWorld.remove(this);
    }

    @Override
    public void initialize() {
        desc.cable.applyTo(load);
        var c = node.coordonate;
        inlet = node(loadedIn);
        outlet = node(loadedOut);
        // (a centrifugal pump in the fluid core's solve: its rated flow with no head against it, none at the shut-off)
        pump = new Link(inlet, 0, outlet, 0, PORT_K).pump(InlinePumpDescriptor.RATED_KG_PER_S, InlinePumpDescriptor.HEAD_PA);
        pump.anyPhase = true;   // (its head on gas as on water)
        pump.eta = InlinePumpDescriptor.EFFICIENCY;
        pump.speed = 0;
        purge = new Link(inlet, 1.0, outlet, 0.5, InlinePumpDescriptor.RATED_KG_PER_S / InlinePumpDescriptor.HEAD_PA * Water.MU_L / Water.RHO_L)
            .kind(FluidEdge.Kind.CHECK);
        purge.open = 0;
        makePorts();
        connect();
    }

    private FluidNode node(double[] saved) {
        FluidNode n = new FluidNode(NODE_VOLUME, node.coordonate.y, 0.25, false);
        n.lumpable = true;
        n.resistance = 1 / PORT_K;
        if (saved != null) {
            mods.eln.fluid.FluidSaves.restore(n, saved);
            n.update();
        } else n.fill(0, Water.P_ATM, mods.eln.sim.Ambient.kelvin(node.coordonate));
        return n;
    }

    @Override
    public ElectricalLoad getElectricalLoad(Direction side, LRDU lrdu) {
        if (lrdu != LRDU.Down) return null;
        return side == front ? load : side == front.back() ? speed : null;
    }

    @Override
    public String portLabel(Direction side, LRDU lrdu, int leftward) {
        return lrdu == LRDU.Down && side == front.back() ? I18N.tr("Speed (signal input)") : null;
    }

    @Override
    public ThermalLoad getThermalLoad(Direction side, LRDU lrdu) {
        return null;
    }

    @Override
    public int getConnectionMask(Direction side, LRDU lrdu) {
        if (lrdu != LRDU.Down) return 0;
        return side == front ? NodeBase.maskElectricalPower : side == front.back() ? NodeBase.maskElectricalInputGate : 0;
    }

    @Override
    public String multiMeterString(Direction side) {
        return Utils.plotUIP(load.getU(), load.getCurrent());
    }

    @Override
    public String thermoMeterString(Direction side) {
        return "";
    }

    @Override
    public boolean onBlockActivated(net.minecraft.world.entity.player.Player player, Direction side, float vx, float vy, float vz) {
        return false;
    }

    @Override
    public void networkSerialize(java.io.DataOutputStream stream) {
        super.networkSerialize(stream);
        try {
            stream.writeFloat((float) share);
            stream.writeBoolean(cavitating);
        } catch (java.io.IOException e) {
            e.printStackTrace();
        }
    }

    @Override
    public void writeToNBT(CompoundTag nbt) {
        super.writeToNBT(nbt);
        save(nbt, "inlet", inlet);
        save(nbt, "outlet", outlet);
    }

    private static void save(CompoundTag nbt, String key, FluidNode n) {
        if (n == null) return;
        mods.eln.fluid.FluidSaves.put(nbt, key, n);
    }

    @Override
    public void readFromNBT(CompoundTag nbt) {
        super.readFromNBT(nbt);
        loadedIn = read(nbt, "inlet");
        loadedOut = read(nbt, "outlet");
    }

    private static double[] read(CompoundTag nbt, String key) {
        if (!nbt.contains(key + "W")) return null;
        return mods.eln.fluid.FluidSaves.array(nbt, key);
    }

    @Override
    public Map<String, String> getWaila() {
        var info = mods.eln.compat.jade.ProbeLines.of();
        info.headline(I18N.tr("Pumping"), String.format("%.0f mB/s", kgPerS / EaUnits.KG_PER_MB_WATER));
        info.headline(I18N.tr("Speed"), String.format("%.0f %%%s", share * 100, gasBound ? (steamBound ? " (" + I18N.tr("steam") + ")" : " (" + I18N.tr("air") + ")")
            : cavitating ? " — " + I18N.tr("CAVITATING") : ""));
        if (pump != null && inlet != null && outlet != null)
            info.headline(I18N.tr("Head"), String.format("+%.1f bar (max %.1f bar)",
                (FluidWorld.nodeFor(outlet).P() - FluidWorld.nodeFor(inlet).P()) / 1e5, pump.h0 / 1e5));
        info.detail(I18N.tr("Power"), Utils.plotPower("", resistor.getP()));
        if (inlet != null) {
            var n = FluidWorld.nodeFor(inlet);
            info.detail(I18N.tr("Inlet"), EaUnits.pressureLine(n));
        }
        return info;
    }

    /** Its supply and nominal voltage: Jade says "No power" under 2 % of it (node/PoweredDevice). */
    @Override
    public mods.eln.sim.ElectricalLoad powerLoad() {
        return load;
    }

    @Override
    public double nominalVolts() {
        return desc.nominalU;
    }
}
