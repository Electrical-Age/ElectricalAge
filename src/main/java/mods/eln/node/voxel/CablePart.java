package mods.eln.node.voxel;

import mods.eln.Eln;
import mods.eln.sixnode.electricalcable.ElectricalCableDescriptor;
import net.minecraft.nbt.CompoundTag;

import java.util.ArrayList;
import java.util.List;

/**
 * A piece of electrical cable inside one block (notes/cables/PLAN.md; Baughn 2026-10-18): a polyline lying against
 * one face of the block (its attachment face), drawn with its tier's cross-section (width along the face, height off
 * it). Pieces of one tier on one face, joined end to end (or an end on another's line), are one conductor: one
 * electrical and one thermal load, as one six-node cable element was (CableNet). An end on the block's boundary is a
 * port: it meets the cable on the other side at the same point. Pieces on two faces meeting at an inner corner, or two
 * tiers meeting, are joined by a connection, as six-node cables were.
 * <p>
 * A knuckle (face -1) is a cable bent round an outer corner: a single point on an edge of the block, with a port on
 * each of the two faces that meet there. It is its own tiny conductor (no thermal load).
 */
public final class CablePart extends VoxelPart {
    public static final String KIND = "cable";

    /** The tiers: six-node cable descriptor name, cross-section width and height (voxels). Signal 1x1 (Baughn). */
    public record Tier(String name, int width, int height, Kind kind) {
        /** What a tier carries: current (an electrical load), heat (a thermal load), or a field bus's channels. */
        public enum Kind {ELECTRICAL, THERMAL, BUS}

        Tier(String name, int width, int height) {
            this(name, width, height, Kind.ELECTRICAL);
        }

        public boolean thermal() {
            return kind == Kind.THERMAL;
        }

        /** The field bus cable: no load of any kind, only its bus (mods.eln.bus). */
        public boolean bus() {
            return kind == Kind.BUS;
        }

        /** The tier's name as players read it: its item's ("1 kV Cable"), else name (a key, never spaced). */
        public String shown() {
            ElectricalCableDescriptor d = descriptor();
            return d != null ? d.newItemStack().getHoverName().getString() : name;
        }

        /** An electrical tier's descriptor (null for the thermal cable). */
        public ElectricalCableDescriptor descriptor() {
            return sixDescriptor() instanceof ElectricalCableDescriptor d ? d : null;
        }

        /** The thermal cable's descriptor (null for the electrical tiers). */
        public mods.eln.sixnode.thermalcable.ThermalCableDescriptor thermalDescriptor() {
            return sixDescriptor() instanceof mods.eln.sixnode.thermalcable.ThermalCableDescriptor d ? d : null;
        }

        /** The six-node cable (its item is the coil). */
        public mods.eln.node.six.SixNodeDescriptor sixDescriptor() {
            for (var e : Eln.sixNodeItem.all().values()) if (e.name.equals(name)) return e;
            return null;
        }

        /** The connection mask its pieces and the pins they take share: the six-node cable's, a thermal wire's, or the
         *  bus's (NodeBase.maskRs485, which nothing else uses). */
        public int mask() {
            if (kind == Kind.BUS) return mods.eln.node.NodeBase.maskRs485;
            var d = descriptor();
            return d != null ? d.getNodeMask() : mods.eln.node.NodeBase.maskThermalWire;
        }

        public mods.eln.cable.CableRenderDescriptor render() {
            var d = sixDescriptor();
            if (d instanceof ElectricalCableDescriptor e) return e.render;
            if (d instanceof mods.eln.sixnode.thermalcable.ThermalCableDescriptor t) return t.render;
            return null;
        }
    }

    /** The kinds of cable. A power cable's cross-section comes from its spec (CableSpec.width/height: tierInfo), not
     *  from these sizes, which are used only by signal, thermal and bus cables and as names. */
    public static final Tier[] TIERS = {
        new Tier("Signal Cable", 1, 1),
        new Tier("Low Voltage Cable", 2, 1),
        new Tier("Medium Voltage Cable", 3, 1),
        new Tier("High Voltage Cable", 4, 2),
        new Tier("Very High Voltage Cable", 4, 2),
        new Tier("Copper Thermal Cable", 4, 4, Tier.Kind.THERMAL),
        new Tier("Field Bus Cable", 3, 1, Tier.Kind.BUS),
        new Tier("1kV Cable", 3, 1),
    };

    /** The field bus cable's tier. */
    public static final int BUS = 6;
    /** The 1 kV power tier (Baughn 2026-11-25, for solar strings): appended, as tiers are stored by index in places;
     *  in voltage order it sits between 400 V and 11 kV (CableSpec.POWER_TIERS). */
    public static final int KV = 7;

    public static int tierOf(String name) {
        for (int i = 0; i < TIERS.length; i++) if (TIERS[i].name.equals(name)) return i;
        return -1;
    }

