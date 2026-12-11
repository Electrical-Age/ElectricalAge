package mods.eln.node.voxel;

import java.util.ArrayList;
import java.util.List;

/**
 * Where a laid cable lies, as one shape for the whole route (Baughn 1580733081307062342: cable locations from common
 * code, verified in tests; the renderer too simple to have continuity errors). A list of rings, each the cable's
 * cross-section at one sample: its centre and two half-extent directions, n (the body's normal, away from the
 * support) and b (across). A ring's corners are {@code c + b x + n y}, x in [-width/2, width/2], y in [-height/2,
 * height/2]. Consecutive rings are joined by flat quads, so whatever the rings are the drawn cable is watertight; the
 * rings only decide where it lies and how thick it looks.
 *
 * <ul>
 * <li>Straight runs lie as their boxes do (CablePart.boxes): on the support, an odd width half a voxel to the high
 * side of its across axis.</li>
 * <li>Corners that bend toward the cable's back (the foot of a climb) or within its face (a turn on the floor) are
 * mitred: the ring lies on the bisector plane, stretched to meet both runs (the foot hugs what it climbs; a turn
 * keeps its square outer corner). A corner over an edge is a quarter turn of radius height/2 about the edge, its inner
 * side sharp, where both runs have room for it; else mitred too (Baughn 2026-12-03: the stripes curve round the
 * knee).</li>
 * <li>Free spans hang as CableHang finds them; where a span meets a run, the joint is a mitre from the same rule.</li>
 * </ul>
 * Pure Java: the world is behind CableRouter.Space. Positions in world voxels.
 */
public final class CableShape {
    private CableShape() {
    }

    /** A ring's kind: a route end, a sample along a smooth stretch (n and b unit), or a mitre (n, b stretched). */
    public static final int END = 0, SMOOTH = 1, MITRE = 2;
    /** Rings round an edge's quarter turn (as CableKnees). */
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

    /** A route's shape: its rings in route order, and the cross-section's size. */
    public record Shape(List<Ring> rings, double width, double height) {
        /** The four corners of ring i, in order round the section. */
        public double[][] corners(int i) {
            Ring r = rings.get(i);
            double w = width / 2, h = height / 2;
            return new double[][]{r.at(-w, -h), r.at(w, -h), r.at(w, h), r.at(-w, h)};
        }
    }

    /** A straight segment of the surface line: from p0 to p1 on face attach, its arc range, and its frame. */
    record Seg(double[] p0, double[] p1, double s0, double s1, double[] t, double[] n, double[] b, double[] o, boolean convexBefore) {
        /** The centre line's point over surface arc s. */
        double[] centre(double s) {
            double u = s - s0;
            return new double[]{p0[0] + o[0] + t[0] * u, p0[1] + o[1] + t[1] * u, p0[2] + o[2] + t[2] * u};
        }
    }

    /** The shape of a route (steps as the router gives them) of kind in space, hung as CableHang hangs it. */
    public static Shape of(List<CableRouter.Step> steps, RouteKind kind, CableRouter.Space space) {
        return of(steps, kind.width(), kind.height(), CableHang.hangs(space, kind, steps));
    }

