package mods.eln.node.voxel;

import mods.eln.misc.Utils;
import java.util.ArrayList;
import java.util.List;

import static mods.eln.node.voxel.VoxelGeometry.add;
import static mods.eln.node.voxel.VoxelGeometry.lerp;
import static mods.eln.node.voxel.VoxelGeometry.scale;
import static mods.eln.node.voxel.VoxelGeometry.sub;
import static mods.eln.node.voxel.VoxelGeometry.unit;

/**
 * Where a laid cable lies, as one shape for the whole route (Baughn 1580733081307062342: cable locations from common
 * code, verified in tests; the renderer too simple to have continuity errors). Chains of rings, each ring the cable's
 * cross-section at one sample: its centre and two half-extent directions, n (the body's normal, away from the
 * support) and b (across). A ring's corners are {@code c + b x + n y}, x in [-width/2, width/2], y in [-height/2,
 * height/2]. Consecutive rings of a chain are joined by flat quads, so whatever the rings are the drawn cable is
 * watertight; the rings only decide where it lies and how thick it looks.
 *
 * <ul>
 * <li>Straight runs lie as their boxes do (CablePart.boxes): on the support, an odd width half a voxel to the high
 * side of its across axis.</li>
 * <li>Corners that bend toward the cable's back (the foot of a climb) or within its face (a turn on the floor) are
 * mitred: the ring lies on the bisector plane, stretched to meet both runs (the foot hugs what it climbs; a turn
 * keeps its square outer corner). A corner over an edge is a quarter turn of radius height/2 about the edge, its inner
 * side sharp, where both runs have room for it; else mitred too (Baughn 2026-12-03: the stripes curve round the
 * knee).</li>
 * <li>A corner no ring can make, because the runs either side are too short for its mitre or the cable must also
 * turn about its length (down a cable's side, then off along the floor), is a box over the corner, as the pieces'
 * boxes are drawn; the chains either side end flush on its faces.</li>
 * <li>Free spans hang as CableHang finds them; where a span meets a run, the joint is a mitre from the same rule.</li>
 * </ul>
 * Pure Java: the world is behind CableRouter.Space. Positions in world voxels.
 */
public final class CableShape {
    private CableShape() {
    }

    /** A ring's kind: a route end (capped), a sample along a smooth stretch (n and b unit), a mitre (n, b stretched),
     *  or a chain's end flush on a corner box (not capped). */
    public static final int END = 0, SMOOTH = 1, MITRE = 2, BUTT = 3;
    /** A ring where a piece's slice was cut between two rings (slices): on the quads between them, so not capped and
     *  not unit. */
    public static final int SEAM = 4;
    /** Stored units: centres in 1/64 voxel (a knee's rings on a thin cable are 1/16 voxel apart), frames in 1/4096. */
    static final int C_UNIT = 64, F_UNIT = 4096;
    /** Rings round an edge's quarter turn (CableKnees' knees too). */
    static final int LINKS = 6;
    /** The most a mitre stretches its ring (a hairpin pinches rather than spiking). */
    static final double MAX_STRETCH = 4;

    /** One cross-section: surface-line arc s (where on the route it belongs), centre c, half-extent directions n, b. */
    public record Ring(double s, double[] c, double[] n, double[] b, int kind) {
        /** Corner (x, y) of the section: c + b x + n y. */
        public double[] at(double x, double y) {
            return new double[]{c[0] + b[0] * x + n[0] * y, c[1] + b[1] * x + n[1] * y, c[2] + b[2] * x + n[2] * y};
        }
    }

    /** A box over a corner: surface-line arc s, bounds lo..hi, and the run into it (its direction t and normal n, for
     *  the stripes). */
    public record Box(double s, double[] lo, double[] hi, double[] t, double[] n) {
    }

    /** A route's shape: its chains of rings and its corner boxes, in route order, and the cross-section's size. */
    public record Shape(List<List<Ring>> chains, List<Box> boxes, double width, double height) {
        /** The four corners of ring r, in order round the section. */
        public double[][] corners(Ring r) {
            double w = width / 2, h = height / 2;
            return new double[][]{r.at(-w, -h), r.at(w, -h), r.at(w, h), r.at(-w, h)};
        }

        /** Every ring, chain after chain. */
        public List<Ring> rings() {
            List<Ring> out = new ArrayList<>();
            for (List<Ring> c : chains) out.addAll(c);
            return out;
        }
    }

    /** A piece's part of a shape: its stretches of the chains, and the corner boxes it draws. */
    public record Slice(List<List<Ring>> chains, List<Box> boxes) {
        public boolean isEmpty() {
            return chains.isEmpty() && boxes.isEmpty();
        }
    }

    static final double ARC_EPS = 1e-6;
    /** A piece ends on a ring this near its end (voxels), instead of on a seam beside it. */
    static final double SEAM_SNAP = 0.02;

    /**
     * Each piece's slice of shape (pieces as CableRouter.pieces cuts them, with their route arcs; one slice per piece, in
     * order). A piece over arcs lo..hi takes each chain from arc lo to arc hi, a SEAM ring put in where no ring is (the
     * neighbour computes the same one: the seam is identical). Where several rings share an arc (a knee's, all at its
     * corner) a piece ending there takes all of them and the one starting there the last, unless a piece lies at that
     * arc alone (a knuckle, a corner's stub: lo == hi), which takes them and leaves the piece ending there the first.
     * A box goes to the piece at its arc alone, else the first holding its arc, else the nearest. Stretches of fewer
     * than two rings are left out.
     */
    public static List<Slice> slices(Shape shape, List<CableRouter.Piece> pieces) {
        int np = pieces.size();
        List<Slice> out = new ArrayList<>();
        for (int i = 0; i < np; i++) out.add(new Slice(new ArrayList<>(), new ArrayList<>()));
        for (List<Ring> chain : shape.chains())
            for (int i = 0; i < np; i++) {
                CableRouter.Piece pc = pieces.get(i);
                if (Double.isNaN(pc.lo())) continue;
                List<Ring> sub = pc.hi() - pc.lo() < ARC_EPS
                    ? (pointOwner(pieces, pc.lo()) == i ? group(chain, pc.lo()) : List.of())
                    : stretchOf(chain, pc.lo(), pc.hi(), pointOwner(pieces, pc.hi()) >= 0);
                if (sub.size() >= 2) out.get(i).chains().add(sub);
            }
        for (Box b : shape.boxes()) {
            int own = pointOwner(pieces, b.s());
            if (own < 0) {
                double best = Double.MAX_VALUE;
                for (int i = 0; i < np; i++) {
                    CableRouter.Piece pc = pieces.get(i);
                    if (Double.isNaN(pc.lo())) continue;
                    double d = Math.max(0, Math.max(pc.lo() - b.s(), b.s() - pc.hi()));
                    if (d < best - ARC_EPS) {
                        best = d;
                        own = i;
                    }
                }
            }
            if (own >= 0) out.get(own).boxes().add(b);
        }
        return out;
    }