    public final int tier;
    /** A power cable's spec (cross-section, colour; its tier is its insulation), null for signal, thermal and bus. */
    public final CableSpec spec;
    /** The attachment face (net.minecraft.core.Direction 3D value: 0 down .. 5 east), -1 for a knuckle. */
    public final int face;
    /** The centre line on the face's plane, x y z per point, in voxels (the face's own coordinate is 0 or 16). */
    public final int[] points;
    /** Burnt out (by its watchdogs): an open circuit until repaired; null while it works. */
    public mods.eln.sim.process.destruct.FailureCause burnt;
    /** What breaking it gives back (voxels), if not its length: a converted six-node cable was one item, 16 voxels,
     *  shared among its arms (a cross's four arms are 32 voxels long); a laid piece that reaches over a corner of its
     *  route cost only its stretch of it (CablePlacer.parts). -1: its length. */
    public int paid = -1;

    public int dropLength() {
        return paid >= 0 ? paid : isKnuckle() ? 0 : length();
    }

    /**
     * How this piece hangs across the air (Baughn 2026-11-12: chain physics run once when it is laid, CableHang): per air
     * stretch through it, {axis, the routed line's y in eighths of a voxel, count, then count points x y z in eighths},
     * block-local, the chain's part inside this block (its ends on the block's faces or at the stretch's ends). Only
     * drawn: boxes, connections and the saved line stay as routed. Null: straight.
     */
    public int[] hang;

    /**
     * How this piece hangs (Baughn 2026-11-12: energy minimisation at laying, CableHang), replacing `hang`: per hung span
     * through it, {s0, s1: the arc range of this piece's own polyline it is drawn over (eighths of a voxel, from its first
     * point), count, then count points x y z (eighths, block-local), normals and tangents (64ths)}. Only drawn. Null: none.
     */
    public int[] hang2;

    /** This piece's slice of its route's shape (CableShape.encode: rings and corner boxes, block-local), set at laying:
     *  what it is drawn as. Only drawn (boxes, connections and the saved line stay as routed). Null: drawn from its boxes
     *  and hang2, as before. */
    public int[] shape;

    /** One drawn span: the piece's arc range it replaces, and the cable's centre line, normals and tangents over it
     *  (tangents null: work them out from the points). */
    public record Drawn(double s0, double s1, double[][] pts, double[][] nrm, double[][] tan) {
    }

    /** The drawn spans (hang2, or the older hang converted), or an empty list. */
    public List<Drawn> drawn() {
        List<Drawn> out = new ArrayList<>();
        if (hang2 != null) {
            for (int i = 0; i + 2 < hang2.length; ) {
                int n = hang2[i + 2];
                if (i + 3 + 9 * n > hang2.length) break;
                double[][] p = new double[n][3], nr = new double[n][3], tn = new double[n][3];
                for (int k = 0; k < n; k++)
                    for (int c = 0; c < 3; c++) {
                        p[k][c] = hang2[i + 3 + 9 * k + c] / 8.0;
                        nr[k][c] = hang2[i + 6 + 9 * k + c] / 64.0;
                        tn[k][c] = hang2[i + 9 + 9 * k + c] / 64.0;
                    }
                out.add(new Drawn(hang2[i] / 8.0, hang2[i + 1] / 8.0, p, nr, tn));
                i += 3 + 9 * n;
            }
            return out;
        }
        if (hang == null || isKnuckle()) return out;
        // (a hang laid by the 11-12 jar: its chain along one axis of a straight segment; its arc range from where that
        // segment lies on the polyline)
        int nAxis = normalAxis(face);
        double[] up = new double[3];
        up[nAxis] = face % 2 == 0 ? 1 : -1;
        for (int i = 0; i + 2 < hang.length; ) {
            int n = hang[i + 2], axis = hang[i];
            if (i + 3 + 3 * n > hang.length) break;
            double[][] p = new double[n][3], nr = new double[n][3];
            for (int k = 0; k < n; k++) {
                for (int c = 0; c < 3; c++) p[k][c] = hang[i + 3 + 3 * k + c] / 8.0;
                nr[k] = up.clone();
            }
            double s0 = arcOf(axis, p[0][axis]), s1 = arcOf(axis, p[n - 1][axis]);
            if (s1 < s0) {
                double t = s0;
                s0 = s1;
                s1 = t;
                for (int a = 0, b = n - 1; a < b; a++, b--) {
                    double[] t1 = p[a];
                    p[a] = p[b];
                    p[b] = t1;
                }
            }
            if (!Double.isNaN(s0) && !Double.isNaN(s1)) out.add(new Drawn(s0, s1, p, nr, null));
            i += 3 + 3 * n;
        }
        return out;
    }