    /** ... with its hung spans given. */
    static Shape of(List<CableRouter.Step> steps, double width, double height, List<CableHang.Hang> hangs) {
        List<Seg> segs = segments(steps, width, height);
        List<Ring> out = new ArrayList<>();
        if (segs.isEmpty()) return new Shape(out, width, height);
        double total = segs.get(segs.size() - 1).s1();
        // the supported stretches between hung spans, each drawn straight; the spans hung between them
        double at = 0;
        for (CableHang.Hang h : hangs) {
            if (h.from() > at + 1e-9) stretch(out, segs, at, h.from(), width, height);
            hang(out, segs, h, height);
            at = h.to();
        }
        if (total > at + 1e-9 || out.isEmpty()) stretch(out, segs, at, total, width, height);
        // (the route's own ends)
        if (!out.isEmpty()) {
            out.set(0, kindOf(out.get(0), END));
            out.set(out.size() - 1, kindOf(out.get(out.size() - 1), END));
        }
        return new Shape(out, width, height);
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
            double len = CableHang.dist(p0, p1);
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
     * The rings of the supported stretch over surface arc [from, to]: the segments in it (cut at from and to), their
     * corners mitred or turned round the edge, a ring at each end.
     */
    static void stretch(List<Ring> out, List<Seg> segs, double from, double to, double width, double height) {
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
        // corner k joins in[k-1] and in[k]: the centre lines' meeting point, and how far each run gives up to its turn
        double[][] vtx = new double[m][];
        double[] radius = new double[m];
        for (int k = 1; k < m; k++) {
            Seg a = in.get(k - 1), b = in.get(k);
            vtx[k] = meet(a, b);
            radius[k] = b.convexBefore() && VoxelGeometry.dot(a.t(), b.t()) < 0.5 ? height / 2 : 0;
        }
        // the centre line's ends on each segment: from the stretch's ends and the corners' meeting points
        double[] lo = new double[m], hi = new double[m];
        for (int k = 0; k < m; k++) {
            Seg g = in.get(k);
            lo[k] = k == 0 ? Math.max(g.s0(), from) - g.s0() : VoxelGeometry.dot(sub(vtx[k], g.centre(g.s0())), g.t());
            hi[k] = k == m - 1 ? Math.min(g.s1(), to) - g.s0() : VoxelGeometry.dot(sub(vtx[k + 1], g.centre(g.s0())), g.t());
        }
        // (a turn round an edge needs room on both runs: else mitred)
        boolean changed = true;
        while (changed) {
            changed = false;
            for (int k = 0; k < m; k++) {
                double need = (k > 0 ? radius[k] : 0) + (k + 1 < m ? radius[k + 1] : 0);
                if (need > 0 && hi[k] - lo[k] < need - 1e-9) {
                    if (k > 0 && radius[k] > 0) radius[k] = 0;
                    else radius[k + 1] = 0;
                    changed = true;
                }
            }
        }
        for (int k = 0; k < m; k++) {
            Seg g = in.get(k);
            if (k == 0) {
                double s = Math.max(g.s0(), from);
                out.add(new Ring(s, g.centre(s), g.n().clone(), g.b().clone(), out.isEmpty() ? END : MITRE));
                if (out.size() > 1) joinHangToRun(out, g);
            }
            if (k + 1 < m) {
                Seg h = in.get(k + 1);
                double sc = h.s0();   // (the corner's surface arc)
                if (radius[k + 1] > 0) arc(out, g, h, vtx[k + 1], radius[k + 1], sc);
                else out.add(mitre(sc, vtx[k + 1], g.t(), g.n(), g.b(), h.t(), h.n(), h.b()));
            } else {
                double s = Math.min(g.s1(), to);
                out.add(new Ring(s, g.centre(s), g.n().clone(), g.b().clone(), SMOOTH));
            }
        }
    }

    /** Where the centre lines of runs a and b (meeting at a's end) cross: a's end point moved along a to meet b's line. */
    static double[] meet(Seg a, Seg b) {
        double[] p = a.p1();
        double[] ca = add(p, a.o()), cb = add(p, b.o());
        double tt = VoxelGeometry.dot(a.t(), b.t());
        if (Math.abs(tt) > 1 - 1e-9) return ca;   // (straight on: no corner)
        // ca + a.t u = cb + b.t v, the two directions square (axis-aligned runs)
        double[] d = sub(cb, ca);
        double u = (VoxelGeometry.dot(d, a.t()) - tt * VoxelGeometry.dot(d, b.t())) / (1 - tt * tt);
        return add(ca, scale(a.t(), u));
    }

    /** The quarter turn round an edge: rings from run g's direction to run h's, about the edge, centre-line radius r. */
    static void arc(List<Ring> out, Seg g, Seg h, double[] v, double r, double s) {
        double[] axis = VoxelGeometry.unit(VoxelGeometry.cross(g.t(), h.t()));
        double[] t1 = sub(v, scale(g.t(), r));
        double[] centre = sub(t1, scale(g.n(), r));
        double ang = Math.acos(Math.max(-1, Math.min(1, VoxelGeometry.dot(g.t(), h.t()))));
        for (int j = 0; j <= LINKS; j++) {
            double a = ang * j / LINKS;
            double[] n = CableHang.rotate(g.n(), axis, a), t = CableHang.rotate(g.t(), axis, a);
            out.add(new Ring(s, add(centre, scale(n, r)), n, VoxelGeometry.cross(t, n), SMOOTH));
        }
    }

    /** A mitre ring at centre c between frames (t1, n1, b1) and (t2, n2, b2): each frame vector on the bisector plane,
     *  stretched so the ring meets both runs. Only the bend counts: the in-frame turned by the least rotation taking t1
     *  to t2 stands in for the out-frame (any twist between them is the next stretch's). */
    static Ring mitre(double s, double[] c, double[] t1, double[] n1, double[] b1, double[] t2, double[] n2, double[] b2) {
        double[] axis = VoxelGeometry.cross(t1, t2);
        double sin = Math.sqrt(VoxelGeometry.dot(axis, axis)), cos = VoxelGeometry.dot(t1, t2);
        double[] rn = n1, rb = b1;
        if (sin > 1e-9) {
            double ang = Math.atan2(sin, cos);
            double[] k = scale(axis, 1 / sin);
            rn = CableHang.rotate(n1, k, ang);
            rb = CableHang.rotate(b1, k, ang);
        } else if (cos < 0) {
            rn = n2;
            rb = b2;
        }
        return new Ring(s, c.clone(), stretch(n1, rn), stretch(b1, rb), MITRE);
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
     *  smoothly from the run before to the run after; mitred onto the run it leaves. */
    static void hang(List<Ring> out, List<Seg> segs, CableHang.Hang h, double height) {
        List<double[]> pts = h.pts(), nrm = h.nrm(), tan = h.tan();
        int n = pts.size() - 1;
        if (n < 1) return;
        Seg before = segAt(segs, h.from(), true), after = segAt(segs, h.to(), false);
        double[] sh0 = shift(before != null ? before : after, height), sh1 = shift(after != null ? after : before, height);
        List<Ring> rings = new ArrayList<>();
        for (int i = 0; i <= n; i++) {
            double u = (double) i / n;
            double[] t = VoxelGeometry.unit(tan.get(i));
            double[] nr = CableHang.perp(nrm.get(i), t);
            double[] sh = add(scale(sh0, 1 - u), scale(sh1, u));
            sh = sub(sh, scale(t, VoxelGeometry.dot(sh, t)));
            double[] c = add(add(pts.get(i), scale(nr, height / 2)), sh);
            rings.add(new Ring(h.from() + (h.to() - h.from()) * u, c, nr, VoxelGeometry.cross(t, nr), SMOOTH));
        }
        // (onto the run it leaves: the run's last ring becomes the joint, mitred between the run and the span)
        if (!out.isEmpty() && before != null) {
            Ring last = out.get(out.size() - 1), first = rings.get(0);
            if (CableHang.dist(last.c(), first.c()) < 1e-6) {
                double[] t2 = VoxelGeometry.unit(tan.get(0));
                out.set(out.size() - 1, mitre(last.s(), last.c(), before.t(), before.n(), before.b(), t2, first.n(), first.b()));
                rings.remove(0);
            }
        }
        out.addAll(rings);
    }

    /** After a hung span, the run's first ring: mitred between the span's last direction and the run's, when they meet
     *  at one point. */
    static void joinHangToRun(List<Ring> out, Seg g) {
        Ring run = out.get(out.size() - 1), prev = out.get(out.size() - 2);
        if (CableHang.dist(run.c(), prev.c()) > 1e-6) {
            out.set(out.size() - 1, kindOf(run, SMOOTH));
            return;
        }
        double[] tIn = out.size() >= 3 ? VoxelGeometry.unit(sub(prev.c(), out.get(out.size() - 3).c())) : g.t();
        double[] nIn = VoxelGeometry.unit(prev.n()), bIn = VoxelGeometry.unit(prev.b());
        out.remove(out.size() - 1);
        out.set(out.size() - 1, mitre(prev.s(), prev.c(), tIn, nIn, bIn, g.t(), g.n(), g.b()));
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

    static double[] add(double[] a, double[] b) {
        return new double[]{a[0] + b[0], a[1] + b[1], a[2] + b[2]};
    }

    static double[] sub(double[] a, double[] b) {
        return new double[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    static double[] scale(double[] a, double k) {
        return new double[]{a[0] * k, a[1] * k, a[2] * k};
    }
}
