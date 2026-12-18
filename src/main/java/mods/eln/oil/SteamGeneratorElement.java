package mods.eln.oil;

import mods.eln.fluid.FuelRegistry;
import mods.eln.fluid.PreciseElementFluidHandler;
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
import mods.eln.sim.IProcess;
import mods.eln.sim.ThermalLoad;
import mods.eln.sim.mna.component.PowerSource;
import mods.eln.sim.nbt.NbtElectricalLoad;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.material.Fluid;

import mods.eln.fluid.FluidWorld;
import mods.eln.sim.fluid.EaUnits;
import mods.eln.sim.fluid.FluidDevice;
import mods.eln.sim.fluid.FluidNode;
import mods.eln.sim.fluid.Water;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * SteamGeneratorDescriptor: steam in, electricity out of the front and back (like the fuel generator). The steam
 * collects in an inlet (a fluid-core node, notes/pipes/DESIGN.md phase 2): from a boiler set on top (its dome port
 * couples to the inlet port on top) or by EA pipe on that port. No fluid capability (Baughn: the turbine runs off
 * pressure, and other mods' pipes have none; an Energized Power pipe fed it a cold boiler's water); tank stays as the
 * inlet's steam gauge. The power source offers what the inlet's steam
 * above 1 atm can give over the next second, up to nominal; the steam actually used (exhausted) follows the power the
 * load really takes, so an idle turbine keeps its steam.
 */
public class SteamGeneratorElement extends TransparentNodeElement implements FluidDevice, mods.eln.fluid.FluidPlacement.Turnable {
    final SteamGeneratorDescriptor desc;
    public final NbtElectricalLoad load = new NbtElectricalLoad("load");
    /** Its controls (SteamValveControl: throttle, regulator holding an inlet pressure, external signal on its left). */
    public static final double TARGET_MAX_BAR = 25;
    public final SteamValveControl controls = new SteamValveControl(this, () -> this.inlet == null ? 0 : this.inlet.P(),
        SteamGeneratorDescriptor.NOMINAL_PA / 1e5, TARGET_MAX_BAR);
    public final mods.eln.node.transparent.TransparentNodeElementInventory inventory = controls.inventory;
    public static final int REGULATOR_SLOT = SteamValveControl.REGULATOR_SLOT;
    /** The valve's limit now (0..1). */
    public double limit = 1;

    @Override
    public boolean hasGui() {
        return true;
    }

    @Override
    public net.minecraft.world.Container getInventory() {
        return inventory;
    }

    @Override
    public void inventoryChange(net.minecraft.world.Container inv) {
        super.inventoryChange(inv);
        controls.computeInventory();
        needPublish();
    }

    @Override
    public byte networkUnserialize(java.io.DataInputStream stream) {
        byte type = super.networkUnserialize(stream);
        try {
            if (!controls.unserialize(type, stream)) return type;
        } catch (java.io.IOException e) {
            e.printStackTrace();
        }
        needPublish();
        return unserializeNulldId;
    }
    public final PowerSource source = new PowerSource("source", load);
    public final PreciseElementFluidHandler tank;
    public static final double PORT_K = 6e-11;   // (two coupled ports are in series: 3e-11 boiler to turbine)
    /** The inlet holds TANK_SECONDS of nominal steam at about this density (kg/m^3; ~5 bar). */
    static final double INLET_RHO = 2.5;
    public double steamRate;   // mB/s used, averaged over whole seconds
    double meterSteam, meterTime;
    public FluidNode inlet;
    private double[] loaded;
    private int shown;
    private List<FluidPort> ports = List.of();

    public SteamGeneratorElement(TransparentNode node, TransparentNodeDescriptor d) {
        super(node, d);
        desc = (SteamGeneratorDescriptor) d;
        tank = new PreciseElementFluidHandler((int) Math.ceil(desc.nominalSteam() * SteamGeneratorDescriptor.TANK_SECONDS));
        tank.setFilter(new Fluid[]{Oil.STEAM.get()});
        electricalLoadList.add(load);
        electricalComponentList.add(source);
        slowProcessList.add(new NodePeriodicPublishProcess(node, 2, 1));
        slowProcessList.add(controls.pressure);
        slowProcessList.add(new Run());
        electricalLoadList.add(controls.control);
    }