    /** The arc length (from the first point) where the polyline's segment along axis reaches u, or NaN. */
    double arcOf(int axis, double u) {
        double s = 0;
        for (int i = 3; i < points.length; i += 3) {
            double a = points[i - 3 + axis], b = points[i + axis];
            int len = Math.abs(points[i] - points[i - 3]) + Math.abs(points[i + 1] - points[i - 2]) + Math.abs(points[i + 2] - points[i - 1]);
            if (a != b && u >= Math.min(a, b) - 1e-6 && u <= Math.max(a, b) + 1e-6) return s + Math.abs(u - a);
            s += len;
        }
        return Double.NaN;
    }

    /**
     * What it connects to (routing phase 3; nothing reads them before 3b): each a {kind, end, ...} array (CableLinks:
     * the kinds and their fields), end 0/1 for its ends (a knuckle: its two ports) or -1 for the piece as a whole.
     * NBT "j": a list of int arrays.
     */
    public List<int[]> joints = new ArrayList<>();
    /**
     * Joints a rule recorded at a connect that no edit asked for (links freeze, rules mode: `[cables] linksFrozen`
     * false): linked in that mode, never trusted by the frozen one, and not saved in a block whose joints are frozen
     * (VoxelNode "lf"), so switching to the rules and back doesn't turn a mere contact into a link. Not saved; by
     * identity.
     */
    final java.util.Set<int[]> ruleOnly = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    /** Under the rules ([cables] linksFrozen off): its joints the last connect did not confirm, so made no link
     *  (CableMarks draws only links). Not saved; by identity. */
    final java.util.Set<int[]> unlinked = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    /**
     * What it rests on (Baughn 2026-12-02: cables may lie on other cables and on pipes; a support taken away breaks them
     * into kits): per rest REST ints {x0, y0, z0, x1, y1, z1, pad}, block-local, the layer of voxels just under one of its
     * stretches (on its face's side). pad 1: the support lies a voxel beyond, and the layer is a cream insulator pad, which
     * this piece occupies and draws; pad 0: it lies flush on the support, which fills the layer. A piece on a block-face
     * plane may rest flush on a support in the next block (Baughn 2026-12-04): that rest's layer lies one voxel outside
     * 0..16 (across). Written when it is laid (Rests.of); checked against the supports when parts go (Rests.lost). NBT
     * "rest", those across a face "restx"; published after the marks.
     */
    public int[] rests = NO_RESTS;
    public static final int REST = 7;
    static final int[] NO_RESTS = new int[0];

    /** Is rest i (its first int's index) across a block face: its layer in the next block, one voxel outside 0..16? */
    static boolean across(int[] r, int i) {
        for (int a = 0; a < 6; a++) if (r[i + a] < 0 || r[i + a] > 16) return true;
        return false;
    }

    /** rests split into {in its block, across a face}. */
    static int[][] splitRests(int[] r) {
        java.util.List<Integer> in = new ArrayList<>(), out = new ArrayList<>();
        for (int i = 0; i + REST <= r.length; i += REST)
            for (int k = 0; k < REST; k++) (across(r, i) ? out : in).add(r[i + k]);
        return new int[][]{in.stream().mapToInt(Integer::intValue).toArray(), out.stream().mapToInt(Integer::intValue).toArray()};
    }

    /** Does it rest on anything (a support part under it)? */
    public boolean resting() {
        return rests.length > 0;
    }

    /** Its pads' boxes (the rests a voxel off their support). */
    public List<int[]> pads() {
        List<int[]> out = new ArrayList<>();
        for (int i = 0; i + REST <= rests.length; i += REST)
            if (rests[i + 6] != 0) out.add(java.util.Arrays.copyOfRange(rests, i, i + 6));
        return out;
    }

    /** Its boxes and its pads: what it takes of the block (one part per voxel). The conductor is boxes() alone. */
    @Override
    public List<int[]> taken() {
        if (rests.length == 0) return boxes();
        List<int[]> out = new ArrayList<>(boxes());
        out.addAll(pads());
        return out;
    }

    /** The rests of this piece that lie under piece (a cut's or trim's: the stretches it keeps). */
    int[] restsUnder(CablePart piece) {
        if (rests.length == 0 || piece == null) return NO_RESTS;
        int n = normalAxis(face);
        java.util.List<Integer> keep = new ArrayList<>();
        for (int i = 0; i + REST <= rests.length; i += REST)
            for (int[] b : piece.boxes()) {
                boolean over = true;
                for (int a = 0; a < 3 && over; a++) if (a != n) over = rests[i + a] < b[a + 3] && b[a] < rests[i + a + 3];
                if (over) {   // (cut to what lies under the piece: a pad never overhangs a trimmed end)
                    for (int k = 0; k < REST; k++) {
                        int v = rests[i + k];
                        if (k < 6 && k % 3 != n) v = k < 3 ? Math.max(v, b[k]) : Math.min(v, b[k]);
                        keep.add(v);
                    }
                    break;
                }
            }
        return keep.stream().mapToInt(Integer::intValue).toArray();
    }

