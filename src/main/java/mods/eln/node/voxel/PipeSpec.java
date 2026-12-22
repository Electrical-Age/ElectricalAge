package mods.eln.node.voxel;

/**
 * What a pipe is (Baughn 2026-12-05, the pipe bender): its size (the bore, in today's iron pipe's: 0.5 to 2, or XL), its
 * material (iron or alloy: the ratings and the heat they soften at) and its wall (standard, or light: LIGHT_WALL of the
 * metal for that share of the rating; the large alloy pipe's 40 of the alloy's 100 bar). One list of sizes for both
 * materials, with no multiplier hidden in either. Everything a pipe does by its kind comes from here:
 * <ul>
 * <li>volume per block x size^2;</li>
 * <li>conductance per block x size^2 up to 1.5 (iron to alloy, as before) and as size^2.5 above it (the large pipe's
 * turbulent rule: PipePart's note), so the three pipes there were keep their exact numbers;</li>
 * <li>the wall's heat capacity and its links x size only (not by wall or material: the old three's numbers);</li>
 * <li>ratings by material x wall.</li>
 * </ul>
 * The three pipes before this are specs too: iron = size 1, alloy = size 1.5, large alloy = alloy XL light (ofTier).
 */
public record PipeSpec(double size, boolean alloy, boolean light) implements KitSpec {
    /** A size from a save or the wire, made safe: finite, within the smallest size and XL (a corrupt one: 1). */
    public static double saneSize(double size) {
        return Math.max(SIZES[0], Math.min(XL, mods.eln.misc.Utils.finiteOr(size, 1)));
    }

    /** The sizes a pipe bender makes, and the extra-large one (the large alloy pipe's: 4 x the alloy's bore). */
    public static final double[] SIZES = {0.5, 0.75, 1, 1.25, 1.5, 2};
    public static final double XL = 6;
    /** A light wall's share of the metal and the rating. */
    public static final double LIGHT_WALL = 0.4;

    public static final PipeSpec IRON = new PipeSpec(1, false, false), ALLOY = new PipeSpec(1.5, true, false),
        LARGE_ALLOY = new PipeSpec(XL, true, true);

    /**
     * A junction's spec where pipes a and b meet: the wider's size (its body round the widest pipe: a tee of the
     * narrower hid inside an XL pipe, AdventurAgent 2026-12-05), and the weaker's metal and wall (its rating is the
     * tee's, as the old tiers took the lower: an iron tee on an alloy line).
     */
    public static PipeSpec junctionOf(PipeSpec a, PipeSpec b) {
        PipeSpec weak = a.workingPa() < b.workingPa() || a.workingPa() == b.workingPa() && a.size <= b.size ? a : b;
        return new PipeSpec(Math.max(a.size, b.size), weak.alloy, weak.light);
    }

    /** Write a spec's keys into a save tag when it is none of the old three (the tag's tier then says the nearest). */
    void writeIfNew(net.minecraft.nbt.CompoundTag t) {
        if (equals(ofTier(legacyTier()))) return;
        t.putDouble("size", size);
        t.putBoolean("alloy", alloy);
        t.putBoolean("light", light);
    }

    /** A spec from a save tag: its keys, else the old tier's. */
    static PipeSpec read(net.minecraft.nbt.CompoundTag t, int tier) {
        if (!t.contains("size")) return ofTier(Math.max(0, Math.min(2, tier)));
        return new PipeSpec(saneSize(t.getDoubleOr("size", 1)), t.getBooleanOr("alloy", false), t.getBooleanOr("light", false));
    }

    /** On the wire: flags (alloy 1, light 2; the caller's bits above), then the size. */
    void write(java.io.DataOutputStream out, int moreBits) throws java.io.IOException {
        out.writeByte((alloy ? 1 : 0) | (light ? 2 : 0) | moreBits);
        out.writeDouble(size);
    }

    static PipeSpec read(int flags, java.io.DataInputStream in) throws java.io.IOException {
        return new PipeSpec(saneSize(in.readDouble()), (flags & 1) != 0, (flags & 2) != 0);
    }

    /** Its size's index: in SIZES, XL after them (the Toolbag's radial). */
    public int sizeIndex() {
        for (int i = 0; i < SIZES.length; i++) if (SIZES[i] == size) return i;
        return SIZES.length;
    }

    /** The size at an index (sizeIndex), clamped. */
    public static double sizeAt(int i) {
        return i >= 0 && i < SIZES.length ? SIZES[i] : XL;
    }

    /** "0.5", "1.25", "XL". */
    public static String sizeLabel(double size) {
        return size >= XL ? "XL" : size == Math.rint(size) ? String.valueOf((int) size) : String.valueOf(size);
    }

    /** The pipe a tier stood for before sizes (saves, kits): 0 iron, 1 alloy, 2 large alloy. */
    public static PipeSpec ofTier(int tier) {
        return tier <= 0 ? IRON : tier == 1 ? ALLOY : LARGE_ALLOY;
    }

    /** The nearest of the three old kinds (what kits, fittings and tanks still ask by): 0 iron, 1 alloy, 2 large alloy. */
    public int legacyTier() {
        return !alloy ? 0 : size >= XL ? 2 : 1;
    }

