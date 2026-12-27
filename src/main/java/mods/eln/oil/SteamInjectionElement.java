package mods.eln.oil;

import mods.eln.fluid.FluidWorld;
import mods.eln.i18n.I18N;
import mods.eln.misc.Direction;
import mods.eln.misc.LRDU;
import mods.eln.node.NodePeriodicPublishProcess;
import mods.eln.node.transparent.TransparentNode;
import mods.eln.node.transparent.TransparentNodeDescriptor;
import mods.eln.node.transparent.TransparentNodeElement;
import mods.eln.reservoir.Reservoir;
import mods.eln.reservoir.ReservoirData;
import mods.eln.sim.ElectricalLoad;
import mods.eln.sim.ThermalLoad;
import mods.eln.sim.fluid.EaUnits;
import mods.eln.sim.fluid.FluidDevice;
import mods.eln.sim.fluid.FluidNode;
import mods.eln.sim.fluid.Water;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The steam injection wellhead (SteamInjectionDescriptor): an inlet node behind a port on its top. Each fluid step,
 * while the lake under its well is an oil lake that isn't full, with room for more credit, it takes what its inlet holds
 * at INJECT_KG_PER_S_PA over the pressure the well needs, up to MAX_KG_S: the atmosphere plus the column of crude in the
 * casing. Otherwise it takes nothing, and the pressure in its line builds up. The water that condensed in its line and
 * the air in it go down as in a real well, from the inlet's floor, so the water first, and so does anything else let into
 * the line, for nothing (Baughn 1586877836311138335: taking
 * steam alone, the inlet filled with water once and for good); the lake pays for what heat comes down (OilRecovery.inject).
 */
public class SteamInjectionElement extends TransparentNodeElement implements FluidDevice {
    public static final double INLET_VOLUME = 0.0005, PORT_K = BoilerElement.PORT_K;
    /** What it takes (steam, water, air) per Pa over what the well needs (kg/s/Pa: 10 g/s at 1 bar over), and the most (kg/s). */
    public static final double INJECT_KG_PER_S_PA = 1e-7, MAX_KG_S = 0.02;

    public FluidNode inlet;
    private double[] loaded;
    private List<FluidPort> ports = List.of();
    /** What goes down the well, inside the fluid step. */
    private Flow down;
    private List<Flow> flows = List.of();
    /** The lake under its well (0: none), its depth (blocks); steam and water injected now (kg/s), totals since loaded (kg). */
    int source, depth;
    double kgPerS, waterPerS, totalKg, totalWaterKg;
    String lake = "No well casing", why = "";
    int look;

    public SteamInjectionElement(TransparentNode node, TransparentNodeDescriptor d) {
        super(node, d);
        slowProcessList.add(new NodePeriodicPublishProcess(node, 2, 1));
    }

    /** The pressure (Pa) steam needs to go down a well this deep: the atmosphere and the column of crude in the casing. */
    public static double neededPa(int depth) {
        return Water.P_ATM + OilPumpDescriptor.CRUDE_KG_PER_L * 1000 * 9.81 * depth;
    }

    @Override
    public void beforeFluidStep(double dt) {
        if (inlet == null || !(node.coordonate.world() instanceof ServerLevel level)) return;
        if (look-- <= 0) {
            look = 40;
            int[] w = OilPumpElement.well(level, node.coordonate.pos());
            source = w[0];
            depth = w[1];
        }
        Reservoir r = source > 0 ? ReservoirData.get(level).byId(source) : null;
        down.rate = 0;
        if (!OilRecovery.recovers(level, r)) {
            lake = OilRecovery.oil(r) ? "Surface pond (cannot inject)" : "No well casing";
            why = "";
            return;
        }
        OilRecovery rec = OilRecovery.get(level);
        lake = OilRecovery.describe(level, r);
        double over = inlet.P() - neededPa(depth);
        // (steam raises the seepage, which is lerped by the lake's fill: of no use only in a full lake; Baughn 2026-11-11)
        if (r.amount() >= r.capacity()) why = "Lake full";
        else if (rec.boost(r) >= OilRecovery.BOOST_CAP_MB - 1) why = "At max steam boost";
        else if (over <= 0) why = I18N.tr("Needs %1$ (%2$ deep)", EaUnits.barReading(neededPa(depth)), mods.eln.node.voxel.KitItem.blockCount(depth));
        else {
            down.minPa = neededPa(depth);
            // (no more than the credit has room for, were it all steam)
            down.rate = Math.min(Math.min(MAX_KG_S, INJECT_KG_PER_S_PA * over), rec.roomKg(r) / dt);
            why = "";
        }
    }