    /** This piece's shape cut to what piece keeps of it (a cut's or trim's: piece's line lies on this one's), or null:
     *  this piece has none, or a cut end lies in a hung span (the cable sags there; the device stands on the line), or
     *  CableShape.clip gives none. */
    int[] shapeUnder(CablePart piece) {
        if (shape == null || piece == null) return null;
        int[] q = piece.points;
        double a = CableShape.arcAt(points, new double[]{q[0], q[1], q[2]});
        double b = CableShape.arcAt(points, new double[]{q[q.length - 3], q[q.length - 2], q[q.length - 1]});
        double lo = Math.min(a, b), hi = Math.max(a, b), len = length();
        for (Drawn d : drawn())
            for (double cut : new double[]{lo, hi})
                if (cut > 1e-6 && cut < len - 1e-6 && cut > d.s0() + 1e-6 && cut < d.s1() - 1e-6) return null;
        return CableShape.clip(shape, points, lo, hi);
    }

    /** Everything but its geometry and spec from c (a recoloured piece is the same piece: its id and links stay). */
    public void copyStateFrom(CablePart c) {
        rests = c.rests;
        id = c.id;
        burnt = c.burnt;
        paid = c.paid;
        hang = c.hang;
        hang2 = c.hang2;
        shape = c.shape;
        byConverter = c.byConverter;
        u = c.u;
        t = c.t;
        joints = new ArrayList<>();
        ruleOnly.clear();
        for (int[] j : c.joints) {
            int[] copy = j.clone();
            joints.add(copy);
            if (c.ruleOnly.contains(j)) ruleOnly.add(copy);   // (a rule's own joint stays one: no laundering by a recolour)
        }
    }

    /**
     * What the client draws of its joints (CableMarks; Baughn 2026-12-02: touching but unjoined must look unjoined):
     * per mark 5 bytes {kind, arg, x, y, z in half voxels}, block-local; derived by the server from the joints just
     * before a publish, read back by the client. Never saved.
     */
    public byte[] marks = CableMarks.NONE;
    /** Which of its ends (bit 0, bit 1) have a joint (CableMarks): an end without one is drawn short. All, unless
     *  published otherwise. */
    public int endsJoined = 3;

    /**
     * While a route is being laid (CablePlacer.lay): the lay it belongs to (by identity), and which of its ends (bits 0,
     * 1) are the route's own ends, its start or finish. Its record pass then writes joints only toward the pieces next to
     * it along the route and at or near those ends, not for what its body merely touches on the way (VoxelNode.midRouteOk). Not saved;
     * cleared when the lay is done.
     */
    Lay lay;
    int layEnds;

    /** A lay in progress (compared by identity), and its join points in world voxels: the only places it may join old
     *  cables (null: unknown, an unrouted lay; any old cable near its ends may join, as before routed joins). */
    static final class Lay {
        private final List<long[]> joins;
        private final List<? extends VoxelPart> parts;
        private final java.util.Map<VoxelPart, Integer> order = new java.util.IdentityHashMap<>();

        /** Its last piece and its first (indices), if it ends where it starts (Laying.closing), or null. */
        private final int[] closing;

        /** parts: its pieces in route order, at: their blocks. */
        Lay(List<long[]> joins, List<net.minecraft.core.BlockPos> at, List<? extends VoxelPart> parts) {
            this.closing = Laying.closing(at, parts);
            this.joins = joins;
            this.parts = parts;
            for (int i = 0; i < parts.size(); i++) order.put(parts.get(i), i);
        }

        /** Are two of its pieces neighbours along the route, or two apart over a short one (a climb's: CableLinks.laid joins
         *  them where they touch)? Others that touch are the route passing itself: not joined. */
        boolean next(CablePart a, CablePart b) {
            int i = order.get(a), j = order.get(b);
            if (closing != null && Math.max(i, j) == closing[0] && Math.min(i, j) == closing[1]) return true;
            return Math.abs(i - j) <= 1 || Math.abs(i - j) == 2 && step(parts.get((i + j) / 2));
        }

        /** Is a piece no more than a corner's step (its thickness and a lattice step: the longest a climb makes), so that the
         *  pieces before and after it may touch as one cable? Over a longer one, a hairpin, they are the route passing
         *  itself, and joined would leave out what is put on the hairpin. */
        static boolean step(VoxelPart p) {
            return p instanceof CablePart c && (c.isKnuckle() || c.length() <= Math.max(c.tierInfo().width(), c.tierInfo().height()) + CableRouter.LATTICE);
        }

        List<long[]> joins() {
            return joins;
        }
    }

    /** Its ends (bits 0, 1) that are a laid route's own ends (CableLinks.laid): a continuation recorded there later
     *  joins two runs laid apart (CableLinks.JOIN). Best effort: not saved, so a block reloaded between the lay and the
     *  connect that records the join (a neighbour not loaded yet) loses it, and that joint is saved without JOIN. */
    int joinEnds;

