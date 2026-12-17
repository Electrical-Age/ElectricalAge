package mods.eln.node.voxel;

import net.minecraft.nbt.CompoundTag;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * A pipe sensor (Baughn 2026-10-27): a dial on a short stem, fitted on a straight stretch of pipe like the safety valve,
 * reading the pressure (absolute) or the temperature of the run it sits on. Its reading goes out as a 0-5 V signal (0 at
 * zero, 5 V at full scale) on the pin of its dial (SignalFitting); one from an older save, pinless, on the signal cable
 * nearest it in its block, until a wrench turn or a cable kit gives it its pin (VoxelNode.connectFittings). An
 * empty-hand right-click steps its full scale through {@link #PRESSURE_BAR},
 * {@link #TEMPERATURE_C} or {@link #WETNESS_PCT}. The steam quality sensor (Baughn 2026-10-29, the shaft redo: a turbine's
 * blades die of wet steam) reads the run's wetness: the share of its water that is liquid, in percent. From 2026-11-02
 * the pipe sensor items placed a device on a face instead (PipeTransmitterElement, Baughn); since plan #653 step 2 they
 * fit this on the pipe again, with its pin, several to a block (PipeSensorItem). Its head (stem and dial) points along
 * its outlet, which the wrench turns about the pipe, and the wrench reverses it between the turns (flip).
 */
public final class PipeSensorPart extends VoxelPart implements SignalFitting {
    public static final String KIND = "pipe_sensor";
    public static final int PRESSURE = 0, TEMPERATURE = 1, QUALITY = 2;
    /** Full scales to step through: bar (absolute) and degrees C. */
    public static final double[] PRESSURE_BAR = {2, 5, 10, 15, 25, 50, 100}, TEMPERATURE_C = {100, 150, 200, 300, 500},
        WETNESS_PCT = {5, 10, 25, 50, 100};
    public static final double DEFAULT_BAR = 25, DEFAULT_C = 200, DEFAULT_PCT = 10;

    /**
     * The pipe sensor device's full-scale slider (PipeTransmitterScreen, Baughn 2026-11-27) for a kind of sensor: its
     * min, max and step (bar, degrees C or % wet).
     */
    public static double[] scaleRange(int sensing) {
        return sensing == PRESSURE ? new double[]{2, 100, 1} : sensing == TEMPERATURE ? new double[]{50, 500, 5} : new double[]{1, 100, 1};
    }

    /** The default full scale for a kind of sensor. */
    public static double defaultScale(int sensing) {
        return sensing == PRESSURE ? DEFAULT_BAR : sensing == TEMPERATURE ? DEFAULT_C : DEFAULT_PCT;
    }
    public final int x, y, z, bore, sensing;
    /** The way its stem and dial point (net.minecraft.core.Direction 3D value), across the pipe. */
    public int outlet;
    /** Wired by its pin, not by the nearest cable (SignalFitting). */
    public boolean pin;
    /**
     * Reversed (Baughn 2026-12-09: "the visual sensor part of it should be reversible"): its head turned half round about
     * its own axis, so the gauge's dial faces -across instead of +across (VoxelGeometry.Local) and the calorimeter's band
     * sits at its other end. The stem, the pin and the boxes stay as they are (all on the head's axis, the box symmetric
     * across), so the wrench reverses it even while a cable is joined at its pin. Only where it shows: reversible().
     */
    public boolean flip;
    /** Full scale: bar or degrees C. */
    public double scale;
    /** Server: the signal out (in the simulation while the block is). */
    public mods.eln.sim.nbt.NbtElectricalGateOutput out;
    public mods.eln.sim.nbt.NbtElectricalGateOutputProcess outProcess;
    /**
     * Server: the device's flange it reads, when it stands on a stub off one (VoxelNode.flangeUnder; null: the run), and
     * the fluid steps until that is looked up again. Pressure and temperature only: a steam quality sensor reads its run,
     * as a flange high on a vessel draws its gas, which the vessel's whole liquid share would misstate.
     */
    public mods.eln.sim.fluid.FluidDevice.FluidPort flange;
    public int flangeAge;
    public static final int FLANGE_RECHECK = 20;
    /** The last reading (bar or C), and its share of full scale as last published (the dial's colour). */
    public double reading, shown;

    public PipeSensorPart(int x, int y, int z, int outlet, int bore, int sensing, double scale) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.outlet = outlet;
        this.bore = bore;
        this.sensing = sensing;
        this.scale = scale;
        out = new mods.eln.sim.nbt.NbtElectricalGateOutput("sensorOut");
        outProcess = new mods.eln.sim.nbt.NbtElectricalGateOutputProcess("sensorOutProcess", out);
    }

    @Override
    public String kind() {
        return KIND;
    }

    @Override
    public int x() {
        return x;
    }

    @Override
    public int y() {
        return y;
    }

    @Override
    public int z() {
        return z;
    }

    @Override
    public int head() {
        return outlet;
    }

    @Override
    public void head(int dir) {
        outlet = dir;
    }

    @Override
    public boolean hasSignal() {
        return true;
    }

    @Override
    public String portLabel() {
        return sensing == PRESSURE ? PRESSURE_OUT : sensing == TEMPERATURE ? TEMPERATURE_OUT : QUALITY_OUT;
    }

    static final String PRESSURE_OUT = mods.eln.i18n.I18N.tr("Pressure reading (signal output)");
    static final String TEMPERATURE_OUT = mods.eln.i18n.I18N.tr("Temperature reading (signal output)");
    static final String QUALITY_OUT = mods.eln.i18n.I18N.tr("Steam wetness reading (signal output)");

    @Override
    public boolean pinned() {
        return pin;
    }

    /** Its old-rule cable (SignalFitting.wire): a piece id, or -1. */
    public int wire = -1;

    @Override
    public int wire() {
        return wire;
    }

    @Override
    public void wire(int piece) {
        wire = piece;
    }

    @Override
    public void pinned(boolean pin) {
        this.pin = pin;
    }

    /** Does reversing it show (flip)? The gauge's dial and the calorimeter's band are off its axis; the thermowell is
     *  round about it, so reversing it would change nothing to see. */
    public boolean reversible() {
        return reversible(sensing);
    }

    public static boolean reversible(int sensing) {
        return sensing != TEMPERATURE;
    }

    /** The stack's far end (voxels from its point), where the pin starts. */
    @Override
    public int headEnd() {
        return bore / 2 + 3;
    }

    public String name() {
        return name(sensing);
    }

    public String unit() {
        return unit(sensing);
    }

    /** A kind of sensor's name (also the pipe sensor devices', PipeTransmitterElement). */
    public static String name(int sensing) {
        return sensing == PRESSURE ? "Pressure sensor" : sensing == TEMPERATURE ? "Temperature sensor" : "Steam quality sensor";
    }

    public static String unit(int sensing) {
        return sensing == PRESSURE ? "bar" : sensing == TEMPERATURE ? "°C" : "% wet";
    }

    /** What a kind of sensor reads of a run: absolute pressure (bar), temperature (C) or wetness (% of its water that is
     *  liquid; 0 with no water). */
    public static double reading(int sensing, mods.eln.sim.fluid.FluidNode n) {
        return reading(sensing, n, Double.NaN);
    }

    /**
     * As reading(sensing, n), at the height f (share of the node's height) of a device's flange it reads: the pressure
     * there, with the liquid over it (FluidNode.pressureAt); NaN: the node's own (gas) pressure, as on a run.
     */
    public static double reading(int sensing, mods.eln.sim.fluid.FluidNode n, double f) {
        if (sensing == PRESSURE) return (Double.isNaN(f) ? n.P() : n.pressureAt(f)) / 1e5;
        return sensing == TEMPERATURE ? n.T() - mods.eln.sim.fluid.Water.T0
            : n.mWater > 1e-12 ? 100 * Math.max(0, Math.min(1, n.mLiquid() / n.mWater)) : 0;
    }

    /** Read the run under it; sets the output. */
    public void read(mods.eln.sim.fluid.FluidNode n) {
        read(n, Double.NaN);
    }

    /** Read node n (the run under it, or the device's port it stands on at height f; NaN: the run); sets the output. */
    public void read(mods.eln.sim.fluid.FluidNode n, double f) {
        reading = reading(sensing, n, f);
        if (outProcess != null) outProcess.setOutputNormalized(reading / scale);
    }

    /** Share of full scale (0..1). */
    public double share() {
        return Math.max(0, Math.min(1, reading / scale));
    }

    /** The next full scale up (wrapping). */
    public double nextScale() {
        return nextScale(sensing, scale);
    }

    /** The full scale after this one for a kind of sensor (wrapping). */
    public static double nextScale(int sensing, double scale) {
        double[] s = sensing == PRESSURE ? PRESSURE_BAR : sensing == TEMPERATURE ? TEMPERATURE_C : WETNESS_PCT;
        for (double v : s) if (v > scale + 1e-6) return v;
        return s[0];
    }

    /** The stem and dial: a stack 4 voxels across, 3 out from the pipe, towards the outlet; then its pin, if it has one. */
    @Override
    public List<int[]> boxes() {
        List<int[]> out = new ArrayList<>();
        for (int[] b : boxesToward(outlet, pin)) out.add(ValvePart.clamp(b));
        return out;
    }

    @Override
    public List<int[]> boxesToward(int dir, boolean withPin) {
        int h = bore / 2;
        int[] b = switch (dir) {
            case 0 -> new int[]{x - 2, y - h - 3, z - 2, x + 2, y - h, z + 2};
            case 1 -> new int[]{x - 2, y + h, z - 2, x + 2, y + h + 3, z + 2};
            case 2 -> new int[]{x - 2, y - 2, z - h - 3, x + 2, y + 2, z - h};
            case 3 -> new int[]{x - 2, y - 2, z + h, x + 2, y + 2, z + h + 3};
            case 4 -> new int[]{x - h - 3, y - 2, z - 2, x - h, y + 2, z + 2};
            default -> new int[]{x + h, y - 2, z - 2, x + h + 3, y + 2, z + 2};
        };
        List<int[]> out = new ArrayList<>();
        out.add(b);
        if (withPin) out.add(pinToward(dir)[1]);
        return out;
    }

    @Override
    public void write(CompoundTag t) {
        t.putIntArray("at", new int[]{x, y, z, outlet, bore, sensing});
        t.putBoolean("g", true);   // (grid widths: PipePart.GRID)
        t.putDouble("scale", scale);
        if (pin) t.putBoolean("pin", true);   // (absent: a sensor from before the pins, on the nearest-cable rule)
        else if (wire >= 0) t.putInt("wire", wire);   // (its old-rule cable, kept: SignalFitting.wire)
        if (flip) t.putBoolean("flip", true);   // (absent: not reversed, as every sensor before 2026-12-09; an older jar ignores it)
        if (outProcess != null) outProcess.writeToNBT(t, "");
    }

    static PipeSensorPart read(CompoundTag t) {
        int[] a = t.getIntArray("at").orElse(new int[]{8, 8, 8, 1, 4, PRESSURE});
        int sensing = a.length > 5 ? a[5] : PRESSURE;
        var p = new PipeSensorPart(a[0], a[1], a[2], a[3], t.getBooleanOr("g", false) ? a[4] : PipePart.oldBore(a[4]), sensing, t.getDoubleOr("scale", defaultScale(sensing)));
        p.pin = t.getBooleanOr("pin", false);
        p.wire = p.pin ? -1 : t.getIntOr("wire", -1);
        p.flip = t.getBooleanOr("flip", false) && p.reversible() && p.pin;   // (only a pinned sensor is reversed: VoxelNode.wrenchTurn)
        p.outProcess.readFromNBT(t, "");
        return p;
    }

    @Override
    public void serialize(DataOutputStream o) throws IOException {
        o.writeByte(x);
        o.writeByte(y);
        o.writeByte(z);
        o.writeByte(outlet | (flip ? 0x08 : 0) | sensing << 4 | (pin ? 0x40 : 0));
        o.writeByte(bore);
        o.writeFloat((float) scale);
        o.writeByte((int) Math.round(share() * 255));
    }

    static PipeSensorPart deserialize(DataInputStream in) throws IOException {
        int x = in.readByte(), y = in.readByte(), z = in.readByte(), a = in.readByte(), b = in.readByte();
        var p = new PipeSensorPart(x, y, z, a & 7, b, (a >> 4) & 3, in.readFloat());
        p.pin = (a & 0x40) != 0;
        p.flip = (a & 0x08) != 0;
        p.out = null;   // (client: the published reading only)
        p.outProcess = null;
        p.shown = (in.readByte() & 0xff) / 255.0;
        p.reading = p.shown * p.scale;
        return p;
    }
}