    /**
     * Work per kg of the inlet's steam (Baughn 2026-10-26: by the expansion): ETA of its isentropic drop from the
     * inlet (its temperature and vapour pressure) to the exhaust, 1 atm (venting to air).
     */
    double jPerKg() {
        return SteamGeneratorDescriptor.ETA * Water.isentropicDrop(inlet.T(), inlet.pVapour(), exhaustPa());
    }

    /**
     * Where the exhaust goes: the condenser's vessel, or the air. Never under water's vapour pressure at the air's
     * temperature: the ejector can empty the vessel (whose temperature then means little), but the steam condenses
     * no colder than what cools it.
     */
    double exhaustPa() {
        return condenser != null ? Math.max(condenser.vessel.P(), Water.psat(mods.eln.sim.Ambient.kelvin(node.coordonate))) : Water.P_ATM;
    }

    /** The condenser against its exhaust side (right, seen from its front), if any (Baughn: optional, beside it). */
    public CondenserElement condenser;

    CondenserElement findCondenser() {
        return node.getNeighbor(front.right()) instanceof mods.eln.node.transparent.TransparentNode t && t.element instanceof CondenserElement c
            && c.vessel != null ? c : null;
    }

    /**
     * The shaft (Baughn: overspeed, and voltage with speed). Inertia constant H (kinetic energy at nominal speed =
     * H x nominal power); the governor opens the steam valve on a speed error (PI) and moves with a short lag; steam
     * flows through the nozzle in proportion to the inlet pressure (choked), plus a small leak past the shut valve; the
     * generator's EMF is in proportion to speed, so an overloaded turbine slows and its voltage sags. Above TRIP the shaft
     * bursts (EA's overspeed failure): an unloaded turbine fed very high-pressure steam runs away on the leak alone.
     */
    static final double H = 4, GOV_TAU = 0.5, KP = 8, KI = 2, LEAK = 0.005, LOSS = 0.05, TRIP = 1.25, P_REF = SteamGeneratorDescriptor.NOMINAL_PA, FLOW_MAX = 1.5;
    /**
     * Water in the inlet a turning turbine survives, as a share of the inlet's volume (Baughn: if any significant
     * quantity of water goes into a steam turbine, it should be damaged): over WATER_MAX while the shaft turns faster
     * than WATER_SPEED of nominal, the blades take the slug and it burns out in place (FailureCause.WATER, repairable).
     * A stopped turbine only holds the water.
     */
    static final double WATER_MAX = 0.1, WATER_SPEED = 0.2;
    /**
     * The casing drain (Baughn: water must get out of the inlet, slowly; large quantities stay fatal): it throws away
     * this share of the inlet's volume in liquid water a second, so condensate from a cooling line trickles out, while a
     * slug over WATER_MAX arrives faster than it can leave.
     */
    static final double DRAIN_SHARE_PER_S = 0.005;

    /**
     * The casing drain over time (s): liquid water leaves the inlet, with its heat; with a condenser that has room (its
     * hotwell under the pump's LEVEL_FULL, Baughn 2026-11-15: "when the condenser has space") it drains into the
     * condenser's vessel (a steam trap to the hotwell), else to the ground. Thrown away, the condensate of a bare steam
     * line was a steady loss the makeup had to replace (2026-11-15, a player's plant: ~0.1 g/s of 0.8 g/s of steam).
     * A full hotwell gets none: the trap mustn't push it on toward FLOOD, and keeping the water in the inlet instead
     * would let a high hotwell burn the turbine on a trickle the drain is there to clear (a slug still outruns it).
     */
    void drain(double time) {
        double mL = Math.min(inlet.mLiquid(), DRAIN_SHARE_PER_S * inlet.volume * Water.RHO_L * time);
        if (mL <= 0) return;
        double T = inlet.T();
        inlet.mWater -= mL;
        inlet.energy -= mL * Water.hLiquid(T);
        inlet.update();
        if (condenser != null && condenser.vessel != null && condenser.floodShare() < CondenserVessel.LEVEL_FULL) {
            EaUnits.addWater(condenser.vessel, mL, T, false);
            drainedToCondenserKg += mL;
        } else drainedAwayKg += mL;
    }

    /** Totals since loaded (GameTests): what the casing drain sent into the condenser, and to the ground (kg). */
    public double drainedToCondenserKg, drainedAwayKg;