    /** Laid by the converter (a knuckle round an outer corner): a revert takes it out. */
    public boolean byConverter;
    /** Saved state (server): voltage and temperature, restored into its conductor. */
    public double u, t;

    /** A piece of its tier's preset spec (power tiers). */
    public CablePart(int tier, int face, int[] points) {
        this(tier, CableSpec.power(tier) ? CableSpec.preset(tier) : null, face, points);
    }

    public CablePart(int tier, CableSpec spec, int face, int[] points) {
        this.tier = tier;
        this.spec = CableSpec.power(tier) ? (spec != null ? spec.forTier(tier) : CableSpec.preset(tier)) : null;
        this.face = face;
        this.points = points;
    }

    /** The same cable (tier and spec): pieces of one conductor, one kit. */
    public boolean sameCable(CablePart o) {
        return tier == o.tier && java.util.Objects.equals(spec, o.spec);
    }

    /** Its electrical constants: its spec's, or its tier's (signal); null for thermal and bus. */
    public ElectricalCableDescriptor descriptor() {
        return spec != null ? spec.descriptor(tier) : TIERS[tier].descriptor();
    }

    /**
     * A six-node cable element as voxel pieces (the converter's core): on face `face`, arms from the face's centre to
     * the middle of each edge toward `dirs` (3D values, along the face); two opposite arms are one straight piece.
     */
    public static List<CablePart> arms(int tier, int face, int... dirs) {
        return arms(tier, null, face, dirs);
    }

    public static List<CablePart> arms(int tier, CableSpec spec, int face, int... dirs) {
        int n = normalAxis(face);
        int[] c = {8, 8, 8};
        c[n] = plane(face);
        List<CablePart> out = new ArrayList<>();
        // the first two arms as one piece through the centre (straight or bent: the centre filled), the rest as arms
        if (dirs.length >= 2) {
            int[] a = edge(c, dirs[0]), b = edge(c, dirs[1]);
            boolean straight = dirs[0] / 2 == dirs[1] / 2;
            out.add(new CablePart(tier, spec, face, straight ? new int[]{a[0], a[1], a[2], b[0], b[1], b[2]}
                : new int[]{a[0], a[1], a[2], c[0], c[1], c[2], b[0], b[1], b[2]}));
        }
        for (int i = dirs.length >= 2 ? 2 : 0; i < dirs.length; i++) {
            int[] e = edge(c, dirs[i]);
            out.add(new CablePart(tier, spec, face, new int[]{c[0], c[1], c[2], e[0], e[1], e[2]}));
        }
        return out;
    }

    /** The point c moved to the block's boundary toward direction d (3D value). */
    static int[] edge(int[] c, int d) {
        int[] e = c.clone();
        int axis = CableRouter.axis(d);
        e[axis] = d % 2 == 0 ? 0 : 16;
        return e;
    }

    public static CablePart knuckle(int tier, int x, int y, int z) {
        return knuckle(tier, null, x, y, z);
    }

    public static CablePart knuckle(int tier, CableSpec spec, int x, int y, int z) {
        return new CablePart(tier, spec, -1, new int[]{x, y, z});
    }

    @Override
    public String kind() {
        return KIND;
    }

    private Tier info;

    public Tier tierInfo() {
        if (spec == null) return TIERS[tier];
        if (info == null) info = new Tier(TIERS[tier].name, spec.width(tier), spec.height(tier), TIERS[tier].kind);
        return info;   // (its spec's cross-section)
    }

    public boolean isKnuckle() {
        return face < 0;
    }

    /** The axis normal to the attachment face (0 x, 1 y, 2 z). */
    public static int normalAxis(int face) {
        return switch (face) {
            case 0, 1 -> 1;
            case 2, 3 -> 2;
            default -> 0;
        };
    }

    /** The attachment face's plane coordinate: 0 for down/north/west, 16 for up/south/east. */
    public static int plane(int face) {
        return face % 2 == 0 ? 0 : 16;
    }

    /** Length in voxels. */
    public int length() {
        int n = 0;
        for (int i = 3; i < points.length; i += 3)
            n += Math.abs(points[i] - points[i - 3]) + Math.abs(points[i + 1] - points[i - 2]) + Math.abs(points[i + 2] - points[i - 1]);
        return n;
    }

    /** Its share of a block's conductor (length / 16, a quarter to one): scales resistance and heat capacity. */
    public double share() {
        return Math.max(0.25, Math.min(1, length() / 16.0));
    }