    /** Pipe stock units in a voxel of size-1 standard pipe: every size^2 x wall comes out whole (0.5 light 8, 0.75 light
     *  18, 1.25 125, 1.5 180, XL light 1152), so laying and breaking pipe take and give back stock exactly. */
    public static final int UNITS = 80;

    /** Pipe stock (UNITS a voxel of size-1 standard pipe of its metal) a voxel of it takes: size^2 x its wall's share
     *  (Baughn 2026-12-05: the metal goes as the bore squared at one rating, a light wall LIGHT_WALL of it). */
    public int stockPerVoxel() {
        return (int) Math.round(size * size * wall() * UNITS);
    }

    /** Pipe stock a block of it takes. */
    public int stockPerBlock() {
        return KitItem.VOXELS_PER_BLOCK * stockPerVoxel();
    }

    /** Its width on the voxel grid (occupancy, hitbox, routing): even, so a box centred on a lattice point (the centre
     *  lines lie on voxel corners), at least what it's drawn. */
    public int grid() {
        return Math.max(2, 2 * (int) Math.ceil(size / 2 - 1e-9));
    }

    /** The width it is drawn (voxels): its size (iron 1, alloy 1.5, XL 6, as before). */
    public double drawn() {
        return size;
    }

    /** Proportional flange collar radius (px) for a pipe of radius r: ~30 % wider than the pipe (at least +0.15 px lip, capped at XL's 3.75 px). */
    public static double flangeRadius(double r) {
        return Math.min(3.75, Math.max(1.3 * r, r + 0.15));
    }

    /** Proportional flange collar length (px) at a block face for a pipe of radius r (0.45 px on 0.5-bore up to 1.0 px on XL). */
    public static double flangeLength(double r) {
        return Math.min(1.0, Math.max(0.45, 0.3 * r + 0.35));
    }

    /** Bend fitting ring radial margin (px) for a pipe of radius r: always strictly smaller than the pipe's flange lip, reaching 0.35 px on 4.0/XL. */
    public static double bendPad(double r) {
        return Math.min(0.35, Math.max(0.10, 0.22 * r));
    }

    /** Contents (m^3) of a block of it. */
    public double volumePerBlock() {
        return 0.00003 * size * size;
    }

    /** Conductance (m^3) of a block of it. */
    public double kPerBlock() {
        return size <= 1.5 ? 3e-11 * size * size : 3e-11 * 2.25 * Math.pow(size / 1.5, 2.5);
    }

    /** Its wall's heat capacity (J/K a block; a small pipe's 0.4 kg a metre, by its bore for the others). Pipes have walls
     *  (Baughn 2026-11-10): gas expanding into a vacuum warms back from the metal instead of falling to the EOS's floor;
     *  a hot line loses a little heat to the air, slowly, as its metal cools. */
    public double wallCPerBlock() {
        return 180 * size;
    }

    /** The wall's heat link to the gas or liquid inside (W/K a block; inside the fluid core's step). */
    public double wallInUaPerBlock() {
        return 2 * size;
    }

    /** The wall's heat link to the air (W/K a block: bare metal in still air, about 10 W/m^2K over its outside). */
    public double wallUaPerBlock() {
        return 0.25 * size;
    }

    double wall() {
        return light ? LIGHT_WALL : 1;
    }

    /**
     * Working pressure (Pa; notes/pipes/DESIGN.md 6a). Iron: 1850s-60s wrought iron; alloy: a Cr-Mo steam-line steel. Iron
     * works to 20 bar and bursts at 25 (Baughn 2026-11-14; it was 10 and 40): a 10 bar plant's condensate line stands at up
     * to twice its turbine's rating when the boilers are full, so the warning at 10 bar came on in a sound plant, and with
     * the burst close above it the warning now means something.
     */
    public double workingPa() {
        return (alloy ? 100e5 : 20e5) * wall();
    }

    public double burstPa() {
        return (alloy ? 300e5 : 25e5) * wall();
    }

    /** The temperature its rating falls from (K). */
    public double softK() {
        return alloy ? 873.15 : 573.15;
    }

    /** What a safety valve fitted to it is set to at first: its working pressure, an iron pipe's at most 10 bar (the small
     *  turbine's rating, which the plants built on iron pipe run at). */
    public double reliefPa() {
        return alloy ? workingPa() : Math.min(10e5, workingPa());
    }

    /** Its name as a title: "Iron", "Alloy" for the old two, else e.g. "1.25 Alloy", "XL Light Alloy". */
    public String title() {
        StringBuilder b = new StringBuilder();
        for (String w : name().split(" ")) b.append(b.length() > 0 ? " " : "").append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        return b.toString();
    }

    /** "iron", "alloy" for the old two; else e.g. "1.25 alloy", "XL light alloy" (the old large alloy pipe: AdventurAgent
     *  saw it named apart from XL iron). */
    public String name() {
        if (equals(IRON)) return "iron";
        if (equals(ALLOY)) return "alloy";
        String s = sizeLabel(size);
        return s + (light ? " light " : " ") + (alloy ? "alloy" : "iron");
    }
}