    /** The share of the inlet's volume that is liquid water. */
    public double waterShare() {
        return inlet == null ? 0 : inlet.mLiquid() / Water.RHO_L / inlet.volume;
    }

    /** Repaired, the turbine is drained of the water that damaged it (or it would fail again as it spins up). */
    @Override
    public void repair() {
        if (isBurnt() && inlet != null) {
            double mL = inlet.mLiquid(), T = inlet.T();
            inlet.mWater -= mL;
            inlet.energy -= mL * Water.hLiquid(T);
            inlet.update();
            omega = 0;
            source.setUmax(0);
        }
        super.repair();
    }

    /** The low-pressure tip: under this inlet pressure (Pa) for this long (s) while loaded. */
    static final double LOW_PA = 5e5, LOW_SECONDS = 30;
    double lowSeconds;
    /** Times the tip was due (GameTests). */
    public int lowPressureTips;
    /** Who placed it (for the low-pressure advancement); null for turbines placed before. */
    java.util.UUID placer;

    @Override
    public void initializeFromThat(Direction front, net.minecraft.world.entity.LivingEntity entityLiving, CompoundTag itemStackNbt) {
        if (entityLiving instanceof net.minecraft.world.entity.player.Player p) placer = p.getUUID();
        super.initializeFromThat(front, entityLiving, itemStackNbt);
    }

    /**
     * The wrench turns it a quarter turn (Baughn 2026-10-31; FluidPlacement), so its exhaust side can face a condenser
     * beside it; its terminals follow its front, and the condenser finds it again within a second. Its steam inlet is
     * on top, so no port moves.
     */
    @Override
    public void remakePorts() {
    }

    /** "Under Pressure" (data/eln/advancement/guide/low_pressure.json) to its placer, if online. */
    void awardLowPressure() {
        if (!(node.coordonate.world() instanceof net.minecraft.server.level.ServerLevel sl)) return;
        var player = sl.getServer().getPlayerList().getPlayer(placer);
        var adv = sl.getServer().getAdvancements().get(net.minecraft.resources.Identifier.fromNamespaceAndPath("eln", "guide/low_pressure"));
        if (player != null && adv != null) player.getAdvancements().award(adv, "low");
    }

    /** Work per kg now against its rating (10 bar venting to air), for WAILA: what pressure buys. */
    public double pressureEfficiency() {
        return inlet == null ? 0 : jPerKg() / SteamGeneratorDescriptor.NOMINAL_J_PER_KG;
    }

    /** Shaft speed (1 = nominal), governor valve (0..1) and its integral. */
    public double omega, gate, gateI;