    /** A valid piece: on its face's plane, inside the block, pieces along one axis each; a knuckle sits on an edge. */
    public boolean valid() {
        if (tier < 0 || tier >= TIERS.length) return false;
        for (int v : points) if (v < 0 || v > 16) return false;
        if (isKnuckle()) return points.length == 3 && boundaryAxes(points[0], points[1], points[2]) == 2;
        if (face > 5 || points.length < 6 || points.length % 3 != 0) return false;
        // all on one plane, the cross-section inside the block (on a block face, or on a step inside one)
        int n = normalAxis(face);
        for (int i = n; i < points.length; i += 3) if (points[i] != points[n]) return false;
        int h = tierInfo().height;
        if (face % 2 == 0 ? points[n] + h > 16 : points[n] - h < 0) return false;
        for (int i = 3; i < points.length; i += 3) {
            int axes = 0;
            for (int a = 0; a < 3; a++) if (points[i + a] != points[i - 3 + a]) axes++;
            if (axes != 1) return false;
        }
        // an end on the boundary must open on one face only (not a corner of the face)
        for (int end = 0; end < 2; end++) {
            int i = end == 0 ? 0 : points.length - 3;
            int[] p = {points[i], points[i + 1], points[i + 2]};
            int on = 0;
            for (int a = 0; a < 3; a++) if (a != n && (p[a] == 0 || p[a] == 16)) on++;
            if (on > 1) return false;
        }
        return true;
    }

    static int boundaryAxes(int x, int y, int z) {
        int n = 0;
        if (x == 0 || x == 16) n++;
        if (y == 0 || y == 16) n++;
        if (z == 0 || z == 16) n++;
        return n;
    }

    /** Does it lie on its block's face (its plane is the face), not on a plane off it (an air run, a stair's step)? A
     *  knuckle wraps an edge: no. */
    public boolean onBlockFace() {
        if (isKnuckle()) return false;
        return points[normalAxis(face)] == (face % 2 == 0 ? 0 : 16);
    }

    /** The boxes its cross-section sweeps, one per straight piece (or one for a knuckle). */
    @Override
    public List<int[]> boxes() {
        Tier t = tierInfo();
        int lo = t.width / 2, hi = t.width - t.width / 2;
        List<int[]> out = new ArrayList<>();
        if (isKnuckle()) {
            int[] b = new int[6];
            for (int a = 0; a < 3; a++) {
                int p = points[a];
                if (p == 0) { b[a] = 0; b[a + 3] = t.height; }
                else if (p == 16) { b[a] = 16 - t.height; b[a + 3] = 16; }
                else { b[a] = Math.max(0, p - lo); b[a + 3] = Math.min(16, p + hi); }
            }
            out.add(b);
            return out;
        }
        int n = normalAxis(face);
        for (int i = 3; i < points.length; i += 3) {
            int[] b = new int[6];
            for (int a = 0; a < 3; a++) {
                int p = points[i - 3 + a], q = points[i + a];
                if (a == n) {
                    b[a] = face % 2 == 0 ? points[n] : points[n] - t.height;
                    b[a + 3] = face % 2 == 0 ? points[n] + t.height : points[n];
                } else if (p == q) {   // (across the piece)
                    b[a] = Math.max(0, p - lo);
                    b[a + 3] = Math.min(16, p + hi);
                } else {
                    // along it: past a bend by half the width (the corner filled), not past its ends (a cable ending
                    // at a stair's riser doesn't reach into it)
                    boolean startJoint = i > 3, endJoint = i < points.length - 3;
                    int lowEnd = p < q ? (startJoint ? lo : 0) : (endJoint ? lo : 0);
                    int highEnd = p < q ? (endJoint ? hi : 0) : (startJoint ? hi : 0);
                    b[a] = Math.max(0, Math.min(p, q) - lowEnd);
                    b[a + 3] = Math.min(16, Math.max(p, q) + highEnd);
                }
            }
            out.add(b);
        }
        return out;
    }

    /** A port: an end on the block's boundary, opening on `face` (3D value) at point p (block-local voxels). */
    public record Port(int face, int x, int y, int z) {
        /** The same point seen from the block on the other side of the face. */
        Port mirrored() {
            return switch (face) {
                case 0 -> new Port(1, x, 16, z);
                case 1 -> new Port(0, x, 0, z);
                case 2 -> new Port(3, x, y, 16);
                case 3 -> new Port(2, x, y, 0);
                case 4 -> new Port(5, 16, y, z);
                default -> new Port(4, 0, y, z);
            };
        }
    }

