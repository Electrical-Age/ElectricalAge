package mods.eln.oil;

import mods.eln.fluid.FluidWorld;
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
import mods.eln.sim.fluid.FluidEdge;
import mods.eln.sim.fluid.FluidNode;
import mods.eln.sim.fluid.SpeciesRegistry;
import net.minecraft.nbt.CompoundTag;

import java.io.DataOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * The Florentine Flask (Baughn 2026-12-17: a block-sized decanter for the still's condensate, which steam sparging fills
 * with water): oil and water settle in its glass body; oil overflows a side outlet at the weir, and water is drawn off
 * its floor through a valve worked by an interface float, opening as the interface rises past FLOAT_SET, shut below it.
 * So the interface holds near FLOAT_SET for any oil lighter than water, with no setting and no water seal to prime (fed
 * oil alone, its float stays shut). Baughn 2026-12-17 chose this over a passive J-leg, which at a still's rate let the
 * interface ride up to the weir and whose small leg node stalled the still's network. It only splits liquids that don't
 * mix: the oil cuts are one layer, so crude leaves it as crude (it doesn't replace the still).
 * Ports:
 * <ul>
 * <li>condensate in: the top (draw 1);</li>
 * <li>oil out: the right flank, high (the weir; gas leaves here too);</li>
 * <li>water out: the left flank, low, behind the float valve (a stub lumped into the pipe on it).</li>
 * </ul>
 */
public class FlorentineFlaskElement extends TransparentNodeElement implements FluidDevice, SightGlass.Host,
    mods.eln.fluid.FluidPlacement.Turnable {
    /** The glass body: its floor and top (px in the block) and volume (B). */
    public static final double BODY_Y0 = 1.5, BODY_Y1 = 13, BODY_B = 1;
    public static final double BODY_H = (BODY_Y1 - BODY_Y0) / 16, VOLUME = TankDescriptor.bucketsVolume(BODY_B);
    /** The flanges' heights (px), on the right (oil) and left (water) flanks, as a tank's high and low flanges. */
    public static final int OIL_Y = TankElement.HIGH, WATER_Y = TankElement.LOW;
    /** The weir (share of the body's height) and the float: the interface where it starts to open, and the rise to full. */
    public static final double WEIR = 0.9, FLOAT_SET = 0.4, FLOAT_BAND = 0.15;

    public FluidNode body, drain;
    /** The float valve, from the body's floor to the water outlet's stub (one way). */
    private Link floatValve;
    private List<FluidPort> ports = List.of();
    private double[] loadedBody, loadedDrain;
    /** Averaged over a second: in, oil outlet and water outlet (kg/s). */
    public double inRate, oilRate, waterRate;
    double meterTime, meterIn, meterOil, meterWater;
    /** Its sight glass and readings as last published (network only). */
    SightGlass shownGlass;
    double shownIn = Double.NaN, shownOil = Double.NaN, shownWater = Double.NaN, shownFloat = Double.NaN;
    int shownWarning = -1;

    public FlorentineFlaskElement(TransparentNode node, TransparentNodeDescriptor d) {
        super(node, d);
        slowProcessList.add(new NodePeriodicPublishProcess(node, 2, 1));
        slowProcessList.add((mods.eln.sim.IProcess) t -> {
            if (body != null && (glass().differs(shownGlass) || moved(shownIn, inRate) || moved(shownOil, oilRate) || moved(shownWater, waterRate)
                || Double.isNaN(shownFloat) || Math.abs(floatShown() - shownFloat) > 0.05 || warning() != shownWarning))
                needPublish();
        });
    }

    /** A rate changed enough to show again (a tenth, or from or to nothing). */
    static boolean moved(double shown, double now) {
        return Double.isNaN(shown) || Math.abs(now - shown) > 0.1 * Math.max(Math.abs(shown), 1e-4);
    }

    // ---- the frame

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

    // ---- the fluid device

    @Override
    public Object fluidLevel() {
        return node.coordonate.dimention;
    }

    @Override
    public List<FluidPort> fluidPorts() {
        return ports;
    }

    /** The float valve, only while the water outlet is piped (unpiped, its stub is a still volume that sleeps). */
    @Override
    public List<Link> fluidLinks() {
        return floatValve == null || !waterPiped() ? List.of() : List.of(floatValve);
    }

    /** Is something coupled to this port (a pipe, a device)? */
    boolean piped(FluidPort p) {
        return mods.eln.fluid.FluidPlacement.coupled(node.coordonate.world(), p);
    }

    /** Is its water outlet piped (unpiped, its float valve has nowhere to drain)? */
    public boolean waterPiped() {
        return ports.size() > 2 && piped(ports.get(2));
    }

    /**
     * The float valve's opening (0..1): shut while the interface (the top of the water under the oil, or of the water
     * alone) is under FLOAT_SET, full open FLOAT_BAND above it, smooth between; shut with no water.
     */
    public double floatOpen() {
        double x = mods.eln.misc.Utils.limit((waterTop() - FLOAT_SET) / FLOAT_BAND, 0, 1);
        return x * x * (3 - 2 * x);
    }

    @Override
    public void beforeFluidStep(double dt) {
        if (floatValve != null) floatValve.open = floatOpen();
    }

    @Override
    public void afterFluidStep(double dt) {
        FluidEdge fv = floatValve == null ? null : floatValve.edge;
        for (FluidEdge e : FluidWorld.edgesOf(body)) {
            boolean atA = e.a == body;
            double out = atA ? e.flow : -e.flow;
            if (e == fv) {
                meterWater += Math.max(0, out) * dt;
                continue;
            }
            double draw = atA ? e.portA : e.portB;
            if (draw > 0.99) meterIn += Math.max(0, -out) * dt;
            else if (Math.abs(draw - WEIR) < 1e-6) meterOil += Math.max(0, out) * dt;
        }
        meterTime += dt;
        if (meterTime >= 1) {
            inRate = meterIn / meterTime;
            oilRate = meterOil / meterTime;
            waterRate = meterWater / meterTime;
            meterIn = meterOil = meterWater = meterTime = 0;
        }
    }

    // ---- life cycle

    @Override
    public void connectJob() {
        super.connectJob();
        if (body != null) FluidWorld.add(this);
    }

    @Override
    public void disconnectJob() {
        super.disconnectJob();
        FluidWorld.remove(this);
    }

    @Override
    public void initialize() {
        var c = node.coordonate;
        double amb = mods.eln.sim.Ambient.kelvin(c);
        body = StillPotElement.restored(new FluidNode(VOLUME, c.y + BODY_Y0 / 16, BODY_H, false), loadedBody, amb);
        // (the water outlet's stub, centred on its flange, lumped into the pipe on it as the Still Pot's fill stub)
        drain = StillPotElement.restored(new FluidNode(StillPotElement.STUB_VOLUME, c.y + WATER_Y / 16.0 - 0.05, 0.1, false), loadedDrain, amb);
        drain.lumpable = true;
        drain.resistance = 1 / TankElement.PORT_K;
        loadedBody = loadedDrain = null;
        floatValve = new Link(body, 0, drain, 0.5, TankElement.PORT_K).kind(FluidEdge.Kind.CHECK);
        remakePorts();
        connect();
    }

    /** Its ports from its front (the wrench turns it: oil out on its right, water out on its left). */
    @Override
    public void remakePorts() {
        long at = node.coordonate.pos().asLong();
        int right = front.right().toEnumFacing().get3DDataValue(), left = front.left().toEnumFacing().get3DDataValue();
        ports = List.of(new FluidPort(body, at, 1, 1.0, TankElement.PORT_K).labelled(I18N.tr("Condensate inlet")),
            new FluidPort(body, at, right, WEIR, TankElement.PORT_K, TankElement.sideSpot(right, OIL_Y)).labelled(I18N.tr("Oil outlet")),
            new FluidPort(drain, at, left, 0.5, TankElement.PORT_K, TankElement.sideSpot(left, WATER_Y)).labelled(I18N.tr("Water outlet")));
    }

    @Override
    public boolean hasGui() {
        return true;
    }

    @Override
    public boolean onBlockActivated(net.minecraft.world.entity.player.Player player, Direction side, float vx, float vy, float vz) {
        return false;
    }

    @Override
    public void writeToNBT(CompoundTag nbt) {
        super.writeToNBT(nbt);
        if (body != null) {
            mods.eln.fluid.FluidSaves.put(nbt, "body", body);
            mods.eln.fluid.FluidSaves.put(nbt, "drain", drain);
        }
    }

    @Override
    public void readFromNBT(CompoundTag nbt) {
        super.readFromNBT(nbt);
        if (nbt.contains("bodyW")) loadedBody = mods.eln.fluid.FluidSaves.array(nbt, "body");
        if (nbt.contains("drainW")) loadedDrain = mods.eln.fluid.FluidSaves.array(nbt, "drain");
    }

    // ---- what the player reads

    @Override
    public SightGlass glass() {
        return SightGlass.of(body);
    }

    /**
     * The top of its water (share of the body; 0 with none): the interface under oil, or the water's surface. Anything
     * denser than water (residue) lies under it, and the float valve drains that with the water.
     */
    public double waterTop() {
        if (body == null) return 0;
        int l = body.layerOf(SpeciesRegistry.WATER);
        return l < 0 ? 0 : body.layerTop(l);
    }

    /** The top of all its liquid (share of the body). */
    public double liquidTop() {
        return body == null || body.layers() == 0 ? 0 : body.layerTop(body.layers() - 1);
    }

    /** Its warnings: none, its water outlet unpiped, water reaching the oil outlet (the water line blocked, or fed too fast). */
    public static final int WARN_NONE = 0, WARN_UNPIPED = 1, WARN_WATER_OUT = 2;

    public int warning() {
        if (body == null) return WARN_NONE;
        if (!waterPiped()) return WARN_UNPIPED;
        if (waterTop() > WEIR - 0.05) return WARN_WATER_OUT;
        return WARN_NONE;
    }

    /** A warning's text (translated where it is shown), or null for none. */
    public static String warningText(int w) {
        return switch (w) {
            case WARN_UNPIPED -> I18N.tr("The water outlet is not piped");
            case WARN_WATER_OUT -> I18N.tr("Water is reaching the oil outlet: check the water outlet's pipe");
            default -> null;
        };
    }

    /**
     * A float valve's opening as shown: "shut", else at least 1 % (at a still's rate it drains wide open at a fraction of
     * a percent, which rounded to "0 %" read as shut while water flowed).
     */
    public static String floatText(double open) {
        return open <= 0 ? I18N.tr("shut") : mods.eln.misc.Utils.plotPercent(Math.max(open, 0.01)) + " " + I18N.tr("open");
    }

    /** The float valve's opening as it works: shut while the water outlet is unpiped. */
    public double floatShown() {
        return waterPiped() ? floatOpen() : 0;
    }

    @Override
    public void networkSerialize(DataOutputStream stream) {
        super.networkSerialize(stream);
        try {
            shownGlass = glass();
            shownGlass.write(stream);
            shownIn = inRate;
            shownOil = oilRate;
            shownWater = waterRate;
            shownFloat = floatShown();
            shownWarning = warning();
            stream.writeFloat((float) inRate);
            stream.writeFloat((float) oilRate);
            stream.writeFloat((float) waterRate);
            stream.writeFloat((float) waterTop());
            stream.writeFloat((float) liquidTop());
            stream.writeFloat((float) shownFloat);
            stream.writeByte(warning());
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    @Override
    public Map<String, String> getWaila() {
        var info = mods.eln.compat.jade.ProbeLines.of();
        if (body == null) return info;
        String w = warningText(warning());
        if (w != null) info.headline(I18N.tr("Warning"), w);
        info.headline(I18N.tr("Oil out"), EaUnits.grams(oilRate * 1000) + "/s");
        info.headline(I18N.tr("Water out"), EaUnits.grams(waterRate * 1000) + "/s");
        info.detail(I18N.tr("Interface"), mods.eln.misc.Utils.plotPercent(waterTop()));
        info.detail(I18N.tr("Float valve"), floatText(floatShown()));
        info.detail(I18N.tr("Contents"), EaUnits.composition(body));
        return info;
    }
}