    class Run implements IProcess {
        @Override
        public void process(double time) {
            if (inlet == null) return;
            double pe = Math.max(0, source.getEffectiveP());
            // governor
            double err = 1 - omega;
            double raw = gateI + KP * err;
            // (integrate only while the valve isn't pinned, or the spin-up winds it up and the shaft overshoots)
            if (raw > 0 && raw < 1 || raw <= 0 && err > 0 || raw >= 1 && err < 0) gateI = Math.max(0, Math.min(1, gateI + KI * err * time));
            double target = Math.max(0, Math.min(1, gateI + KP * err));
            gate += (target - gate) * Math.min(1, time / GOV_TAU);
            // the steam went through its nozzle in the fluid core's step (beforeFluidStep sets it): its work here
            limit = controls.limit();
            double got = stepGot, pMech = stepWorkJ / time;
            stepGot = stepWorkJ = 0;
            drain(time);
            // the shaft
            double pNom = desc.nominalP;
            double ek = H * pNom * omega * omega + (pMech - pe - LOSS * pNom * omega * omega) * time;
            omega = Math.sqrt(Math.max(0, ek) / (H * pNom));
            source.setUmax(desc.maxU * omega);
            source.setP(omega > 0.05 ? 10 * pNom : 0);
            if (inlet.P() > SteamGeneratorDescriptor.BURST_PA)   // (the casing: Baughn, 25 bar for a small turbine)
                new mods.eln.sim.process.destruct.Failure(SteamGeneratorElement.this).pressureVessel(() -> inlet.energy - inlet.mWater * Water.uLiquid(Water.TB))
                    .fail(mods.eln.sim.process.destruct.FailureCause.OVERPRESSURE, inlet.P());
            else if (omega > TRIP)
                new mods.eln.sim.process.destruct.Failure(SteamGeneratorElement.this).rotating(() -> H * pNom * omega * omega)
                    .fail(mods.eln.sim.process.destruct.FailureCause.OVERSPEED, omega);
            else if (omega > WATER_SPEED && waterShare() > WATER_MAX)
                new mods.eln.sim.process.destruct.Failure(SteamGeneratorElement.this).fail(mods.eln.sim.process.destruct.FailureCause.WATER, waterShare());
            else if (omega > WATER_SPEED && condenser != null && condenser.floodShare() > CondenserDescriptor.FLOOD)
                new mods.eln.sim.process.destruct.Failure(SteamGeneratorElement.this)
                    .fail(mods.eln.sim.process.destruct.FailureCause.FLOODED, condenser.floodShare());
            else if (omega > 1.1 && node.coordonate.world() instanceof net.minecraft.server.level.ServerLevel sl && sl.getGameTime() % 10 == 0)
                sl.playSound(null, node.coordonate.pos(), mods.eln.sound.ElnSounds.event("eln:turbine_overspeed"), net.minecraft.sounds.SoundSource.BLOCKS,
                    0.8f, (float) Math.min(2, omega * 1.4));   // (the whine of a shaft over speed)
            // (Baughn: a tip for players) loaded on under LOW_PA for LOW_SECONDS: an advancement telling its placer it asks
            // for more steam than the boiler makes (add heat or lighten the load; a valve before it would only lose more)
            if (omega > 0.2 && pe > 0.05 * pNom && inlet.P() < LOW_PA) lowSeconds += time;
            else lowSeconds = 0;
            if (lowSeconds > LOW_SECONDS) {
                lowSeconds = 0;
                lowPressureTips++;
                if (placer != null) awardLowPressure();
            }
            // meters
            meterSteam += got / EaUnits.KG_PER_MB_STEAM;
            meterTime += time;
            if (meterTime >= 1) {
                steamRate = meterSteam / meterTime;
                meterSteam = 0;
                meterTime = 0;
            }
            if (got > 0) {
                syncTank();
                show();
            }
        }
    }

    /** None: steam comes only through the inlet port (see the class comment). */
    @Override
    public Object getFluidHandler() {
        return null;
    }

    @Override
    public Object fluidLevel() {
        return node.coordonate.dimention;
    }

    @Override
    public List<FluidPort> fluidPorts() {
        return ports;
    }

    /** Take in the steam pipes put in since the last step (each step, and before saving). */
    void syncTank() {
        int in = tank.getFluidAmount() - shown;
        if (in > 0) EaUnits.addWater(inlet, in * EaUnits.KG_PER_MB_STEAM, Water.TB, true);
        shown = tank.getFluidAmount();
    }

    /**
     * Its nozzle in the fluid core's step (Network.Kind.TURBINE; Baughn 2026-11-10: devices are components of the implicit
     * step), from the inlet into the condenser's vessel beside it, or into a small exhaust venting to the air: steam by the
     * inlet and exhaust pressures, ETA of the isentropic drop a kg as work. Sized to pass FLOW_MAX of its nominal steam
     * fully open on saturated steam at its rated pressure.
     */
    FluidDevice.Link nozzle;
    FluidNode exhaust;
    FluidDevice.Vent exhaustVent;
    /** What the last fluid step passed (kg of water) and the work it gave (J), for Run. */
    double stepGot, stepWorkJ;

    @Override
    public List<FluidDevice.Link> fluidLinks() {
        return nozzle == null ? List.of() : List.of(nozzle);
    }

    @Override
    public List<FluidDevice.Vent> fluidVents() {
        return exhaustVent == null ? List.of() : List.of(exhaustVent);
    }

    /** The nozzle to wherever its exhaust goes now (made again, and the network rebuilt, when a condenser comes or goes). */
    void aimNozzle() {
        FluidNode to = condenser != null && condenser.vessel != null ? condenser.vessel : exhaust;
        if (nozzle != null && nozzle.b == to) return;
        double mNom = desc.nominalSteam() * EaUnits.KG_PER_MB_STEAM;
        double rho = P_REF / (Water.R_V * Water.tsat(P_REF));
        nozzle = new FluidDevice.Link(inlet, 1.0, to, 1.0, PORT_K).turbine(FLOW_MAX * mNom / Math.sqrt(rho * P_REF), SteamGeneratorDescriptor.ETA);
        mods.eln.fluid.FluidWorld.changed(this);
    }