    /** Its ports (a knuckle: two, one on each face of its edge). */
    public List<Port> cablePorts() {
        List<Port> out = new ArrayList<>();
        if (isKnuckle()) {
            int x = points[0], y = points[1], z = points[2];
            if (y == 0) out.add(new Port(0, x, y, z));
            if (y == 16) out.add(new Port(1, x, y, z));
            if (z == 0) out.add(new Port(2, x, y, z));
            if (z == 16) out.add(new Port(3, x, y, z));
            if (x == 0) out.add(new Port(4, x, y, z));
            if (x == 16) out.add(new Port(5, x, y, z));
            return out;
        }
        int n = normalAxis(face);
        for (int end = 0; end < 2; end++) {
            int i = end == 0 ? 0 : points.length - 3;
            int x = points[i], y = points[i + 1], z = points[i + 2];
            int f = -1;
            if (n != 1 && y == 0) f = 0;
            else if (n != 1 && y == 16) f = 1;
            else if (n != 2 && z == 0) f = 2;
            else if (n != 2 && z == 16) f = 3;
            else if (n != 0 && x == 0) f = 4;
            else if (n != 0 && x == 16) f = 5;
            if (f >= 0) out.add(new Port(f, x, y, z));
        }
        return out;
    }

    /** Its two ends (block-local voxels); a knuckle's point twice. */
    public int[][] ends() {
        int k = points.length - 3;
        return new int[][]{{points[0], points[1], points[2]}, {points[k], points[k + 1], points[k + 2]}};
    }

    /** Is (x, y, z) on the centre line (ends included)? */
    public boolean passes(int x, int y, int z) {
        if (isKnuckle()) return points[0] == x && points[1] == y && points[2] == z;
        for (int i = 3; i < points.length; i += 3) {
            boolean in = true;
            for (int a = 0; a < 3; a++) {
                int v = a == 0 ? x : a == 1 ? y : z;
                if (v < Math.min(points[i - 3 + a], points[i + a]) || v > Math.max(points[i - 3 + a], points[i + a])) in = false;
            }
            if (in) return true;
        }
        return false;
    }

    /** Do the two pieces touch: an end of one on the other's line? */
    public boolean touches(CablePart o) {
        for (int[] e : ends()) if (o.passes(e[0], e[1], e[2])) return true;
        for (int[] e : o.ends()) if (passes(e[0], e[1], e[2])) return true;
        return false;
    }

    @Override
    public void write(CompoundTag tag) {
        tag.putString("tier", TIERS[tier].name);
        if (spec != null) {
            tag.putInt("mm2", spec.mm2());
            tag.putInt("col", spec.colour());
        }
        tag.putInt("face", face);
        tag.putIntArray("pts", points);
        if (burnt != null) tag.putString("burnt", burnt.name());
        if (byConverter) tag.putBoolean("conv", true);
        if (paid >= 0) tag.putInt("paid", paid);
        if (hang != null) tag.putIntArray("hang", hang);
        if (hang2 != null) tag.putIntArray("hang2", hang2);
        if (shape != null) tag.putIntArray("shape", shape);
        writeJoints(tag, true);
        // (rests across a block face under their own key: an older jar ignores them, rather than breaking the piece on a
        // box outside its block)
        if (rests.length > 0) {
            int[][] split = splitRests(rests);
            if (split[0].length > 0) tag.putIntArray("rest", split[0]);
            if (split[1].length > 0) tag.putIntArray("restx", split[1]);
        }
        tag.putDouble("u", u);
        tag.putDouble("t", t);
    }

    /** Its joints as "j" (none: no key), sorted; without the rules' own (ruleOnly) unless withRuleOnly. */
    void writeJoints(CompoundTag tag, boolean withRuleOnly) {
        tag.remove("j");
        List<int[]> sorted = new ArrayList<>();
        for (int[] j : joints) if (withRuleOnly || !ruleOnly.contains(j)) sorted.add(j);
        if (sorted.isEmpty()) return;
        net.minecraft.nbt.ListTag l = new net.minecraft.nbt.ListTag();
        // (in a fixed order: implied joints are recorded afresh at each connect, in whatever order the rules run)
        sorted.sort(java.util.Arrays::compare);
        for (int[] j : sorted) l.add(new net.minecraft.nbt.IntArrayTag(j));
        tag.put("j", l);
    }