    /** The first piece lying at arc s alone (lo == hi == s), or -1. */
    static int pointOwner(List<CableRouter.Piece> pieces, double s) {
        for (int i = 0; i < pieces.size(); i++) {
            CableRouter.Piece pc = pieces.get(i);
            if (!Double.isNaN(pc.lo()) && pc.hi() - pc.lo() < ARC_EPS && Math.abs(pc.lo() - s) < ARC_EPS) return i;
        }
        return -1;
    }

    /** The chain's rings at arc s. */
    static List<Ring> group(List<Ring> chain, double s) {
        List<Ring> out = new ArrayList<>();
        for (Ring r : chain) if (Math.abs(r.s() - s) < ARC_EPS) out.add(r);
        return out;
    }

    /** The chain from arc lo to hi (lo < hi; see slices): from the last ring at lo, to the last ring at hi (the first if
     *  a piece lies at hi alone), SEAM rings where none is. */
    static List<Ring> stretchOf(List<Ring> chain, double lo, double hi, boolean pointAtHi) {
        List<Ring> out = new ArrayList<>();
        int n = chain.size();
        double cs = chain.get(0).s(), ce = chain.get(n - 1).s();
        if (hi < cs - ARC_EPS || lo > ce + ARC_EPS) return out;
        // start: the last ring at lo, or a seam before the first ring past lo
        int start = -1;
        for (int i = 0; i < n; i++) if (Math.abs(chain.get(i).s() - lo) < ARC_EPS) start = i;
        if (start < 0) {
            int j = 0;
            while (j < n && chain.get(j).s() < lo) j++;
            int at = by(chain, j - 1, lo);
            if (at < 0 && j > 0 && j < n) out.add(seam(chain.get(j - 1), chain.get(j), lo));
            start = at < 0 ? j : at;
        }
        // end: the last (or first) ring at hi, or a seam after the last ring before hi
        int end = -1;
        for (int i = 0; i < n; i++)
            if (Math.abs(chain.get(i).s() - hi) < ARC_EPS && (end < 0 || !pointAtHi)) end = i;
        Ring tail = null;
        if (end < 0) {
            int j = n - 1;
            while (j >= 0 && chain.get(j).s() > hi) j--;
            int at = by(chain, j, hi);
            if (at < 0 && j >= 0 && j < n - 1) tail = seam(chain.get(j), chain.get(j + 1), hi);
            end = at < 0 ? j : at;
        }
        for (int i = start; i <= end; i++) out.add(chain.get(i));
        if (tail != null) out.add(tail);
        return out;
    }

    /** Ring j or j + 1 of the chain, whichever lies so near arc s (between them) that the pieces part there: a seam
     *  beside it left a face of no width to draw. -1 if neither does. */
    private static int by(List<Ring> chain, int j, double s) {
        if (j < 0 || j + 1 >= chain.size()) return -1;
        return s - chain.get(j).s() < SEAM_SNAP ? j : chain.get(j + 1).s() - s < SEAM_SNAP ? j + 1 : -1;
    }

    /** The ring at arc s between rings a and b: on the quads joining them. Measured from the one that isn't a mitre: a
     *  mitre's centre lies up to height/2 short of its corner's arc, the others' over theirs (so a cut at a block's face
     *  lies on the face); between two mitres, or two others, in proportion. */
    static Ring seam(Ring a, Ring b, double s) {
        double len = VoxelGeometry.dist(a.c(), b.c());
        double u = b.s() - a.s() < 1e-12 ? 0 : (s - a.s()) / (b.s() - a.s());
        if (len > 1e-9 && (a.kind() == MITRE) != (b.kind() == MITRE))
            u = Utils.limit(a.kind() != MITRE ? (s - a.s()) / len : 1 - (b.s() - s) / len, 0, 1);
        return new Ring(s, lerp(a.c(), b.c(), u), lerp(a.n(), b.n(), u), lerp(a.b(), b.b(), u), SEAM);
    }

    /**
     * A slice as stored on its piece (CablePart.shape), local to block (bx, by, bz): {1 (version), chain count, per chain
     * its ring count and per ring kind, centre x3 (1/64 voxel from the block's corner), n x3, b x3 (1/4096); box count,
     * per box lo x3, hi x3 (1/64)}. Rounded once in world units, then the block's corner taken off (a whole number of
     * units): the ring two pieces share is the same on both. An empty slice is stored too ({1, 0, 0}: the piece draws
     * nothing, its share of the route drawn by a neighbour). Null if a value won't fit the published shorts.
     */
    public static int[] encode(Slice sl, long bx, long by, long bz) {
        long[] base = {bx * 16 * C_UNIT, by * 16 * C_UNIT, bz * 16 * C_UNIT};
        List<Integer> v = new ArrayList<>();
        v.add(1);
        v.add(sl.chains().size());
        for (List<Ring> c : sl.chains()) {
            v.add(c.size());
            for (Ring r : c) {
                v.add(r.kind());
                for (int k = 0; k < 3; k++) v.add((int) (Math.round(r.c()[k] * C_UNIT) - base[k]));
                for (int k = 0; k < 3; k++) v.add((int) Math.round(r.n()[k] * F_UNIT));
                for (int k = 0; k < 3; k++) v.add((int) Math.round(r.b()[k] * F_UNIT));
            }
        }
        v.add(sl.boxes().size());
        for (Box b : sl.boxes()) {
            for (int k = 0; k < 3; k++) v.add((int) (Math.round(b.lo()[k] * C_UNIT) - base[k]));
            for (int k = 0; k < 3; k++) v.add((int) (Math.round(b.hi()[k] * C_UNIT) - base[k]));
        }
        int[] out = new int[v.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = v.get(i);
            if (out[i] < Short.MIN_VALUE || out[i] > Short.MAX_VALUE) return null;
        }
        return out;
    }

