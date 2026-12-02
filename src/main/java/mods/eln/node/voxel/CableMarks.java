package mods.eln.node.voxel;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * What a cable's joints look like (Baughn 2026-12-02: since the links freeze a cable can touch another, a pin or a
 * device without being joined, and touching but unjoined must look unjoined; "the look is going to be critical"). Added
 * material means joined: a sleeve where a branch is spliced onto a run (or three ends of a run meet), a bridge band
 * across two bodies joined side by side over a block face (each block draws its half), a ferrule where a cable ends on
 * a terminal, a clamp where it taps one in passing, a lug at a machine's terminal plate. Nothing marks a run's
 * continuation: a continuous cable is its own proof. An end with no joint is drawn short (VoxelGeometry), so a butt or
 * an end merely lying on another body shows a gap.
 * <p>
 * The server derives the marks from the stored joints ({@link #derive}) just before a publish and after every connect
 * (a change publishes again); the client reads them with the piece (CablePart.marks, endsJoined) and VoxelGeometry
 * draws them. Joints name pieces by id and pins by slot and edge, which the client can't resolve, so each mark carries
 * its own point: 5 bytes {kind, arg, x, y, z}, the point in half voxels, block-local.
 */
public final class CableMarks {
    private CableMarks() {
    }

    public static final byte[] NONE = new byte[0];
    /** Bytes per mark. */
    public static final int SIZE = 5;
    /** Kinds: a sleeve round this piece at the point (a splice, a junction of ends, a terminal tapped in passing); a
     *  bridge band, this piece's half from its far side to the block face the point is on (arg: that face, 3D value);
     *  a ferrule at end arg (a terminal); a lug at end arg (a machine beside: a lug if it has a terminal plate there,
     *  else a ferrule). */
    public static final int SLEEVE = 0, BRIDGE = 1, FERRULE = 2, LUG = 3;
    /** How near an end (voxels along the face) a terminal's point makes it the end's ferrule rather than a tap's clamp. */
    static final int AT_END = 2;

    /** One mark read back: kind, arg, point (voxels). */
    public record Mark(int kind, int arg, double x, double y, double z) {
        public double[] point() {
            return new double[]{x, y, z};
        }
    }

    public static List<Mark> read(byte[] b) {
        List<Mark> out = new ArrayList<>();
        for (int i = 0; i + SIZE <= b.length; i += SIZE)
            out.add(new Mark(b[i], b[i + 1], (b[i + 2] & 255) / 2.0, (b[i + 3] & 255) / 2.0, (b[i + 4] & 255) / 2.0));
        return out;
    }

    /**
     * Sets every cable piece's marks and joined ends in node from its joints, as the client is to draw them; true if
     * any changed. Joints a rule recorded by itself (CablePart.ruleOnly) count only when they are links (links not
     * frozen).
     */
    public static boolean derive(VoxelNode node) {
        java.util.Map<CablePart, Builder> by = new java.util.IdentityHashMap<>();
        List<CablePart> pieces = new ArrayList<>();
        for (VoxelPart p : node.parts) if (p instanceof CablePart c) pieces.add(c);
        for (CablePart c : pieces) by.put(c, new Builder());
        Set<String> sleeved = new HashSet<>();
        for (CablePart c : pieces) {
            Builder b = by.get(c);
            if (c.isKnuckle()) {
                b.ends = 3;
                continue;
            }
            int[] contsAt = new int[2];
            for (int[] j : c.joints) {
                if (!counts(c, j)) continue;
                int end = j[1];
                if (end == 0 || end == 1) b.ends |= 1 << end;
                switch (CableLinks.kind(j)) {
                    case CableLinks.CONT -> {
                        if ((end == 0 || end == 1) && j[2] == 0 && j[3] == 0 && j[4] == 0) contsAt[end]++;
                    }
                    case CableLinks.SPLICE -> {
                        if (j[2] != 0 || j[3] != 0 || j[4] != 0 || j.length < 9) continue;   // (a splice across a face: none drawn)
                        for (CablePart t : pieces)
                            if (t.id == j[5] && !t.isKnuckle() && sleeved.add(t.face + ":" + j[6] + "," + j[7] + "," + j[8]))
                                by.get(t).add(SLEEVE, 0, j[6], j[7], j[8]);
                    }
                    case CableLinks.TOUCH -> bridge(node, c, j, b);
                    case CableLinks.TERM_ELEMENT, CableLinks.TERM_FITTING -> {
                        if (end == 0 || end == 1) {
                            int[] e = c.ends()[end];
                            b.add(FERRULE, end, e[0], e[1], e[2]);
                        } else {
                            double[] at = CableLinks.kind(j) == CableLinks.TERM_ELEMENT ? pinPoint(node, j) : fittingPoint(node, j);
                            if (at != null) atPoint(c, at, b);
                        }
                    }
                    case CableLinks.TERM_NEIGHBOUR -> {
                        if (end == 0 || end == 1) {
                            int[] e = c.ends()[end];
                            b.add(LUG, end, e[0], e[1], e[2]);
                        }
                    }
                    default -> {
                    }
                }
            }
            // three or more ends of one run at a point (a branch at a corner of the run): a sleeve there, once
            for (int e = 0; e < 2; e++) {
                if (contsAt[e] < 2) continue;
                int[] p = c.ends()[e];
                if (sleeved.add(c.face + ":" + p[0] + "," + p[1] + "," + p[2])) b.add(SLEEVE, 0, p[0], p[1], p[2]);
            }
        }
        boolean changed = false;
        for (CablePart c : pieces) {
            Builder b = by.get(c);
            byte[] m = b.bytes();
            if (!java.util.Arrays.equals(m, c.marks) || b.ends != c.endsJoined) changed = true;
            c.marks = m;
            c.endsJoined = b.ends;
        }
        return changed;
    }

    /** Is joint j of c a link (a rule's own joint only while the rules decide links)? */
    static boolean counts(CablePart c, int[] j) {
        return !c.ruleOnly.contains(j) || !VoxelNode.linksFrozen;
    }

    /** A terminal at point p (block voxels) on c: a ferrule at the end it is at, or a clamp round c there (a tap). */
    static void atPoint(CablePart c, double[] p, Builder b) {
        int n = CablePart.normalAxis(c.face);
        int[][] ends = c.ends();
        for (int e = 0; e < 2; e++) {
            double d = 0;
            for (int a = 0; a < 3; a++) if (a != n) d += Math.abs(ends[e][a] - p[a]);
            if (d <= AT_END) {
                b.add(FERRULE, e, ends[e][0], ends[e][1], ends[e][2]);
                return;
            }
        }
        double[] q = nearestOnLine(c, p);
        b.add(SLEEVE, 0, q[0], q[1], q[2]);
    }

    /** The point of c's centre line nearest p. */
    static double[] nearestOnLine(CablePart c, double[] p) {
        int[] q = c.points;
        double best = Double.MAX_VALUE;
        double[] out = {q[0], q[1], q[2]};
        for (int i = 3; i < q.length; i += 3) {
            double[] r = new double[3];
            for (int a = 0; a < 3; a++) {
                double lo = Math.min(q[i - 3 + a], q[i + a]), hi = Math.max(q[i - 3 + a], q[i + a]);
                r[a] = Math.max(lo, Math.min(hi, p[a]));
            }
            double d = 0;
            for (int a = 0; a < 3; a++) d += (r[a] - p[a]) * (r[a] - p[a]);
            if (d < best) {
                best = d;
                out = r;
            }
        }
        return out;
    }

    /** The middle of a pin's contact (this block's voxels) that TERM_ELEMENT joint j names, or null. */
    static double[] pinPoint(VoxelNode node, int[] j) {
        VoxelNode at = j[2] == 0 && j[3] == 0 && j[4] == 0 ? node : neighbour(node, j[2], j[3], j[4]);
        if (at == null || j.length < 7) return null;
        var e = at.getElement(j[5]);
        if (e == null || j[5] < 6) return null;   // (a face slot's edges are ends: their joints name the end)
        for (VoxelNode.Pin pin : VoxelNode.pins(e))
            if (pin.lrdu().toInt() == j[6]) return middle(pin.contact(), j[2], j[3], j[4]);
        return null;
    }

    /** The middle of the pin's contact of the fitting TERM_FITTING joint j names (this block's voxels), or null. */
    static double[] fittingPoint(VoxelNode node, int[] j) {
        boolean across = j.length >= 8;
        int dx = across ? j[5] : 0, dy = across ? j[6] : 0, dz = across ? j[7] : 0;
        VoxelNode at = across ? neighbour(node, dx, dy, dz) : node;
        if (at == null) return null;
        for (VoxelPart p : at.parts)
            if (p instanceof SignalFitting f && f.x() == j[2] && f.y() == j[3] && f.z() == j[4]) {
                int[][] pin = f.pin();
                return pin == null ? new double[]{f.x() + 16 * dx, f.y() + 16 * dy, f.z() + 16 * dz} : middle(pin[2], dx, dy, dz);
            }
        return null;
    }

    static double[] middle(int[] box, int dx, int dy, int dz) {
        return new double[]{(box[0] + box[3]) / 2.0 + 16 * dx, (box[1] + box[4]) / 2.0 + 16 * dy, (box[2] + box[5]) / 2.0 + 16 * dz};
    }

    /** The voxel block at offset (dx, dy, dz) (a face neighbour), or null. */
    static VoxelNode neighbour(VoxelNode node, int dx, int dy, int dz) {
        if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) != 1) return null;
        var d = mods.eln.misc.Direction.fromEnumFacing(net.minecraft.core.Direction.getNearest(dx, dy, dz, null));
        return node.getNeighbor(d) instanceof VoxelNode v ? v : null;
    }

    /** TOUCH joint j of c: c's half of a band across the two bodies, at the middle of the stretch where they touch. */
    static void bridge(VoxelNode node, CablePart c, int[] j, Builder b) {
        VoxelNode o = neighbour(node, j[2], j[3], j[4]);
        if (o == null) return;
        CablePart other = null;
        for (VoxelPart p : o.parts) if (p instanceof CablePart t && t.id == j[5]) other = t;
        if (other == null || other.isKnuckle()) return;
        int[] off = {j[2], j[3], j[4]};
        int fa = off[0] != 0 ? 0 : off[1] != 0 ? 1 : 2;
        boolean pos = off[fa] > 0;
        for (int[] mine : c.boxes())
            for (int[] theirs : other.boxes()) {
                // (touching across the face: mine reaches it, theirs starts there, and they overlap along it)
                if (pos ? mine[fa + 3] != 16 || theirs[fa] != 0 : mine[fa] != 0 || theirs[fa + 3] != 16) continue;
                double[] p = new double[3];
                boolean overlap = true;
                for (int a = 0; a < 3; a++) {
                    if (a == fa) continue;
                    double lo = Math.max(mine[a], theirs[a]), hi = Math.min(mine[a + 3], theirs[a + 3]);
                    if (hi <= lo) overlap = false;
                    p[a] = (lo + hi) / 2;
                }
                if (!overlap) continue;
                // (along the piece: the middle of the shared stretch; across it, on its centre line)
                double[] q = nearestOnLine(c, p);
                int n = CablePart.normalAxis(c.face);
                for (int a = 0; a < 3; a++) if (a != fa && a != n) q[a] = p[a];
                q[fa] = pos ? 16 : 0;
                int dir = fa == 1 ? (pos ? 1 : 0) : fa == 2 ? (pos ? 3 : 2) : (pos ? 5 : 4);
                b.add(BRIDGE, dir, q[0], q[1], q[2]);
                return;
            }
    }

    /** A piece's marks as they are gathered (no duplicates). */
    static final class Builder {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final Set<Long> seen = new HashSet<>();
        int ends;

        void add(int kind, int arg, double x, double y, double z) {
            int hx = half(x), hy = half(y), hz = half(z);
            long key = ((long) kind << 40) | ((long) (arg & 255) << 24) | ((long) hx << 16) | ((long) hy << 8) | hz;
            if (!seen.add(key)) return;
            out.write(kind);
            out.write(arg);
            out.write(hx);
            out.write(hy);
            out.write(hz);
        }

        static int half(double v) {
            return Math.max(0, Math.min(255, (int) Math.round(v * 2)));
        }

        byte[] bytes() {
            return out.size() == 0 ? NONE : out.toByteArray();
        }
    }

    /** Marks from {kind, arg, x, y, z} (voxels), as a publish would carry them: for tests and previews. */
    public static byte[] of(int[]... marks) {
        Builder b = new Builder();
        for (int[] k : marks) b.add(k[0], k[1], k[2], k[3], k[4]);
        return b.bytes();
    }

    /** The parts of node as a client reads them from its publish (marks derived first): for tests. */
    public static List<VoxelPart> published(VoxelNode node) {
        derive(node);
        List<VoxelPart> out = new ArrayList<>();
        try {
            for (VoxelPart p : node.parts) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                p.serialize(new java.io.DataOutputStream(b));
                VoxelPart q = VoxelPart.deserialize(p.kind(), new java.io.DataInputStream(new java.io.ByteArrayInputStream(b.toByteArray())));
                if (q != null) out.add(q);
            }
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
        return out;
    }
}