    @Override
    public void beforeFluidStep(double dt) {
        syncTank();
        if (inlet == null) return;
        CondenserElement was = condenser;
        condenser = findCondenser();
        if ((condenser == null) != (was == null)) needPublish();   // (the models join)
        aimNozzle();
        double open = Math.min(gate, controls.limit());   // (the governor within its controls' limit)
        // (a throttle at 0 % is its stop valve, shut tight: no leak; Baughn 2026-11-10)
        nozzle.open = controls.limit() <= 0 ? 0 : LEAK * Math.min(1, P_REF / Math.max(1, inlet.P())) + (1 - LEAK) * open;
        nozzle.drop = Water.isentropicDrop(inlet.T(), inlet.pVapour(), exhaustPa());
        if (exhaustVent != null) exhaustVent.open = condenser == null ? 1 : 0;
    }

    @Override
    public void afterFluidStep(double dt) {
        show();
        if (nozzle == null || nozzle.edge == null) return;
        double got = Math.max(0, nozzle.edge.fVapour + nozzle.edge.fLiquid) * dt;
        stepGot += got;
        stepWorkJ += Math.max(0, nozzle.edge.workJ);
        if (condenser != null && condenser.v != null) condenser.v.totalSteamKg += got;   // (its meter)
    }

    /** The tank shows the inlet's steam above 1 atm (WAILA; the GameTests feed through it). */
    private void show() {
        int n = (int) Math.min(tank.getCapacity(), Math.floor(EaUnits.steamAvailable(inlet) / EaUnits.KG_PER_MB_STEAM));
        if (tank.getFluidAmount() > 0) tank.drain(tank.getFluidAmount(), true);
        if (n > 0) tank.fill(new net.neoforged.neoforge.fluids.FluidStack(Oil.STEAM.get(), n), true);
        shown = tank.getFluidAmount();
    }

    @Override
    public void connectJob() {
        super.connectJob();
        if (inlet != null) FluidWorld.add(this);
    }

    @Override
    public void disconnectJob() {
        super.disconnectJob();
        FluidWorld.remove(this);
    }

    @Override
    public ElectricalLoad getElectricalLoad(Direction side, LRDU lrdu) {
        if (lrdu == LRDU.Down && side == front.left()) return controls.control;
        return lrdu == LRDU.Down && (side == front || side == front.back()) ? load : null;
    }

    @Override
    public String portLabel(Direction side, LRDU lrdu, int leftward) {
        if (lrdu != LRDU.Down) return null;
        if (side == front.left()) return I18N.tr("Throttle (signal input)");
        return side == front || side == front.back() ? I18N.tr("Power output") : null;
    }

    @Override
    public ThermalLoad getThermalLoad(Direction side, LRDU lrdu) {
        return null;
    }

    @Override
    public int getConnectionMask(Direction side, LRDU lrdu) {
        if (lrdu == LRDU.Down && side == front.left()) return NodeBase.maskElectricalInputGate;   // (external control)
        return lrdu == LRDU.Down && (side == front || side == front.back()) ? NodeBase.maskElectricalPower : 0;
    }

    @Override
    public String multiMeterString(Direction side) {
        return Utils.plotUIP(load.getU(), load.getCurrent());
    }

    @Override
    public String thermoMeterString(Direction side) {
        return null;
    }

    @Override
    public void initialize() {
        desc.cable.applyTo(load);
        controls.computeInventory();
        source.setUmax(desc.maxU * omega);   // (the EMF follows the shaft: Run)
        source.setImax(desc.nominalP * 5 / desc.maxU);
        var c = node.coordonate;
        double volume = desc.nominalSteam() * SteamGeneratorDescriptor.TANK_SECONDS * EaUnits.KG_PER_MB_STEAM / INLET_RHO;
        inlet = new FluidNode(volume, c.y, 1.0, false);
        if (loaded != null) {
            mods.eln.fluid.FluidSaves.restore(inlet, loaded);
            inlet.update();
        } else {
            // new, or saved before the inlet: air, and the old tank's steam
            inlet.fill(0, Water.P_ATM, mods.eln.sim.Ambient.kelvin(node.coordonate));
            EaUnits.addWater(inlet, tank.getFluidAmount() * EaUnits.KG_PER_MB_STEAM, Water.TB, true);
        }
        show();
        exhaust = new FluidNode(volume / 4, c.y, 1.0, false);
        exhaust.fill(0, Water.P_ATM, mods.eln.sim.Ambient.kelvin(node.coordonate));
        exhaustVent = new FluidDevice.Vent(exhaust, 0.5, PORT_K);
        condenser = findCondenser();
        nozzle = null;
        aimNozzle();
        ports = List.of(new FluidPort(inlet, c.pos().asLong(), 1, 0.5, PORT_K).labelled(I18N.tr("Steam inlet")));   // the inlet on top
        connect();
    }

