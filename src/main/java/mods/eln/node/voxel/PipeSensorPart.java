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
 * its outlet, which the wrench turns about the pipe, and the wrench reverses it between the turns (flip). The fluid bus
 * sensor (BUS, Baughn 2026-12-17) is this part with a field bus pin and up to six rows of readings instead (Row); its
 * empty-hand click opens its screen.
 */
public final class PipeSensorPart extends VoxelPart implements SignalFitting {
    public static final String KIND = "pipe_sensor";
    public static final int PRESSURE = 0, TEMPERATURE = 1, QUALITY = 2;
    /**
     * The fluid bus sensor (Baughn 2026-12-17): instead of one 0-5 V pin, a field bus pin (SignalFitting.busPin) and up
     * to ROWS readings (Row), each on a bus channel of its own: pressure, temperature, a species' fraction or quantity.
     */
    public static final int BUS = 3;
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
    /** A fluid bus sensor's readings (BUS; empty for the others): what each reads and on which channel. */
    public final Row[] rows;
    /** Server, BUS: its bus pin's port. */
    public mods.eln.bus.BusPort bus;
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
        if (sensing == BUS) {
            rows = new Row[ROWS];
            for (int i = 0; i < ROWS; i++) rows[i] = new Row();
            rows[0].what = Row.PRESSURE;
            rows[0].scale = Row.defaultScale(Row.PRESSURE);
            rows[1].what = Row.TEMPERATURE;
            rows[1].scale = Row.defaultScale(Row.TEMPERATURE);
            bus = new mods.eln.bus.BusPort();
            return;
        }
        rows = new Row[0];
        out = new mods.eln.sim.nbt.NbtElectricalGateOutput("sensorOut");
        outProcess = new mods.eln.sim.nbt.NbtElectricalGateOutputProcess("sensorOutProcess", out);
    }

    /** A fluid bus sensor's rows at most. */
    public static final int ROWS = 6;

    /**
     * One reading of a fluid bus sensor: what it reads (OFF, PRESSURE bar absolute, TEMPERATURE C, FRACTION % of a
     * species, QUANTITY buckets of a species), the species (its key, saved by key: ids are per world), the full scale (a
     * bus level of 1) and the channel (BusChannel.UNUSED: none). value is the last reading (server; the client's as
     * published).
     */
    public static final class Row {
        public static final int OFF = 0, PRESSURE = 1, TEMPERATURE = 2, FRACTION = 3, QUANTITY = 4, KINDS = 5;
        public int what = OFF, channel = mods.eln.bus.BusChannel.UNUSED;
        public String species = mods.eln.sim.fluid.SpeciesRegistry.WATER_KEY;
        public double scale = 100, value;
        /** Its lamp's level as drawn (the sleeve's screen): steps by LAMP_STEP, as each change re-meshes the section. */
        public double shown;

        /** Does what it reads name a species? */
        public boolean bySpecies() {
            return what == FRACTION || what == QUANTITY;
        }

        public static double defaultScale(int what) {
            return switch (what) {
                case PRESSURE -> DEFAULT_BAR;
                case TEMPERATURE -> DEFAULT_C;
                case QUANTITY -> 16;
                default -> 100;
            };
        }

        public static String unit(int what) {
            return switch (what) {
                case PRESSURE -> "bar";
                case TEMPERATURE -> "°C";
                case FRACTION -> "%";
                case QUANTITY -> "B";
                default -> "";
            };
        }

        /** Its share of full scale, the bus level (0..1). */
        public double level() {
            return scale > 0 ? mods.eln.misc.Utils.limit(value / scale, 0, 1) : 0;
        }

        CompoundTag write() {
            CompoundTag t = new CompoundTag();
            t.putInt("w", what);
            t.putString("sp", species);
            t.putDouble("s", scale);
            t.putInt("c", channel);
            return t;
        }

        void read(CompoundTag t) {
            what = Math.max(OFF, Math.min(KINDS - 1, t.getIntOr("w", OFF)));
            species = t.getStringOr("sp", mods.eln.sim.fluid.SpeciesRegistry.WATER_KEY);
            scale = validScale(t.getDoubleOr("s", defaultScale(what)), what);
            channel = mods.eln.bus.BusChannel.orUnused(t.getIntOr("c", mods.eln.bus.BusChannel.UNUSED));
        }

        /** A full scale as set (a screen, a save): finite, over zero and under a million, else the default. */
        public static double validScale(double s, int what) {
            return Double.isFinite(s) && s > 0 && s < 1e6 ? s : defaultScale(what);
        }
    }

    /**
     * A row's reading as Jade and the screen show it: "3.13 bar", "56 °C", "40 % gasoline", "12.5 B gasoline", then its
     * channel ("-> 4 yellow"). name: the species' name (null: the registry's, on the server).
     */
    public static String rowText(Row r, String name) {
        if (r.what == Row.OFF) return mods.eln.i18n.I18N.tr("Off");
        if (name == null && r.bySpecies()) {
            int id = speciesId(r.species);
            name = id < 0 ? r.species : mods.eln.sim.fluid.SpeciesRegistry.get().byId(id).displayName();
        }
        String v = reading(r.what, r.value);
        if (r.bySpecies()) v += " " + name;
        return v + " \u2192 " + (mods.eln.bus.BusChannel.valid(r.channel) ? mods.eln.bus.BusChannel.label(r.channel) : mods.eln.i18n.I18N.tr("Unused"));
    }

    /** The fluid bus sensor's screen's "descriptor" (ElnNodeMenu.PART): what its layout and screen are registered by. */
    public static final class BusMenu {
        public static final BusMenu INSTANCE = new BusMenu();

        private BusMenu() {
        }
    }

    /** A row's reading in its unit: "3.13 bar", "56.2 °C", "40%", "12.5 B" (the house formatters). */
    public static String reading(int what, double v) {
        return switch (what) {
            case Row.PRESSURE -> mods.eln.sim.fluid.EaUnits.barReading(v * 1e5);
            case Row.TEMPERATURE -> mods.eln.api.Meters.celsius(v);
            case Row.FRACTION -> mods.eln.misc.Utils.plotPercent(v / 100);
            case Row.QUANTITY -> mods.eln.sim.fluid.EaUnits.volume(v * 1000);
            default -> "";
        };
    }

    /**
     * The species a row may read, for its screen: {key, name}, in id order. Not a mixture alias (crude oil is split into
     * its cuts where it enters a node, so a node never holds it) or a key only known from a save (placeholder data).
     */
    public static java.util.List<String[]> speciesList() {
        var reg = mods.eln.sim.fluid.SpeciesRegistry.get();
        var out = new java.util.ArrayList<String[]>();
        for (var sp : reg.all()) if (readable(sp.key)) out.add(new String[]{sp.key, sp.displayName()});
        return out;
    }

    /** May a row read the species of that key (speciesList; a screen's packet is checked by it too)? */
    public static boolean readable(String key) {
        var reg = mods.eln.sim.fluid.SpeciesRegistry.get();
        int id = reg.id(key);
        return id >= 0 && reg.mixture(id, false) == null && !reg.isPlaceholder(key);
    }

    /** The channels its rows use (bit c for channel c): what its port claims. */
    public int claims() {
        int m = 0;
        for (Row r : rows) if (r.what != Row.OFF && mods.eln.bus.BusChannel.valid(r.channel)) m |= 1 << r.channel;
        return m;
    }

    @Override
    public boolean busPin() {
        return sensing == BUS;
    }

    @Override
    public mods.eln.bus.BusPort busPort() {
        return bus;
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
        return sensing == PRESSURE ? PRESSURE_OUT : sensing == TEMPERATURE ? TEMPERATURE_OUT : sensing == BUS ? BUS_OUT : QUALITY_OUT;
    }

    static final String BUS_OUT = mods.eln.i18n.I18N.tr("Field bus: fluid readings");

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
        return sensing == PRESSURE ? "Pressure sensor" : sensing == TEMPERATURE ? "Temperature sensor" : sensing == BUS ? "Fluid bus sensor" : "Steam quality sensor";
    }

    public static String unit(int sensing) {
        return sensing == PRESSURE ? "bar" : sensing == TEMPERATURE ? "°C" : sensing == BUS ? "" : "% wet";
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
            : n.mWater > 1e-12 ? 100 * mods.eln.misc.Utils.limit(n.mLiquid() / n.mWater, 0, 1) : 0;
    }

    /** Read the run under it; sets the output. */
    public void read(mods.eln.sim.fluid.FluidNode n) {
        read(n, Double.NaN);
    }

    /** Read node n (the run under it, or the device's port it stands on at height f; NaN: the run); sets the output. */
    public void read(mods.eln.sim.fluid.FluidNode n, double f) {
        if (sensing == BUS) {
            // (every tick: a channel not written in a tick is let go, BusPort.write; two rows on one channel: the first
            // wins, as a second write each tick would send a packet every tick)
            int written = 0;
            for (Row r : rows) {
                if (r.what == Row.OFF) continue;
                r.value = rowValue(r, n, f);
                if (bus == null || !mods.eln.bus.BusChannel.valid(r.channel) || (written & 1 << r.channel) != 0) continue;
                bus.write(r.channel, r.level());
                written |= 1 << r.channel;
            }
            reading = rows.length > 0 ? rows[0].value : 0;
            return;
        }
        reading = reading(sensing, n, f);
        if (outProcess != null) outProcess.setOutputNormalized(reading / scale);
    }

    /** What row r reads of node n (at height f, a share of the node's height, at a device's flange; NaN: a run). */
    public static double rowValue(Row r, mods.eln.sim.fluid.FluidNode n, double f) {
        return switch (r.what) {
            case Row.PRESSURE -> reading(PRESSURE, n, f);
            case Row.TEMPERATURE -> reading(TEMPERATURE, n, f);
            case Row.FRACTION -> 100 * fraction(n, speciesId(r.species), f);
            case Row.QUANTITY -> quantity(n, speciesId(r.species));
            default -> 0;
        };
    }

    /** A species key's id in this world, or -1 (unknown: a datapack gone; its row reads 0 and is kept). */
    static int speciesId(String key) {
        return mods.eln.sim.fluid.SpeciesRegistry.get().id(key);
    }

    /**
     * The share by volume of species id in what node n holds at height f (Baughn: "fraction by species"): at a device's
     * flange, of the liquid layer at the flange's height (layerTop, the layers' tops as shares of the vessel, which
     * the legacy FluidNode.pressureAt compares with a port's height; the fluid core finds a port's pressure its own way,
     * so near an interface the two may differ by a little), or of the gas over the liquid; in a run (f NaN), of its
     * liquid if liquid fills RUN_LIQUID of it, else of its gas. A liquid's
     * volume is its mass over its liquid density, a gas's its moles (an ideal gas's share of the volume).
     */
    public static double fraction(mods.eln.sim.fluid.FluidNode n, int id, double f) {
        if (id < 0) return 0;
        int layer = layerAt(n, f);
        boolean run = Double.isNaN(f);
        double mine = 0, all = 0;
        var reg = mods.eln.sim.fluid.SpeciesRegistry.get();
        for (int i = 0; i < n.speciesBound() && i < reg.size(); i++) {
            var sp = reg.byId(i);
            double v;
            // (a run: all its liquid, whatever layer; it is one lump with no height)
            if (layer >= 0) v = run || n.layerOf(i) == layer ? n.liquid(i) / sp.rhoL : 0;
            else v = n.vapour(i) / sp.molarMass;
            if (!(v > 0)) continue;
            all += v;
            if (i == id) mine = v;
        }
        return all > 0 ? mine / all : 0;
    }

    /**
     * The liquid layer at height f of node n (0 the bottom), or -1: the gas. f NaN (a run): 0 if liquid fills at least
     * RUN_LIQUID of it (a film of condensate in a gas line leaves it a gas line).
     */
    public static int layerAt(mods.eln.sim.fluid.FluidNode n, double f) {
        if (n.layers() == 0 || !(n.liquidVolume() > 0)) return -1;
        if (Double.isNaN(f)) return n.liquidVolume() >= RUN_LIQUID * n.volume ? 0 : -1;
        for (int l = 0; l < n.layers(); l++) if (n.layerTop(l) > f) return l;
        return -1;
    }

    /** A run's share of liquid by volume from which it reads as a liquid line (layerAt). */
    public static final double RUN_LIQUID = 0.05;

    /** Buckets of species id in node n, both phases, as liquid (its liquid density; a gas's as FluidSpecies.kgPerMb). */
    public static double quantity(mods.eln.sim.fluid.FluidNode n, int id) {
        if (id < 0 || id >= n.speciesBound()) return 0;
        return n.mass(id) / mods.eln.fluid.FluidSpecies.kgPerMb(id, false) / 1000;
    }

    /** Share of full scale (0..1). */
    public double share() {
        if (sensing == BUS) return rows.length > 0 ? rows[0].level() : 0;
        return share(reading, scale);
    }

    /** A reading's share of full scale (0..1); the Pipe Transmitter's too. */
    public static double share(double reading, double scale) {
        return mods.eln.misc.Utils.limit(reading / scale, 0, 1);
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

    /** A lamp's (and the band's) step: a level is re-shown only once it has moved this far. */
    public static final double LAMP_STEP = 0.05;

    /** The fluid bus sensor's half-width round its point: a valve body's (ValvePart), 2 at least. Its sleeve's ring and
     *  its housing are that wide along and across the pipe. */
    public int half() {
        return Math.max(2, bore / 2 + 1);
    }

    /**
     * The stem and dial: a stack 4 voxels across, 3 out from the pipe, towards the outlet (the fluid bus sensor's housing:
     * half() each way); the fluid bus sensor's sleeve: a cube half() each way round its point, inside the block (the
     * other sides of the pipe, so nothing else is fitted on the sleeve; Baughn 2026-12-18); then its pin, if it has one.
     */
    @Override
    public List<int[]> boxes() {
        List<int[]> out = new ArrayList<>();
        for (int[] b : boxesToward(outlet, pin)) out.add(ValvePart.clamp(b));
        return out;
    }

    @Override
    public List<int[]> boxesToward(int dir, boolean withPin) {
        int h = bore / 2, w = sensing == BUS ? half() : 2;
        int[] b = switch (dir) {
            case 0 -> new int[]{x - w, y - h - 3, z - w, x + w, y - h, z + w};
            case 1 -> new int[]{x - w, y + h, z - w, x + w, y + h + 3, z + w};
            case 2 -> new int[]{x - w, y - w, z - h - 3, x + w, y + w, z - h};
            case 3 -> new int[]{x - w, y - w, z + h, x + w, y + w, z + h + 3};
            case 4 -> new int[]{x - h - 3, y - w, z - w, x - h, y + w, z + w};
            default -> new int[]{x + h, y - w, z - w, x + h + 3, y + w, z + w};
        };
        List<int[]> out = new ArrayList<>();
        out.add(b);
        if (sensing == BUS) out.add(ValvePart.clamp(new int[]{x - w, y - w, z - w, x + w, y + w, z + w}));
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
        if (sensing == BUS) {
            var l = new net.minecraft.nbt.ListTag();
            for (Row r : rows) l.add(r.write());
            t.put("rows", l);
        }
    }

    static PipeSensorPart read(CompoundTag t) {
        int[] a = t.getIntArray("at").orElse(new int[]{8, 8, 8, 1, 4, PRESSURE});
        int sensing = a.length > 5 ? a[5] : PRESSURE;
        var p = new PipeSensorPart(a[0], a[1], a[2], a[3], t.getBooleanOr("g", false) ? a[4] : PipePart.oldBore(a[4]), sensing, t.getDoubleOr("scale", defaultScale(sensing)));
        p.pin = t.getBooleanOr("pin", false);
        p.wire = p.pin ? -1 : t.getIntOr("wire", -1);
        p.flip = t.getBooleanOr("flip", false) && p.reversible() && p.pin;   // (only a pinned sensor is reversed: VoxelNode.wrenchTurn)
        if (p.outProcess != null) p.outProcess.readFromNBT(t, "");
        if (sensing == BUS) {
            var l = t.getListOrEmpty("rows");
            for (int i = 0; i < p.rows.length && i < l.size(); i++) p.rows[i].read(l.getCompoundOrEmpty(i));
            p.bus.claim(p.claims());
        }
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
        // (BUS: its first row's level as shown, stepped as its lamps are; the live share would re-mesh its section at every publish)
        o.writeByte((int) Math.round((sensing == BUS ? shown : share()) * 255));
        // (BUS: its rows' settings; their readings go in the block's publish after the parts, VoxelNode.publishReadings,
        // as the parts' bytes are hashed and a change re-meshes the section)
        if (sensing == BUS)
            for (Row r : rows) {
                o.writeByte(r.what);
                o.writeByte(r.channel);
                o.writeUTF(r.species);
                o.writeFloat((float) r.scale);
                o.writeByte((int) Math.round(r.shown * 255));
            }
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
        for (Row r : p.rows) {
            r.what = in.readByte();
            r.channel = in.readByte();
            r.species = in.readUTF();
            r.scale = in.readFloat();
            r.shown = (in.readByte() & 0xff) / 255.0;
        }
        p.bus = null;
        return p;
    }
}