    /** A stored slice in the block's voxels (0..16 across the block), or null if malformed. Ring arcs are not stored
     *  (0); a box's direction neither (null). */
    public static Slice decode(int[] a) {
        if (a == null || a.length < 2 || a[0] != 1) return null;
        try {
            int i = 1;
            List<List<Ring>> chains = new ArrayList<>();
            int nc = a[i++];
            if (nc < 0) return null;
            for (int c = 0; c < nc; c++) {
                int nr = a[i++];
                if (nr < 0) return null;
                List<Ring> rs = new ArrayList<>();
                for (int r = 0; r < nr; r++, i += 10) {
                    double[] ce = {a[i + 1] / (double) C_UNIT, a[i + 2] / (double) C_UNIT, a[i + 3] / (double) C_UNIT};
                    double[] n = {a[i + 4] / (double) F_UNIT, a[i + 5] / (double) F_UNIT, a[i + 6] / (double) F_UNIT};
                    double[] b = {a[i + 7] / (double) F_UNIT, a[i + 8] / (double) F_UNIT, a[i + 9] / (double) F_UNIT};
                    rs.add(new Ring(0, ce, n, b, a[i]));
                }
                chains.add(rs);
            }
            int nb = a[i++];
            if (nb < 0) return null;
            List<Box> boxes = new ArrayList<>();
            for (int b = 0; b < nb; b++, i += 6)
                boxes.add(new Box(0, new double[]{a[i] / (double) C_UNIT, a[i + 1] / (double) C_UNIT, a[i + 2] / (double) C_UNIT},
                    new double[]{a[i + 3] / (double) C_UNIT, a[i + 4] / (double) C_UNIT, a[i + 5] / (double) C_UNIT}, null, null));
            return i == a.length ? new Slice(chains, boxes) : null;
        } catch (ArrayIndexOutOfBoundsException e) {
            return null;
        }
    }