    @Override
    public boolean onBlockActivated(net.minecraft.world.entity.player.Player player, Direction side, float vx, float vy, float vz) {
        return false;
    }

    @Override
    public void networkSerialize(java.io.DataOutputStream stream) {
        super.networkSerialize(stream);
        try {
            stream.writeFloat((float) omega);   // (the rotor's turn, SteamGeneratorRender)
            stream.writeFloat((float) (steamRate / desc.nominalSteam()));   // (the steam out of its vent)
            stream.writeBoolean(condenser != null);   // (no vent: the exhaust duct into the condenser)
            controls.serialize(stream);
        } catch (java.io.IOException e) {
            e.printStackTrace();
        }
    }

    @Override
    public void writeToNBT(CompoundTag nbt) {
        super.writeToNBT(nbt);
        if (inlet != null) {
            syncTank();
            show();
        }
        tank.writeToNBT(nbt, "tank");
        nbt.putDouble("omega", omega);
        nbt.putDouble("gate", gate);
        nbt.putDouble("gateI", gateI);
        controls.writeToNBT(nbt);
        if (placer != null) nbt.putString("placer", placer.toString());
        if (inlet != null) {
            mods.eln.fluid.FluidSaves.put(nbt, "inlet", inlet);
        }
    }

    @Override
    public void readFromNBT(CompoundTag nbt) {
        super.readFromNBT(nbt);
        tank.readFromNBT(nbt, "tank");
        omega = nbt.getDoubleOr("omega", 0);
        gate = nbt.getDoubleOr("gate", 0);
        gateI = nbt.getDoubleOr("gateI", 0);
        controls.readFromNBT(nbt, SteamGeneratorDescriptor.NOMINAL_PA / 1e5);
        String who = nbt.getStringOr("placer", "");
        try {
            placer = who.isEmpty() ? null : java.util.UUID.fromString(who);
        } catch (IllegalArgumentException e) {
            placer = null;
        }
        if (nbt.contains("inletW"))
            loaded = mods.eln.fluid.FluidSaves.array(nbt, "inlet");
    }

    @Override
    public Map<String, String> getWaila() {
        var info = mods.eln.compat.jade.ProbeLines.of();
        if (waterShare() > 0.01) info.headline(I18N.tr("Water in inlet"), Utils.plotPercent(waterShare()));
        info.headline(I18N.tr("Power"), Utils.plotPower("", source.getEffectiveP()));
        info.headline(I18N.tr("Speed"), Utils.plotPercent(omega));
        if (inlet != null) {
            String warn = inlet.P() > 0.85 * SteamGeneratorDescriptor.BURST_PA ? " (" + I18N.tr("near bursting") + ")" : "";
            info.headline(I18N.tr("Inlet pressure"), EaUnits.pressureOf(inlet) + warn);
        }
        info.detail(I18N.tr("Voltage"), Utils.plotVolt("", load.getU()));
        info.detail(I18N.tr("Steam used"), EaUnits.steamGrams(steamRate) + "/s");
        if (condenser != null) info.detail(I18N.tr("Exhaust"), String.format(I18N.tr("Condenser (%.2f bar)"), condenser.vessel.P() / 1e5));
        if (inlet != null) info.detail(I18N.tr("Pressure efficiency"), String.format("%.0f %%", pressureEfficiency() * 100));
        info.detail(I18N.tr("Steam valve"), Utils.plotPercent(Math.min(gate, limit)));
        info.detail(I18N.tr("Control"), controls.controlExternal ? String.format(I18N.tr("External (%.0f %%)"), limit * 100)
            : controls.hasRegulator() ? String.format(I18N.tr("Regulator (%.1f bar)"), controls.targetBar) : String.format(I18N.tr("Throttle (%.0f %%)"), controls.throttle * 100));
        return info;
    }
}