    @Override
    public void afterFluidStep(double dt) {
        kgPerS = waterPerS = 0;
        if (down == null || down.edge == null || down.delivered <= 0 || !(node.coordonate.world() instanceof ServerLevel level)) return;
        Reservoir r = source > 0 ? ReservoirData.get(level).byId(source) : null;
        if (r == null) return;
        // (how much of the water came as steam, by the enthalpy that went down: the edge's own fLiquid and fVapour go by the
        // port as the step began, and booked a film of water on the inlet's floor as most of the stream)
        double T = inlet.T(), hL = Water.hLiquid(T), hV = inlet.hVapour(T), wet = down.edge.fLiquid + down.edge.fVapour;
        double waterW = down.deliveredW - down.edge.fAir * mods.eln.fluidcore.WaterAir.hAir(T);
        double[] other = down.deliveredSpecies;
        if (other != null) for (int i = 2; i < other.length; i++)
            if (other[i] != 0) {
                var s = mods.eln.sim.fluid.SpeciesRegistry.get().byId(i);
                waterW -= other[i] * (s.gas() ? s.hVapour(T) : s.hLiquid(T));
            }
        double steam = (waterW - wet * hL) / (hV - hL);
        kgPerS = Math.max(0, Math.min(wet, steam));
        waterPerS = wet - kgPerS;
        OilRecovery.get(level).inject(level, r, kgPerS * dt, waterPerS * dt, inlet.T(), mods.eln.sim.Ambient.kelvin(node.coordonate));
        totalKg += kgPerS * dt;
        totalWaterKg += waterPerS * dt;
    }

    @Override
    public List<Flow> fluidFlows() {
        return flows;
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
    public void connectJob() {
        super.connectJob();
        if (inlet != null) {
            ports = List.of(new FluidPort(inlet, node.coordonate.pos().asLong(), 1, 1.0, PORT_K).labelled(I18N.tr("Steam inlet")));   // steam in: its top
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
        inlet = new FluidNode(INLET_VOLUME, node.coordonate.y, 1.0, false);
        if (loaded != null) {
            mods.eln.fluid.FluidSaves.restore(inlet, loaded);
            inlet.update();
        } else inlet.fill(0, Water.P_ATM, mods.eln.sim.Ambient.kelvin(node.coordonate));
        down = new Flow(inlet, 0, false);
        flows = List.of(down);
        connect();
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
        return "";
    }

    @Override
    public boolean onBlockActivated(Player player, Direction side, float vx, float vy, float vz) {
        return false;
    }

    @Override
    public void writeToNBT(CompoundTag nbt) {
        super.writeToNBT(nbt);
        if (inlet != null) CondenserVessel.put(nbt, "inlet", inlet);
    }

    @Override
    public void readFromNBT(CompoundTag nbt) {
        super.readFromNBT(nbt);
        loaded = CondenserVessel.get(nbt, "inlet");
    }

    @Override
    public Map<String, String> getWaila() {
        var info = mods.eln.compat.jade.ProbeLines.of();
        info.headline(I18N.tr("Lake"), I18N.tr(lake));
        info.headline(I18N.tr("Steam in"), !why.isEmpty() ? I18N.tr(why)
            : waterPerS * 1000 < 0.05 ? String.format("%.1f g/s", kgPerS * 1000)
            : I18N.tr("%1$ g/s (+ %2$ g/s water)", String.format("%.1f", kgPerS * 1000), String.format("%.1f", waterPerS * 1000)));
        if (inlet != null) info.headline(I18N.tr("Inlet pressure"), EaUnits.pressureOf(inlet));
        return info;
    }
}