    /**
     * A stored slice (encode, block-local) cut down to the stretch of its piece's polyline (points, voxels) from arc lo
     * to hi (voxels from its first point): what a piece keeps of its shape when a device cuts or trims it
     * (DevicePlacer). The rings are placed along the line in order (arcsAlong); where the stretch ends between two rings
     * an END ring goes in between them on the cut's plane, and a ring left at a cut end becomes END (capped). A box goes
     * with its centre. Null (the piece is drawn from its boxes) if shape is null or unreadable, if a cut falls on a mitre,
     * a knee's turn or a corner box's end (its cap would lie askew), if nothing is left, or if it won't fit (encode).
     */
    public static int[] clip(int[] shape, int[] points, double lo, double hi) {
        Slice sl = decode(shape);
        if (sl == null) return null;
        double len = arcAt(points, new double[]{points[points.length - 3], points[points.length - 2], points[points.length - 1]});
        boolean cutLo = lo > ARC_EPS, cutHi = hi < len - ARC_EPS;
        double[] planeLo = planeAt(points, lo), planeHi = planeAt(points, hi);
        List<List<Ring>> chains = new ArrayList<>();
        for (List<Ring> chain : sl.chains()) {
            int n = chain.size();
            double[] a = arcsAlong(points, chain);
            List<Ring> out = new ArrayList<>();
            List<Double> at = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                Ring r = chain.get(i);
                if (i > 0 && a[i] - a[i - 1] > ARC_EPS) {
                    Ring p = chain.get(i - 1);
                    if (a[i - 1] < lo - ARC_EPS && a[i] > lo + ARC_EPS) {
                        out.add(between(p, r, (lo - a[i - 1]) / (a[i] - a[i - 1]), planeLo));
                        at.add(lo);
                    }
                    if (a[i - 1] < hi - ARC_EPS && a[i] > hi + ARC_EPS) {
                        out.add(between(p, r, (hi - a[i - 1]) / (a[i] - a[i - 1]), planeHi));
                        at.add(hi);
                    }
                }
                if (a[i] >= lo - ARC_EPS && a[i] <= hi + ARC_EPS) {
                    out.add(r);
                    at.add(a[i]);
                }
            }
            if (out.size() < 2) continue;
            int e = out.size() - 1;
            for (int k : new int[]{0, e})
                if ((k == 0 ? cutLo : cutHi) && Math.abs(at.get(k) - (k == 0 ? lo : hi)) < ARC_EPS) {
                    int kind = out.get(k).kind();
                    if (kind == MITRE || kind == BUTT) return null;
                    double[] plane = k == 0 ? planeLo : planeHi;   // (nor on a knee's turned ring)
                    if (Math.abs(out.get(k).n()[(int) plane[0]]) > 0.01 || Math.abs(out.get(k).b()[(int) plane[0]]) > 0.01) return null;
                    out.set(k, asEnd(out.get(k)));
                }
            chains.add(out);
        }
        List<Box> boxes = new ArrayList<>();
        for (Box b : sl.boxes()) {
            double s = arcAt(points, lerp(b.lo(), b.hi(), 0.5));
            if (s >= lo - ARC_EPS && s <= hi + ARC_EPS) boxes.add(b);
        }
        return chains.isEmpty() && boxes.isEmpty() ? null : encode(new Slice(chains, boxes), 0, 0, 0);
    }

    /** Each ring's arc along the polyline (voxels from its first point): its nearest point on a segment no earlier than
     *  the last ring's (the earliest of equals), never going back. In order, so a hairpin's return leg, as near to its
     *  first leg as to its own, goes on its own. */
    static double[] arcsAlong(int[] points, List<Ring> rings) {
        int segs = points.length / 3 - 1, cur = 0;
        double[] out = new double[rings.size()];
        double[] start = new double[segs + 1];
        for (int i = 0; i < segs; i++)
            start[i + 1] = start[i] + Math.abs(points[3 * i + 3] - points[3 * i]) + Math.abs(points[3 * i + 4] - points[3 * i + 1]) + Math.abs(points[3 * i + 5] - points[3 * i + 2]);
        for (int r = 0; r < rings.size(); r++) {
            double[] p = rings.get(r).c();
            double best = Double.MAX_VALUE, arc = 0;
            int at = cur;
            for (int i = cur; i < segs; i++) {
                double[] q0 = {points[3 * i], points[3 * i + 1], points[3 * i + 2]};
                double[] d = {points[3 * i + 3] - q0[0], points[3 * i + 4] - q0[1], points[3 * i + 5] - q0[2]};
                double l2 = d[0] * d[0] + d[1] * d[1] + d[2] * d[2];
                double u = l2 < 1e-12 ? 0 : Utils.limit(((p[0] - q0[0]) * d[0] + (p[1] - q0[1]) * d[1] + (p[2] - q0[2]) * d[2]) / l2, 0, 1);
                double dx = q0[0] + d[0] * u - p[0], dy = q0[1] + d[1] * u - p[1], dz = q0[2] + d[2] * u - p[2];
                double dd = dx * dx + dy * dy + dz * dz;
                if (dd < best - 1e-9) {
                    best = dd;
                    arc = start[i] + u * Math.sqrt(l2);
                    at = i;
                }
            }
            cur = at;
            out[r] = Math.max(r > 0 ? out[r - 1] : 0, arc);
        }
        return out;
    }

    /** The ring between a and b where their centres cross plane {axis, coordinate} (else u of the way), as an END (a
     *  cut's cap: its centre on the cut's plane, though a mitre's centre lies off the piece's line), square on the
     *  plane: n and b lose their part along the axis (a mitre's stretch) and are unit again. Not seam: decoded rings
     *  carry no arc. */
    static Ring between(Ring a, Ring b, double u, double[] plane) {
        int ax = (int) plane[0];
        double d = b.c()[ax] - a.c()[ax];
        if (Math.abs(d) > 1e-9) u = Utils.limit((plane[1] - a.c()[ax]) / d, 0, 1);
        double[] n = lerp(a.n(), b.n(), u), bn = lerp(a.b(), b.b(), u);
        n[ax] = 0;
        bn[ax] = 0;
        return new Ring(0, lerp(a.c(), b.c(), u), unit(n), unit(bn), END);
    }

    static Ring asEnd(Ring r) {
        return new Ring(r.s(), r.c(), r.n(), r.b(), END);
    }

    /** The plane across the polyline at arc s: {its segment's axis there, the coordinate}. */
    static double[] planeAt(int[] points, double s) {
        double run = 0;
        int last = 0;
        for (int i = 3; i < points.length; i += 3) {
            int ax = points[i] != points[i - 3] ? 0 : points[i + 1] != points[i - 2] ? 1 : 2;
            double l = Math.abs(points[i + ax] - points[i - 3 + ax]);
            if (l == 0) continue;
            last = ax;
            if (s <= run + l + ARC_EPS)
                return new double[]{ax, points[i - 3 + ax] + Math.signum(points[i + ax] - points[i - 3 + ax]) * (s - run)};
            run += l;
        }
        return new double[]{last, points[points.length - 3 + last]};
    }

    /** The arc (voxels from the first point) of the point on the polyline (x y z per point) nearest to p. */
    static double arcAt(int[] points, double[] p) {
        double best = Double.MAX_VALUE, arc = 0, run = 0;
        for (int i = 3; i < points.length; i += 3) {
            double[] q0 = {points[i - 3], points[i - 2], points[i - 1]}, d = {points[i] - q0[0], points[i + 1] - q0[1], points[i + 2] - q0[2]};
            double l2 = d[0] * d[0] + d[1] * d[1] + d[2] * d[2], l = Math.sqrt(l2);
            double u = l2 < 1e-12 ? 0 : Utils.limit(((p[0] - q0[0]) * d[0] + (p[1] - q0[1]) * d[1] + (p[2] - q0[2]) * d[2]) / l2, 0, 1);
            double dx = q0[0] + d[0] * u - p[0], dy = q0[1] + d[1] * u - p[1], dz = q0[2] + d[2] * u - p[2];
            double dd = dx * dx + dy * dy + dz * dz;
            if (dd < best - 1e-9) {
                best = dd;
                arc = run + u * l;
            }
            run += l;
        }
        return arc;
    }

    /** A straight segment of the surface line: from p0 to p1 on face attach, its arc range, and its frame. */
    record Seg(double[] p0, double[] p1, double s0, double s1, double[] t, double[] n, double[] b, double[] o, boolean convexBefore) {
        /** The centre line's point over surface arc s. */
        double[] centre(double s) {
            double u = s - s0;
            return new double[]{p0[0] + o[0] + t[0] * u, p0[1] + o[1] + t[1] * u, p0[2] + o[2] + t[2] * u};
        }

        int axis() {
            return Math.abs(t[0]) > 0.5 ? 0 : Math.abs(t[1]) > 0.5 ? 1 : 2;
        }

        /** The surface arc where the centre line reaches coordinate v on its axis. */
        double sAt(double v) {
            int a = axis();
            return s0 + (v - p0[a]) * Math.signum(t[a]);
        }
    }

    /** Collects the chains and boxes in route order. */
    static final class Builder {
        /** What's in the way (a corner box keeps out of it where it can), or null. */
        final CableRouter.Space space;
        final List<List<Ring>> chains = new ArrayList<>();
        final List<Box> boxes = new ArrayList<>();
        List<Ring> cur;

        Builder(CableRouter.Space space) {
            this.space = space;
        }

        void ring(Ring r) {
            if (cur == null) {
                cur = new ArrayList<>();
                chains.add(cur);
            }
            cur.add(r);
        }

        /** The current chain's last ring, or null (none, or a box came last). */
        Ring last() {
            return cur == null || cur.isEmpty() ? null : cur.get(cur.size() - 1);
        }

        void cut() {
            cur = null;
        }
    }

    /** The shape of a route (steps as the router gives them) of kind in space, hung as CableHang hangs it. */
    public static Shape of(List<CableRouter.Step> steps, RouteKind kind, CableRouter.Space space) {
        return of(steps, kind.width(), kind.height(), CableHang.hangs(space, kind, steps), space);
    }

    /** ... with its hung spans given (space: what's in the way, or null). */
    static Shape of(List<CableRouter.Step> steps, double width, double height, List<CableHang.Hang> hangs, CableRouter.Space space) {
        List<Seg> segs = segments(steps, width, height);
        Builder out = new Builder(space);
        if (segs.isEmpty()) return new Shape(out.chains, out.boxes, width, height);
        double total = segs.get(segs.size() - 1).s1();
        // the supported stretches between hung spans, each drawn straight; the spans hung between them
        double at = 0;
        boolean onHang = false;
        for (CableHang.Hang h : hangs) {
            if (h.from() > at + 1e-9) {
                stretch(out, segs, at, h.from(), width, height);
                onHang = false;
            }
            hang(out, segs, h, height, onHang);
            onHang = true;
            at = h.to();
        }
        if (total > at + 1e-9 || out.chains.isEmpty() && out.boxes.isEmpty()) stretch(out, segs, at, total, width, height);
        // (the route's own ends, where a chain is there)
        if (!out.chains.isEmpty()) {
            List<Ring> first = out.chains.get(0), last = out.chains.get(out.chains.size() - 1);
            if (first.get(0).s() < 1e-9) first.set(0, kindOf(first.get(0), END));
            if (last.get(last.size() - 1).s() > total - 1e-9) last.set(last.size() - 1, kindOf(last.get(last.size() - 1), END));
        }
        return new Shape(out.chains, out.boxes, width, height);
    }

    /** The shape of a route (steps) whose ends are joined where it starts (Laying.closing), turning there on one face: they meet
     *  in a mitre, as at any other turn, not each square at the point with the corner's outside missing. */
    static void close(Shape shape, List<CableRouter.Step> steps) {
        List<Seg> segs = segments(steps, shape.width(), shape.height());
        if (segs.isEmpty() || shape.chains().isEmpty()) return;
        List<Ring> first = shape.chains().getFirst(), last = shape.chains().getLast();
        Seg in = segs.get(segs.size() - 1), on = segs.get(0);
        Ring end = last.get(last.size() - 1), start = first.get(0);
        if (start.kind() != END || end.kind() != END || !java.util.Arrays.equals(in.p1(), on.p0()) || VoxelGeometry.dot(in.n(), on.n()) < 0.5
            || Math.abs(VoxelGeometry.dot(in.t(), on.t())) > 0.5) return;
        Ring m = mitre(0, meet(in, on), in.t(), in.n(), in.b(), on.t(), on.n(), on.b());
        double reach = reach(m, on.t(), shape.width(), shape.height());
        if (in.s1() - in.s0() < 2 * reach || on.s1() - on.s0() < 2 * reach) return;   // (too short for it: left square)
        first.set(0, m);
        last.set(last.size() - 1, new Ring(end.s(), m.c(), m.n(), m.b(), MITRE));
    }

    static Ring kindOf(Ring r, int kind) {
        return new Ring(r.s(), r.c(), r.n(), r.b(), kind);
    }

    /** The route's straight segments with their frames and centre-line offsets. */
    static List<Seg> segments(List<CableRouter.Step> steps, double width, double height) {
        List<Seg> out = new ArrayList<>();
        double s = 0;
        boolean convex = false;
        for (int i = 1; i < steps.size(); i++) {
            CableRouter.Step a = steps.get(i - 1), b = steps.get(i);
            int d = CableRouter.dirOf(a, b);
            if (d < 0) {   // (a corner: the same point, a new face; over an edge if marked outer)
                convex |= b.outer();
                continue;
            }
            double[] p0 = {a.x(), a.y(), a.z()}, p1 = {b.x(), b.y(), b.z()};
            double len = VoxelGeometry.dist(p0, p1);
            double[] t = {CableRouter.DV[d][0], CableRouter.DV[d][1], CableRouter.DV[d][2]};
            double[] n = CableHang.away(b.attach());
            double[] bb = VoxelGeometry.cross(t, n);
            // (centred over its line; an odd width's box reaches half a voxel further on its across axis's + side)
            double[] o = {n[0] * height / 2, n[1] * height / 2, n[2] * height / 2};
            if (Math.round(width) % 2 == 1) for (int k = 0; k < 3; k++) o[k] += 0.5 * Math.abs(bb[k]);
            out.add(new Seg(p0, p1, s, s + len, t, n, bb, o, convex));
            convex = false;
            s += len;
        }
        return out;
    }

    /**
     * The supported stretch over surface arc [from, to]: the segments in it (cut at from and to), each corner turned
     * round its edge, mitred, or boxed (see the class comment), a ring at each end.
     */
    static void stretch(Builder out, List<Seg> segs, double from, double to, double width, double height) {
        List<Seg> in = new ArrayList<>();
        for (Seg g : segs) {
            if (g.s1() < from - 1e-9 || g.s0() > to + 1e-9) continue;
            // (a corner exactly at from or to belongs to the hung span beyond: only the segment on this side)
            if (g.s1() <= from + 1e-9 && g.s1() - g.s0() > 1e-9 && to - from > 1e-9) continue;
            if (g.s0() >= to - 1e-9 && g.s1() - g.s0() > 1e-9 && to - from > 1e-9) continue;
            in.add(g);
        }
        if (in.isEmpty()) return;
        int m = in.size();
        // corner k joins in[k-1] and in[k]: where their centre lines meet, and whether a ring can make it at all
        double[][] vtx = new double[m][];
        double[] radius = new double[m], ext = new double[m];
        boolean[] boxed = new boolean[m];
        for (int k = 1; k < m; k++) {
            Seg a = in.get(k - 1), b = in.get(k);
            vtx[k] = meet(a, b);
            boxed[k] = vtx[k] == null || twisted(a, b);
            // (over an edge only where the cable bends toward its support: the router also marks an inner corner outer
            // when the wall it turns up is missing, and there is no edge to go round there)
            radius[k] = !boxed[k] && b.convexBefore() && VoxelGeometry.dot(a.n(), b.t()) < -0.5 ? height / 2 : 0;
        }
        // the centre line's ends on each segment, from the stretch's ends and the corners' meeting points
        double[] lo = new double[m], hi = new double[m];
        for (int k = 0; k < m; k++) {
            Seg g = in.get(k);
            lo[k] = k == 0 || vtx[k] == null ? Math.max(g.s0(), from) - g.s0() : VoxelGeometry.dot(sub(vtx[k], g.centre(g.s0())), g.t());
            hi[k] = k == m - 1 || vtx[k + 1] == null ? Math.min(g.s1(), to) - g.s0() : VoxelGeometry.dot(sub(vtx[k + 1], g.centre(g.s0())), g.t());
        }
        // how far each corner's rings reach along its runs: a turn its radius, a mitre its stretch; a run too short for
        // both its corners turns an edge's turn into a mitre, then a mitre into a box
        boolean changed = true;
        while (changed) {
            changed = false;
            for (int k = 1; k < m; k++) {
                if (boxed[k]) continue;
                Seg a = in.get(k - 1), b = in.get(k);
                ext[k] = radius[k] > 0 ? radius[k] : reach(mitre(0, vtx[k], a.t(), a.n(), a.b(), b.t(), b.n(), b.b()), b.t(), width, height);
            }
            for (int k = 0; k < m && !changed; k++) {
                double need = (k > 0 && !boxed[k] ? ext[k] : 0) + (k + 1 < m && !boxed[k + 1] ? ext[k + 1] : 0);
                if (need <= 0 || hi[k] - lo[k] >= need - 1e-9) continue;
                int c = k > 0 && !boxed[k] && (k + 1 >= m || boxed[k + 1] || ext[k] >= ext[k + 1]) ? k : k + 1;
                if (radius[c] > 0) radius[c] = 0;
                else boxed[c] = true;
                changed = true;
            }
        }
        // boxed corners next to each other share one box while the run between them is swallowed by it
        List<int[]> clusters = new ArrayList<>();   // {first corner, last corner}
        List<double[][]> cbox = new ArrayList<>();
        for (int k = 1; k < m; k++) {
            if (!boxed[k]) continue;
            double[][] bx = cornerBox(in.get(k - 1), in.get(k), width, height, out.space);
            if (!clusters.isEmpty() && clusters.get(clusters.size() - 1)[1] == k - 1) {
                int[] cl = clusters.get(clusters.size() - 1);
                cl[1] = k;
                cbox.set(cbox.size() - 1, union(cbox.get(cbox.size() - 1), bx));
            } else {
                clusters.add(new int[]{k, k});
                cbox.add(bx);
            }
        }
        // (a run left with no length between two boxes, or between a box and a ring corner, joins the box)
        changed = true;
        while (changed) {
            changed = false;
            for (int q = 0; q < clusters.size() && !changed; q++) {
                int[] cl = clusters.get(q);
                double[][] bx = cbox.get(q);
                Seg before = in.get(cl[0] - 1), after = in.get(cl[1]);
                double entry = before.sAt(enter(before, bx));
                double startBefore = cl[0] - 1 == 0 ? Math.max(before.s0(), from) : before.s0() + lo[cl[0] - 1];
                if (cl[0] - 1 > 0 && entry < startBefore + ext(boxed, ext, cl[0] - 1) - 1e-9) {
                    grow(clusters, cbox, q, cl[0] - 1, in, width, height, boxed, true, out.space);
                    changed = true;
                    continue;
                }
                double exit = after.sAt(leave(after, bx));
                double endAfter = cl[1] == m - 1 ? Math.min(after.s1(), to) : after.s0() + hi[cl[1]];
                if (cl[1] + 1 < m && exit > endAfter - ext(boxed, ext, cl[1] + 1) + 1e-9) {
                    grow(clusters, cbox, q, cl[1] + 1, in, width, height, boxed, false, out.space);
                    changed = true;
                }
            }
        }
        int[] clusterOf = new int[m];
        java.util.Arrays.fill(clusterOf, -1);
        for (int c = 0; c < clusters.size(); c++) for (int k = clusters.get(c)[0]; k <= clusters.get(c)[1]; k++) clusterOf[k] = c;
        for (int k = 0; k < m; k++) {
            Seg g = in.get(k);
            double start = Math.max(g.s0(), from), end = Math.min(g.s1(), to);
            // where this run's chain starts: the stretch's start, a ring corner's rings (laid by the run before), or flush
            // on the far face of the box over the corner before it
            if (k == 0) {
                out.ring(new Ring(start, g.centre(start), g.n().clone(), g.b().clone(), out.last() == null ? END : MITRE));
                joinHangToRun(out, g);
            } else if (clusterOf[k] >= 0) {
                int[] cl = clusters.get(clusterOf[k]);
                if (k < cl[1]) continue;   // (between two corners of one box: swallowed)
                double s = g.sAt(leave(g, cbox.get(clusterOf[k])));
                if (k == m - 1 && s >= end - 1e-9) continue;   // (the box holds the stretch's end)
                out.ring(new Ring(s, g.centre(s), g.n().clone(), g.b().clone(), BUTT));
            }
            if (k + 1 < m) {
                Seg h = in.get(k + 1);
                double sc = h.s0();   // (the corner's surface arc)
                if (clusterOf[k + 1] >= 0) {
                    double[][] bx = cbox.get(clusterOf[k + 1]);
                    double s = g.sAt(enter(g, bx));
                    if (out.last() != null) {
                        // (rings at or past where the box begins are the box's: the stretch's start, or a hung span's
                        // landing just before the corner; a chain left with none goes)
                        while (!out.cur.isEmpty() && out.last().s() >= s - 1e-9) out.cur.remove(out.cur.size() - 1);
                        if (out.cur.isEmpty()) out.chains.remove(out.chains.size() - 1);
                        else out.ring(new Ring(s, g.centre(s), g.n().clone(), g.b().clone(), BUTT));
                    }
                    out.cut();
                    out.boxes.add(new Box(sc, bx[0], bx[1], g.t().clone(), g.n().clone()));
                } else if (radius[k + 1] > 0) arc(out, g, h, vtx[k + 1], radius[k + 1], sc);
                else out.ring(mitre(sc, vtx[k + 1], g.t(), g.n(), g.b(), h.t(), h.n(), h.b()));
            } else out.ring(new Ring(end, g.centre(end), g.n().clone(), g.b().clone(), SMOOTH));
        }
    }

    static double ext(boolean[] boxed, double[] ext, int k) {
        return boxed[k] ? 0 : ext[k];
    }

    /** Merge corner k into cluster q (before it or after it), its box grown to hold k's. */
    static void grow(List<int[]> clusters, List<double[][]> cbox, int q, int k, List<Seg> in, double width, double height, boolean[] boxed, boolean before,
                     CableRouter.Space space) {
        boxed[k] = true;
        int[] cl = clusters.get(q);
        double[][] bx = union(cbox.get(q), cornerBox(in.get(k - 1), in.get(k), width, height, space));
        if (before) cl[0] = k;
        else cl[1] = k;
        // (a neighbouring cluster now touching this one merges into it)
        if (before && q > 0 && clusters.get(q - 1)[1] >= k - 1) {
            int[] prev = clusters.get(q - 1);
            cl[0] = prev[0];
            bx = union(bx, cbox.get(q - 1));
            clusters.remove(q - 1);
            cbox.remove(q - 1);
            q--;
        } else if (!before && q + 1 < clusters.size() && clusters.get(q + 1)[0] <= k + 1) {
            int[] next = clusters.get(q + 1);
            cl[1] = next[1];
            bx = union(bx, cbox.get(q + 1));
            clusters.remove(q + 1);
            cbox.remove(q + 1);
        }
        cbox.set(q, bx);
    }

    /** The coordinate on g's axis where g, running on, enters box bx. */
    static double enter(Seg g, double[][] bx) {
        int a = g.axis();
        return g.t()[a] > 0 ? bx[0][a] : bx[1][a];
    }

    /** The coordinate on g's axis where g, running on, leaves box bx. */
    static double leave(Seg g, double[][] bx) {
        int a = g.axis();
        return g.t()[a] > 0 ? bx[1][a] : bx[0][a];
    }

    /** The box over the corner where run a meets run b: round both runs' sections at the corner's point. */
    static double[][] cornerBox(Seg a, Seg b, double width, double height, CableRouter.Space space) {
        double[] p = a.p1();
        double[][] bx = {{Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE}, {-Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE}};
        for (Seg g : new Seg[]{a, b}) {
            double[] c = add(p, g.o());
            for (int sx = -1; sx <= 1; sx += 2)
                for (int sy = -1; sy <= 1; sy += 2) {
                    double[] q = add(c, add(scale(g.b(), sx * width / 2), scale(g.n(), sy * height / 2)));
                    for (int i = 0; i < 3; i++) {
                        bx[0][i] = Math.min(bx[0][i], q[i]);
                        bx[1][i] = Math.max(bx[1][i], q[i]);
                    }
                }
        }
        // (both sections in one plane: the cable rolls over an edge and goes on the same way. The box reaches half the
        // width back or on along the edge, whichever is clear of what's in the way (both ways reached into the runs'
        // supports), so the runs meet over an area; neither clear, it stays flat, not drawn, the runs' ends meeting as
        // they are)
        for (int i = 0; i < 3; i++)
            if (bx[1][i] - bx[0][i] < 1e-6)
                for (int side = -1; side <= 1; side += 2) {
                    double[][] t = {bx[0].clone(), bx[1].clone()};
                    t[side < 0 ? 0 : 1][i] = p[i] + side * width / 2;
                    if (space != null && !clear(space, t)) continue;
                    bx = t;
                    break;
                }
        return bx;
    }

    /** Is box bx (world voxels) clear of space's blocked voxels, a hair in from its faces? */
    static boolean clear(CableRouter.Space space, double[][] bx) {
        long[] lo = new long[3], hi = new long[3];
        for (int i = 0; i < 3; i++) {
            lo[i] = (long) Math.floor(bx[0][i] + 0.01);
            hi[i] = (long) Math.ceil(bx[1][i] - 0.01);
            if (hi[i] <= lo[i]) hi[i] = lo[i] + 1;
        }
        return !space.blocked(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]);
    }

    static double[][] union(double[][] a, double[][] b) {
        return new double[][]{{Math.min(a[0][0], b[0][0]), Math.min(a[0][1], b[0][1]), Math.min(a[0][2], b[0][2])},
            {Math.max(a[1][0], b[1][0]), Math.max(a[1][1], b[1][1]), Math.max(a[1][2], b[1][2])}};
    }

    /** How far a mitre ring's corners reach along direction t from its centre. */
    static double reach(Ring r, double[] t, double width, double height) {
        double best = 0;
        for (int sx = -1; sx <= 1; sx += 2)
            for (int sy = -1; sy <= 1; sy += 2)
                best = Math.max(best, Math.abs(VoxelGeometry.dot(sub(r.at(sx * width / 2, sy * height / 2), r.c()), t)));
        return best;
    }

    /** Is the turn from run a to run b more than a bend: does b's frame differ from a's turned onto b's direction? */
    static boolean twisted(Seg a, Seg b) {
        double[][] rn = turned(a.t(), b.t(), a.n());
        if (rn == null) return true;   // (a hairpin)
        return VoxelGeometry.dist(rn[0], b.n()) > 1e-6;
    }

    /** vs turned by the least rotation taking direction t1 to t2: vs themselves on a straight run, null on a hairpin. */
    static double[][] turned(double[] t1, double[] t2, double[]... vs) {
        double[] axis = VoxelGeometry.cross(t1, t2);
        double sin = Math.sqrt(VoxelGeometry.dot(axis, axis)), cos = VoxelGeometry.dot(t1, t2);
        if (sin > 1e-9) {
            double ang = Math.atan2(sin, cos);
            double[] k = scale(axis, 1 / sin);
            double[][] out = new double[vs.length][];
            for (int i = 0; i < vs.length; i++) out[i] = CableHang.rotate(vs[i], k, ang);
            return out;
        }
        return cos < 0 ? null : vs;
    }

    /** Where the centre lines of runs a and b (meeting at a's end) cross; null where they pass each other. */
    static double[] meet(Seg a, Seg b) {
        double[] p = a.p1();
        double[] ca = add(p, a.o()), cb = add(p, b.o());
        double tt = VoxelGeometry.dot(a.t(), b.t());
        if (Math.abs(tt) > 1 - 1e-9) return VoxelGeometry.dist(ca, cb) < 1e-6 ? ca : null;   // (straight on)
        // ca + a.t u = cb + b.t v
        double[] d = sub(cb, ca);
        double da = VoxelGeometry.dot(d, a.t()), db = VoxelGeometry.dot(d, b.t());
        double u = (da - tt * db) / (1 - tt * tt), v = (tt * da - db) / (1 - tt * tt);
        double[] pa = add(ca, scale(a.t(), u)), pb = add(cb, scale(b.t(), v));
        return VoxelGeometry.dist(pa, pb) < 1e-6 ? pa : null;
    }

    /** The quarter turn round an edge: rings from run g's direction to run h's, about the edge, centre-line radius r. */
    static void arc(Builder out, Seg g, Seg h, double[] v, double r, double s) {
        double[] axis = VoxelGeometry.unit(VoxelGeometry.cross(g.t(), h.t()));
        double[] t1 = sub(v, scale(g.t(), r));
        double[] centre = sub(t1, scale(g.n(), r));
        double ang = Math.acos(Utils.limit(VoxelGeometry.dot(g.t(), h.t()), -1, 1));
        for (int j = 0; j <= LINKS; j++) {
            double a = ang * j / LINKS;
            double[] n = CableHang.rotate(g.n(), axis, a), t = CableHang.rotate(g.t(), axis, a);
            out.ring(new Ring(s, add(centre, scale(n, r)), n, VoxelGeometry.cross(t, n), SMOOTH));
        }
    }

    /** A mitre ring at centre c between frames (t1, n1, b1) and (t2, n2, b2): each frame vector on the bisector plane,
     *  stretched so the ring meets both runs. Only the bend counts: the in-frame turned by the least rotation taking t1
     *  to t2 stands in for the out-frame (any twist between them is the next stretch's). */
    static Ring mitre(double s, double[] c, double[] t1, double[] n1, double[] b1, double[] t2, double[] n2, double[] b2) {
        double[][] r = turned(t1, t2, n1, b1);
        if (r == null) r = new double[][]{n2, b2};   // (a hairpin: the out-frame)
        return new Ring(s, c.clone(), stretch(n1, r[0]), stretch(b1, r[1]), MITRE);
    }

    /** (v1 + v2) / (1 + v1.v2), capped at MAX_STRETCH long. */
    static double[] stretch(double[] v1, double[] v2) {
        double den = 1 + VoxelGeometry.dot(v1, v2);
        double[] sum = add(v1, v2);
        double len = Math.sqrt(VoxelGeometry.dot(sum, sum));
        if (len < 1e-9) return v1.clone();
        double k = Math.min(1 / Math.max(den, 1e-9), MAX_STRETCH / len);
        return scale(sum, k);
    }

    /** The rings of a hung span: its chain's line raised to the section's middle, the odd width's shift carried
     *  smoothly from the run before to the run after (endShift at the route's own ends); mitred onto the run it leaves, or (onHang) onto the span that
     *  lands where it leaves. */
    static void hang(Builder out, List<Seg> segs, CableHang.Hang h, double height, boolean onHang) {
        List<double[]> pts = h.pts(), nrm = h.nrm(), tan = h.tan();
        int n = pts.size() - 1;
        if (n < 1) return;
        Seg before = segAt(segs, h.from(), true), after = segAt(segs, h.to(), false);
        double[] sh0 = shift(before, height), sh1 = shift(after, height);
        if (before == null) sh0 = endShift(segAt(segs, h.from(), false), nrm.get(0), tan.get(0), sh1, nrm.get(n), tan.get(n), height);
        if (after == null) sh1 = endShift(segAt(segs, h.to(), true), nrm.get(n), tan.get(n), sh0, nrm.get(0), tan.get(0), height);
        List<Ring> rings = new ArrayList<>();
        double[] arcs = h.arcs();
        for (int i = 0; i <= n; i++) {
            double u = h.to() - h.from() > 1e-12 ? (arcs[i] - h.from()) / (h.to() - h.from()) : (double) i / n;
            double[] t = VoxelGeometry.unit(tan.get(i));
            double[] nr = CableHang.perp(nrm.get(i), t);
            double[] sh = add(scale(sh0, 1 - u), scale(sh1, u));
            sh = sub(sh, scale(t, VoxelGeometry.dot(sh, t)));
            double[] c = add(add(pts.get(i), scale(nr, height / 2)), sh);
            rings.add(new Ring(arcs[i], c, nr, VoxelGeometry.cross(t, nr), SMOOTH));
        }
        // (onto the run it leaves: the run's last ring becomes the joint, mitred between the run and the span)
        Ring last = out.last();
        if (last != null && before != null) {
            Ring first = rings.get(0);
            if (VoxelGeometry.dist(last.c(), first.c()) < 1e-6) {
                double[] t2 = VoxelGeometry.unit(tan.get(0));
                // (the other span's own direction and frame at its end: at a corner the run before runs another way. Only
                // where both centres lie at one point, as checked above: on one face, an even width; else the two spans'
                // ends, each raised off its own face or shifted its own way, are joined as they are)
                double[] t1 = onHang ? ringDir(last) : before.t(), n1 = onHang ? last.n() : before.n(), b1 = onHang ? last.b() : before.b();
                out.cur.set(out.cur.size() - 1, mitre(last.s(), last.c(), t1, n1, b1, t2, first.n(), first.b()));
                rings.remove(0);
            }
        }
        for (Ring r : rings) out.ring(r);
    }

    /**
     * The odd-width shift at a hung span's end that is the route's own (no run there; own: the route's segment at it,
     * nr and t: the span's normal and direction there): that segment's, as its boxes lie, where the span keeps its
     * frame; else (an end in mid-air, its frame carried from the far end) the far end's shift, carried across the cable.
     * The far run's as it was, on another face, put the end half a voxel into the wall it lay on.
     */
    private static double[] endShift(Seg own, double[] nr, double[] t, double[] far, double[] farN, double[] farT, double height) {
        if (own != null && VoxelGeometry.dot(own.n(), nr) > 0.99 && Math.abs(VoxelGeometry.dot(own.t(), t)) > 0.99) return shift(own, height);
        return scale(VoxelGeometry.unit(VoxelGeometry.cross(t, nr)), VoxelGeometry.dot(far, VoxelGeometry.unit(VoxelGeometry.cross(farT, farN))));
    }

    /** After a hung span, the run's first ring: mitred between the span's last direction and the run's, when they meet
     *  at one point. */
    static void joinHangToRun(Builder out, Seg g) {
        List<Ring> c = out.cur;
        if (c == null || c.size() < 2) return;
        Ring run = c.get(c.size() - 1), prev = c.get(c.size() - 2);
        if (VoxelGeometry.dist(run.c(), prev.c()) > 1e-6) {
            c.set(c.size() - 1, kindOf(run, SMOOTH));
            return;
        }
        // (the span's own direction at its end, from its ring's frame: the chord from the ring before tilts where the
        // curve bends hard just before landing, and the mitre built on it folded the cable's inner side back)
        double[] nIn = VoxelGeometry.unit(prev.n()), bIn = VoxelGeometry.unit(prev.b());
        double[] tIn = ringDir(prev);
        c.remove(c.size() - 1);
        c.set(c.size() - 1, mitre(prev.s(), prev.c(), tIn, nIn, bIn, g.t(), g.n(), g.b()));
    }

    /** The way the cable runs at a ring that isn't a mitre: square to its frame (b = t x n). */
    static double[] ringDir(Ring r) {
        return VoxelGeometry.unit(VoxelGeometry.cross(r.n(), r.b()));
    }

    /** The segment holding surface arc s: the one ending there (before) or starting there (after), else containing it. */
    static Seg segAt(List<Seg> segs, double s, boolean before) {
        Seg best = null;
        for (Seg g : segs) {
            if (s > g.s0() + 1e-9 && s < g.s1() - 1e-9) return g;
            if (before && Math.abs(g.s1() - s) < 1e-9) best = g;
            if (!before && Math.abs(g.s0() - s) < 1e-9 && best == null) best = g;
        }
        return best;
    }

    /** A segment's odd-width shift: its centre-line offset without the lift off the support. */
    static double[] shift(Seg g, double height) {
        if (g == null) return new double[3];
        return sub(g.o(), scale(g.n(), height / 2));
    }

}