    static CablePart read(CompoundTag tag) {
        int tier = tierOf(tag.getStringOr("tier", ""));
        if (tier < 0) return null;
        // (a power cable saved before specs is its tier's preset: Baughn's in-place upgrade)
        CableSpec spec = CableSpec.power(tier) && tag.contains("mm2")
            ? new CableSpec(tag.getIntOr("mm2", 0), tag.getIntOr("col", 0)) : null;
        CablePart p = new CablePart(tier, spec, tag.getIntOr("face", 0), tag.getIntArray("pts").orElse(new int[0]));
        if (!p.valid()) return null;
        String b = tag.getStringOr("burnt", "");
        if (!b.isEmpty()) {
            try {
                p.burnt = mods.eln.sim.process.destruct.FailureCause.valueOf(b);
            } catch (IllegalArgumentException e) {
                p.burnt = mods.eln.sim.process.destruct.FailureCause.OVERHEAT;
            }
        }
        p.byConverter = tag.getBooleanOr("conv", false);
        p.paid = tag.getIntOr("paid", -1);
        int[] hg = tag.getIntArray("hang").orElse(null);
        if (hg != null && hg.length >= 3) p.hang = hg;
        int[] hg2 = tag.getIntArray("hang2").orElse(null);
        if (hg2 != null && hg2.length >= 3) p.hang2 = hg2;
        int[] sh = tag.getIntArray("shape").orElse(null);
        if (sh != null && CableShape.decode(sh) != null) p.shape = sh;
        tag.getList("j").ifPresent(l -> {
            for (int i = 0; i < l.size(); i++) l.getIntArray(i).filter(a -> a.length >= 2).ifPresent(a -> p.joints.add(a));
        });
        int[] rs = tag.getIntArray("rest").orElse(null), rx = tag.getIntArray("restx").orElse(null);
        if (rs == null || rs.length % REST != 0) rs = NO_RESTS;
        if (rx == null || rx.length % REST != 0) rx = NO_RESTS;
        if (rs.length + rx.length > 0) {
            p.rests = java.util.Arrays.copyOf(rs, rs.length + rx.length);
            System.arraycopy(rx, 0, p.rests, rs.length, rx.length);
        }
        p.u = tag.getDoubleOr("u", 0);
        p.t = tag.getDoubleOr("t", 0);
        return p;
    }

    @Override
    public void serialize(java.io.DataOutputStream out) throws java.io.IOException {
        out.writeByte(tier | (burnt != null ? 0x80 : 0));
        if (spec != null) {
            out.writeByte(spec.mm2());
            out.writeByte(spec.colour());
        }
        out.writeByte(face);
        out.writeByte(points.length / 3);
        for (int v : points) out.writeByte(v);
        out.writeShort(hang == null ? 0 : hang.length);
        if (hang != null) for (int v : hang) out.writeShort(v);
        // (a slot of its own after the old one: a client on the older jar reads the old slot and stops)
        out.writeShort(hang2 == null ? 0 : hang2.length);
        if (hang2 != null) for (int v : hang2) out.writeShort(v);
        // its joints as drawn (CableMarks), a slot of its own after hang2
        out.writeByte(endsJoined);
        int nm = Math.min(255, marks.length / CableMarks.SIZE);   // (a byte's worth; more never happens in a block)
        out.writeByte(nm);
        out.write(marks, 0, nm * CableMarks.SIZE);
        // what it rests on (pads drawn), a slot of its own after the marks
        int nr = Math.min(255, rests.length / REST);
        out.writeByte(nr);
        for (int i = 0; i < nr * REST; i++) out.writeByte(rests[i]);
        // its shape (CableShape), a slot of its own after the rests
        out.writeShort(shape == null ? 0 : shape.length);
        if (shape != null) for (int v : shape) out.writeShort(v);
    }

    static CablePart deserialize(java.io.DataInputStream in) throws java.io.IOException {
        int b = in.readByte();
        int tier = Math.max(0, Math.min(TIERS.length - 1, b & 0x7F));
        CableSpec spec = CableSpec.power(tier) ? new CableSpec(in.readByte(), in.readByte()) : null;
        int face = in.readByte();
        int n = in.readByte();
        int[] pts = new int[3 * n];
        for (int i = 0; i < pts.length; i++) pts[i] = in.readByte();
        CablePart p = new CablePart(tier, spec, face, pts);
        // (a phase 1 server sends no hang: nothing more in the stream)
        int nh = in.available() >= 2 ? in.readShort() : 0;
        if (nh > 0) {
            p.hang = new int[nh];
            for (int i = 0; i < nh; i++) p.hang[i] = in.readShort();
        }
        int nh2 = in.available() >= 2 ? in.readShort() : 0;
        if (nh2 > 0 && in.available() >= 2 * nh2) {
            p.hang2 = new int[nh2];
            for (int i = 0; i < nh2; i++) p.hang2[i] = in.readShort();
        }
        if (in.available() >= 2) {
            p.endsJoined = in.readUnsignedByte() & 3;
            int nm = in.readUnsignedByte();
            if (in.available() >= nm * CableMarks.SIZE) {
                p.marks = new byte[nm * CableMarks.SIZE];
                in.readFully(p.marks);
            }
        }
        if (in.available() >= 1) {
            int nr = in.readUnsignedByte();
            if (in.available() >= nr * REST) {
                p.rests = new int[nr * REST];
                for (int i = 0; i < p.rests.length; i++) p.rests[i] = in.readByte();
            }
        }
        int ns = in.available() >= 2 ? in.readShort() : 0;
        if (ns > 0 && in.available() >= 2 * ns) {
            int[] sh = new int[ns];
            for (int i = 0; i < ns; i++) sh[i] = in.readShort();
            if (CableShape.decode(sh) != null) p.shape = sh;
        }
        if ((b & 0x80) != 0) p.burnt = mods.eln.sim.process.destruct.FailureCause.OVERHEAT;
        return p;
    }
}
