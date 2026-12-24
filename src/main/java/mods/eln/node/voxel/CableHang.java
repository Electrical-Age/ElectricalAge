package mods.eln.node.voxel;

import mods.eln.misc.Utils;
import java.util.ArrayList;
import java.util.List;

import static mods.eln.node.voxel.VoxelGeometry.sub;

/**
 * How a cable crossing the air hangs (Baughn 2026-11-12: physics run once at placement; the route, its preview and its
 * hitbox stay as routed). A free span runs from where the cable leaves a support to where it lands on the next, round
 * any corner on the way (a drop down past an air block onto a floor is one span). The cable over it is a chain of
 * ~1-voxel links with bending stiffness, a little longer than the route, pulled down by gravity and kept out of blocked
 * voxels. Where it stays glued, the two nodes at each end of the span sit on the route, so it leaves a surface along it
 * (its tangent comes from the stiffness, not from a held link). It may peel a few voxels off each surface first if that
 * lowers its energy: gravity, bending and a cost per voxel peeled (Baughn: energy minimisation, with strain on the wall
 * attachment included). Deterministic. Pure Java: the world is behind CableRouter.Space. Positions in world voxels.
 */
public final class CableHang {
    private CableHang() {
    }

    /** Energy weights: per voxel of length per voxel of height, per turn squared per voxel, per voxel of length, per
     *  voxel peeled off a surface. */
    static double E_GRAVITY = 0.2, E_BEND = 3.0, E_TENSION = 1.0, E_PEEL = 0.3;
    /** How far it may peel off each surface (voxels, in steps of 2); the handle lengths (shares of the chord) and sags
     *  (voxels) of the coarse grid. */
    static double MAX_PEEL = 8;
    /** How much longer than the route it replaces a curve may be (the kit's give: a straight bridge can sag). */
    static final double SLACK = 0.05;
    static double[] HANDLES = {0.25, 0.5, 0.8, 1.2}, SAGS = {0, 1, 2, 3, 4};

    /** The route as a dense polyline: points on the lattice (corners repeated), the normal away from the support at
     *  each point, arc length, and per segment whether it lies on a support. */
    record Route(List<double[]> pts, List<double[]> nrm, double[] s, boolean[] supported, boolean[] rest) {
        int n() {
            return pts.size();
        }

        double length() {
            return s[s.length - 1];
        }

        /** The point at arc length t (clamped). */
        double[] at(double t) {
            return lerp(pts, t);
        }

        /** The normal at arc length t. */
        double[] normal(double t) {
            return lerp(nrm, t);
        }

        /** The normal at arc length t, after any corners there: the face the route goes on along (normal(t) gives
         *  the one it came on, at the first of a corner's repeated points). */
        double[] normalAfter(double t) {
            for (int i = s.length - 1; i >= 0; i--)
                if (Math.abs(s[i] - t) < 1e-9) return nrm.get(i).clone();
            return normal(t);
        }

        private double[] lerp(List<double[]> v, double t) {
            if (t <= 0) return v.get(0).clone();
            for (int i = 1; i < s.length; i++)
                if (t <= s[i]) {
                    double len = s[i] - s[i - 1];
                    double f = len < 1e-9 ? 1 : (t - s[i - 1]) / len;
                    double[] a = v.get(i - 1), b = v.get(i);
                    return new double[]{a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f, a[2] + (b[2] - a[2]) * f};
                }
            return v.get(v.size() - 1).clone();
        }
    }

    /** A hung span: the chain covering route arc [from, to], its points and the normals carried along. */
    public record Hang(double from, double to, List<double[]> pts, List<double[]> nrm, List<double[]> tan) {
        /** The route arc of each point: from at the first, to at the last, and between them in proportion to the
         *  distance along the chain (its points needn't be evenly spaced: the drawn curve is finer where it bends). */
        public double[] arcs() {
            int n = pts.size() - 1;
            double[] a = new double[n + 1];
            for (int i = 1; i <= n; i++) a[i] = a[i - 1] + VoxelGeometry.dist(pts.get(i - 1), pts.get(i));
            double len = n > 0 ? a[n] : 0;
            for (int i = 0; i <= n; i++) a[i] = len > 1e-12 ? from + (to - from) * a[i] / len : from + (n > 0 ? (to - from) * i / n : 0);
            return a;
        }

        /** The fractional point index at route arc s (for chainAt), clamped to the chain. */
        public double indexAt(double s) {
            double[] a = arcs();
            int n = a.length - 1;
            if (n < 1 || s <= a[0]) return 0;
            for (int i = 0; i < n; i++)
                if (s <= a[i + 1]) return a[i + 1] - a[i] < 1e-12 ? i : i + (s - a[i]) / (a[i + 1] - a[i]);
            return n;
        }
    }

    /** The route of steps as a dense polyline (CableRouter.Step points, attach faces). */
    static Route route(CableRouter.Space space, RouteKind kind, List<CableRouter.Step> steps) {
        List<double[]> pts = new ArrayList<>(), nrm = new ArrayList<>();
        List<Boolean> sup = new ArrayList<>(), rest = new ArrayList<>();
        int lattice = kind.lattice();
        for (int i = 0; i < steps.size(); i++) {
            CableRouter.Step b = steps.get(i);
            if (i == 0) {
                pts.add(new double[]{b.x(), b.y(), b.z()});
                nrm.add(away(b.attach()));
                continue;
            }
            CableRouter.Step a = steps.get(i - 1);
            int d = CableRouter.dirOf(a, b);
            if (d < 0) {   // (a corner: the same point, a new face)
                pts.add(new double[]{b.x(), b.y(), b.z()});
                nrm.add(away(b.attach()));
                sup.add(true);
                rest.add(false);
                continue;
            }
            long[] p = {a.x(), a.y(), a.z()};
            long len = Math.abs(b.x() - a.x()) + Math.abs(b.y() - a.y()) + Math.abs(b.z() - a.z());
            for (long t = 0; t < len; t += lattice) {
                boolean on = Router.surfaceSupported(space, kind, p, b.attach(), d);
                sup.add(on);
                rest.add(on && !Router.surfaceOnSolid(space, kind, p, b.attach(), d));
                for (int j = 0; j < 3; j++) p[j] += CableRouter.DV[d][j] * lattice;
                pts.add(new double[]{p[0], p[1], p[2]});
                nrm.add(away(b.attach()));
            }
        }
        double[] s = new double[pts.size()];
        for (int i = 1; i < s.length; i++) s[i] = s[i - 1] + VoxelGeometry.dist(pts.get(i - 1), pts.get(i));
        boolean[] sp = new boolean[sup.size()];
        boolean[] rs = new boolean[rest.size()];
        for (int i = 0; i < sp.length; i++) sp[i] = sup.get(i);
        for (int i = 0; i < rs.length; i++) rs[i] = rest.get(i);
        return new Route(pts, nrm, s, sp, rs);
    }

    /** The unit vector from a cable on face attach toward its body (away from its support). */
    static double[] away(int attach) {
        int[] v = CableRouter.DV[CableRouter.reverse(attach)];
        return new double[]{v[0], v[1], v[2]};
    }

    /** The free spans of a route: arc ranges [from, to] from the last supported point before a stretch of unsupported
     *  segments to the first supported point after it (corners on the way included). */
    static List<double[]> spans(Route r) {
        List<double[]> out = new ArrayList<>();
        int i = 0;
        while (i < r.supported().length) {
            if (r.supported()[i]) {
                i++;
                continue;
            }
            int j = i;
            // (through corners, which have no length: a drop then a turn onto the floor is one span until it lands)
            while (j < r.supported().length && (!r.supported()[j] || r.s()[j + 1] - r.s()[j] < 1e-9)) j++;
            out.add(new double[]{r.s()[i], r.s()[j]});
            i = j;
        }
        return out;
    }

    /** The longest drop drawn as routed, not hung (voxels). */
    static final double SHORT_DROP = 4;

    /**
     * Is span sp a short vertical drop or rise (every segment in it straight up or down, SHORT_DROP or less in all)? Drawn as
     * routed: hung, its lowest-energy curve is a slant from the top to the floor beyond, where a cable stepping off what
     * it crossed hangs straight down (AdventurAgent 2026-12-03: an LV climb's descent beside the run, at a block face).
     */
    static boolean shortDrop(Route r, double[] sp) {
        if (sp[1] - sp[0] > SHORT_DROP + 1e-9) return false;
        for (int i = 0; i + 1 < r.pts().size(); i++) {
            if (r.s()[i] < sp[0] - 1e-9 || r.s()[i + 1] > sp[1] + 1e-9 || r.s()[i + 1] - r.s()[i] < 1e-9) continue;
            double[] a = r.pts().get(i), b = r.pts().get(i + 1);
            if (a[0] != b[0] || a[2] != b[2]) return false;
        }
        return true;
    }

    /** Every span of the route, hung: the lowest-energy curve found for it (none where nothing fits: drawn as routed). */
    public static List<Hang> hangs(CableRouter.Space space, RouteKind kind, List<CableRouter.Step> steps) {
        Route r = route(space, kind, steps);
        List<double[]> sp = spans(r);
        List<Hang> out = new ArrayList<>();
        java.util.Map<Long, Boolean> seen = new java.util.HashMap<>();
        for (int k = 0; k < sp.size(); k++) {
            if (shortDrop(r, sp.get(k))) continue;
            double lo = k == 0 ? 0 : sp.get(k - 1)[1], hi = k + 1 < sp.size() ? sp.get(k + 1)[0] : r.length();
            // (it never peels off a rest: a stretch on a support part keeps its pads under it)
            for (int i = 0; i < r.rest().length; i++)
                if (r.rest()[i]) {
                    if (r.s()[i + 1] <= sp.get(k)[0]) lo = Math.max(lo, r.s()[i + 1]);
                    if (r.s()[i] >= sp.get(k)[1]) hi = Math.min(hi, r.s()[i]);
                }
            // (nor back past where the span before it landed: two hangs over one stretch would run backwards)
            if (!out.isEmpty()) lo = Math.max(lo, out.get(out.size() - 1).to());
            Hang h = solve(space, seen, r, sp.get(k)[0], sp.get(k)[1], lo, hi, kind.height(), kind.width());
            if (h == null) {
                // (a corner of the route at an end of the span may leave no curve: the corner drawn as routed, from past it)
                double[] q = pastCorners(r, sp.get(k), kind.height(), kind.width());
                if (q[1] - q[0] > 1 && (q[0] > sp.get(k)[0] || q[1] < sp.get(k)[1]))
                    h = solve(space, seen, r, q[0], q[1], q[0] > sp.get(k)[0] ? q[0] : lo, q[1] < sp.get(k)[1] ? q[1] : hi, kind.height(), kind.width());
            }
            if (h != null) out.add(h);
        }
        return out;
    }

    /** Span sp with each end that lies at a corner of the route moved into it, past what the corner is drawn over (its
     *  turn, mitre or box, and half as much again). */
    static double[] pastCorners(Route r, double[] sp, double height, double width) {
        double by = 1.5 * Math.max(height, width / 2 + 0.5);
        return new double[]{cornerAt(r, sp[0]) ? sp[0] + by : sp[0], cornerAt(r, sp[1]) ? sp[1] - by : sp[1]};
    }

    /** Does the route turn, or change faces, at arc s? */
    private static boolean cornerAt(Route r, double s) {
        if (s < 1e-9 || s > r.length() - 1e-9) return false;
        double[] in = sub(r.at(s), r.at(s - 0.5)), on = sub(r.at(s + 0.5), r.at(s));
        return VoxelGeometry.dist(in, on) > 1e-6 || VoxelGeometry.dist(r.normal(s), r.normalAfter(s)) > 1e-6;
    }

    /**
     * The span [a, b] of the route hung (lo, hi: how far it may peel back). The unknowns are where it leaves the surface
     * before it (a - pa), where it lands after (b + pb), and the curve between: a Hermite curve along the surfaces'
     * directions there (handle lengths ha, hb) lowered by a smooth bump (depth sag) that keeps the ends and their
     * directions. Every candidate is scored over the same stretch of route, [a - maxPeel, b + maxPeel], the peeled part
     * by the curve and the rest as routed: gravity (height per voxel of length), bending (turn squared per voxel),
     * tension (per voxel of length: so a shorter slant can win; the routed length plus SLACK is only an upper limit) and a cost
     * per voxel peeled (Baughn: strain on the attachment). A candidate whose cable would touch a blocked voxel is out.
     * A coarse grid, then a local search round the best. Null when nothing fits.
     */
    static Hang solve(CableRouter.Space space, java.util.Map<Long, Boolean> seen, Route r, double a, double b, double lo, double hi, double height, double width) {
        double maxA = Math.min(MAX_PEEL, a - lo), maxB = Math.min(MAX_PEEL, hi - b);
        double from0 = a - Math.max(0, maxA), to0 = b + Math.max(0, maxB);
        // (heights from the stretch's lowest end: in absolute world height every extra voxel of length cost y times the
        // gravity weight, and a bridge at y 150 would never sag: AdventurAgent)
        double y0 = Math.min(r.at(from0)[1], r.at(to0)[1]);
        double best = Double.MAX_VALUE;
        double[] bestP = null;
        for (double pa = 0; pa <= maxA + 1e-9; pa += 2)
            for (double pb = 0; pb <= maxB + 1e-9; pb += 2) {
                double chord = VoxelGeometry.dist(r.at(a - pa), r.at(b + pb)), peel = E_PEEL * (pa + pb);
                // (the rest of the stretch as routed: on its surfaces, at their height)
                double rest = routed(r, from0, a - pa, y0) + routed(r, b + pb, to0, y0);
                for (double ha : HANDLES)
                    for (double hb : HANDLES)
                        for (double sag : SAGS) {
                            double e = score(space, seen, r, a - pa, b + pb, ha * chord, hb * chord, sag, height, width, y0, rest, best - peel);
                            if (e + peel < best && clear(space, seen, r, a - pa, b + pb, ha * chord, hb * chord, sag, height, width)) {
                                best = e + peel;
                                bestP = new double[]{pa, pb, ha * chord, hb * chord, sag};
                            }
                        }
            }
        if (bestP == null) return null;
        // refine the curve's three shape numbers round the best (the peels stay)
        double peel = E_PEEL * (bestP[0] + bestP[1]), rest = routed(r, from0, a - bestP[0], y0) + routed(r, b + bestP[1], to0, y0);
        double[] step = {0, 0, Math.max(0.5, bestP[2] / 4), Math.max(0.5, bestP[3] / 4), 0.5};
        for (int round = 0; round < 24; round++) {
            boolean better = false;
            for (int q = 2; q < 5; q++)
                for (int sign = -1; sign <= 1; sign += 2) {
                    double[] t = bestP.clone();
                    t[q] = Math.max(q == 4 ? 0 : 0.1, t[q] + sign * step[q]);
                    double e = score(space, seen, r, a - t[0], b + t[1], t[2], t[3], t[4], height, width, y0, rest, best - 1e-9 - peel) + peel;
                    if (e < best - 1e-9 && clear(space, seen, r, a - t[0], b + t[1], t[2], t[3], t[4], height, width)) {
                        best = e;
                        bestP = t;
                        better = true;
                    }
                }
            if (!better) for (int q = 2; q < 5; q++) step[q] /= 2;
        }
        double from = a - bestP[0], to = b + bestP[1];
        List<double[]> tan = new ArrayList<>();
        List<double[]> pts = fine(r, from, to, bestP[2], bestP[3], bestP[4], tan);
        return new Hang(from, to, pts, frames(r, from, to, pts, tan), tan);
    }

    /** frames() of a curve over route arc [from, to]: from the surface it leaves there to the one it lands on. */
    static List<double[]> frames(Route r, double from, double to, List<double[]> pts, List<double[]> tan) {
        // (an end in the air: the route's own end, on an unsupported segment; a pin's)
        boolean freeStart = from < 1e-9 && !r.supported()[0], freeEnd = to > r.length() - 1e-9 && !r.supported()[r.supported().length - 1];
        return frames(pts, tan, r.normal(from), r.normalAfter(to), freeStart, freeEnd);
    }

    /**
     * The cross-section's normal along a hung curve (points pts, unit tangents tan): carried along it without turning
     * about the curve (a rotation-minimising frame, by double reflection), from the surface it leaves (normal n0) and
     * meeting the one it lands on (n1), the turn about the curve the two need spread evenly over it. An end in the air
     * (freeStart, freeEnd: a pin's lead, a route's end in mid-air) has no surface of its own: the frame comes from the
     * other end alone; with both ends in the air (pin to pin, or to an end in mid-air) it is carried from n0, the face
     * the route's first step took, untwisted but at whatever roll that face gives. Before, the route's normals along the arc, which change at each face the route turned onto in
     * mid-air: a pin's lead off its tip onto a pipe's top (#754) and a short stub after a corner (#709) drew twisted.
     */
    static List<double[]> frames(List<double[]> pts, List<double[]> tan, double[] n0, double[] n1, boolean freeStart, boolean freeEnd) {
        int n = pts.size() - 1;
        boolean back = freeStart && !freeEnd;   // (carried from the end it lands on)
        List<double[]> p = pts, t = tan;
        if (back) {
            p = new ArrayList<>(pts);
            java.util.Collections.reverse(p);
            t = new ArrayList<>();
            for (int i = n; i >= 0; i--) t.add(new double[]{-tan.get(i)[0], -tan.get(i)[1], -tan.get(i)[2]});
        }
        double[] a = back ? n1 : n0, b = back ? n0 : n1;
        List<double[]> out = new ArrayList<>();
        out.add(perp(a, t.get(0)));
        for (int i = 0; i < n; i++) {
            double[] r = out.get(i), ti = t.get(i), tj = t.get(i + 1);
            double[] v1 = sub(p.get(i + 1), p.get(i));
            double c1 = VoxelGeometry.dot(v1, v1);
            double[] rl = c1 < 1e-12 ? r : VoxelGeometry.axpy(r, v1, -2 / c1 * VoxelGeometry.dot(v1, r));
            double[] tl = c1 < 1e-12 ? ti : VoxelGeometry.axpy(ti, v1, -2 / c1 * VoxelGeometry.dot(v1, ti));
            double[] v2 = sub(tj, tl);
            double c2 = VoxelGeometry.dot(v2, v2);
            out.add(perp(c2 < 1e-12 ? rl : VoxelGeometry.axpy(rl, v2, -2 / c2 * VoxelGeometry.dot(v2, rl)), tj));
        }
        if (!(freeStart || freeEnd)) {
            // (the turn about the curve from the carried normal to the landing surface's, spread evenly along its length:
            // the points bunch where it bends, and spread per point the roll bunched there too)
            double[] tn = t.get(n), want = perp(b, tn), got = out.get(n);
            double ang = Math.atan2(VoxelGeometry.dot(tn, VoxelGeometry.cross(got, want)), VoxelGeometry.dot(got, want));
            double[] at = new double[n + 1];
            for (int i = 1; i <= n; i++) at[i] = at[i - 1] + VoxelGeometry.dist(p.get(i - 1), p.get(i));
            for (int i = 1; i <= n; i++) out.set(i, rotate(out.get(i), t.get(i), ang * (at[n] > 1e-12 ? at[i] / at[n] : (double) i / n)));
        }
        if (back) java.util.Collections.reverse(out);
        return out;
    }

    /** v made perpendicular to unit t and unit length (fallback: any perpendicular). */
    static double[] perp(double[] v, double[] t) {
        double[] q = VoxelGeometry.axpy(v, t, -VoxelGeometry.dot(v, t));
        if (VoxelGeometry.dot(q, q) < 1e-12) q = VoxelGeometry.cross(t, Math.abs(t[0]) < 0.9 ? new double[]{1, 0, 0} : new double[]{0, 0, 1});
        return VoxelGeometry.unit(q);
    }

    /** v rotated by ang about unit axis k (Rodrigues). */
    static double[] rotate(double[] v, double[] k, double ang) {
        double c = Math.cos(ang), sn = Math.sin(ang), kd = VoxelGeometry.dot(k, v);
        double[] kx = VoxelGeometry.cross(k, v);
        return new double[]{v[0] * c + kx[0] * sn + k[0] * kd * (1 - c), v[1] * c + kx[1] * sn + k[1] * kd * (1 - c), v[2] * c + kx[2] * sn + k[2] * kd * (1 - c)};
    }

    /** Points along the curve from route arc from to to (~1 voxel apart): Hermite along the route's directions there
     *  (handles ha, hb), lowered by sag at its middle (16 u^2 (1-u)^2: ends and their directions kept). */
    static List<double[]> curve(Route r, double from, double to, double ha, double hb, double sag) {
        return curve(r, from, to, ha, hb, sag, null);
    }

    /** ... and, into tan if given, the curve's exact direction at each point (level where it leaves a floor: the drawn
     *  cross-section there meets the flat cable's square end; a direction from the chord to the next point tilted it,
     *  and a wedge showed: Baughn, AdventurAgent). */
    static List<double[]> curve(Route r, double from, double to, double ha, double hb, double sag, List<double[]> tan) {
        double[] p0 = r.at(from), p1 = r.at(to);
        return curve(r, from, to, ha, hb, sag, tan, (int) Math.max(4, Math.ceil(VoxelGeometry.dist(p0, p1) + (ha + hb) / 3)));
    }

    /** ... with n links. */
    static List<double[]> curve(Route r, double from, double to, double ha, double hb, double sag, List<double[]> tan, int n) {
        double[][] ends = ends(r, from, to);
        double[] p0 = ends[0], p1 = ends[1], t0 = ends[2], t1 = ends[3];
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i <= n; i++) {
            double u = (double) i / n, u2 = u * u, u3 = u2 * u;
            double h00 = 2 * u3 - 3 * u2 + 1, h10 = u3 - 2 * u2 + u, h01 = -2 * u3 + 3 * u2, h11 = u3 - u2;
            double[] q = new double[3];
            for (int c = 0; c < 3; c++) q[c] = h00 * p0[c] + h10 * ha * t0[c] + h01 * p1[c] + h11 * hb * t1[c];
            q[1] -= sag * 16 * u2 * (1 - u) * (1 - u);
            out.add(q);
            if (tan != null) {
                double d00 = 6 * u2 - 6 * u, d10 = 3 * u2 - 4 * u + 1, d01 = -6 * u2 + 6 * u, d11 = 3 * u2 - 2 * u;
                double[] d = new double[3];
                for (int c = 0; c < 3; c++) d[c] = d00 * p0[c] + d10 * ha * t0[c] + d01 * p1[c] + d11 * hb * t1[c];
                d[1] -= sag * 16 * (2 * u * (1 - u) * (1 - u) - 2 * u2 * (1 - u));
                tan.add(VoxelGeometry.unit(d));
            }
        }
        return out;
    }

    /**
     * A curve's ends over route arc [from, to]: {p0, p1, t0, t1}, its points and its directions there. It leaves along
     * the run it leaves and lands along the run it lands on (at a corner the direction across it was the two runs' mean,
     * and the span left the run at an angle and doubled back over it).
     */
    static double[][] ends(Route r, double from, double to) {
        double[] p0 = r.at(from), p1 = r.at(to);
        double[] t0 = from > 1e-9 ? VoxelGeometry.unit(sub(p0, r.at(Math.max(0, from - 0.5)))) : VoxelGeometry.unit(sub(r.at(Math.min(r.length(), from + 0.5)), p0));
        double[] t1 = to < r.length() - 1e-9 ? VoxelGeometry.unit(sub(r.at(Math.min(r.length(), to + 0.5)), p1)) : VoxelGeometry.unit(sub(p1, r.at(Math.max(0, to - 0.5))));
        return new double[][]{p0, p1, t0, t1};
    }

    /** The curvature vector of curve() (see there; ends from ends()) at parameter u: toward the centre of its bend,
     *  1 / radius long. */
    static double[] curvature(double[][] ends, double ha, double hb, double sag, double u) {
        double[] p0 = ends[0], p1 = ends[1], t0 = ends[2], t1 = ends[3];
        double u2 = u * u;
        double d00 = 6 * u2 - 6 * u, d10 = 3 * u2 - 4 * u + 1, d01 = -6 * u2 + 6 * u, d11 = 3 * u2 - 2 * u;
        double e00 = 12 * u - 6, e10 = 6 * u - 4, e01 = -12 * u + 6, e11 = 6 * u - 2;
        double[] d = new double[3], dd = new double[3];
        for (int c = 0; c < 3; c++) {
            d[c] = d00 * p0[c] + d10 * ha * t0[c] + d01 * p1[c] + d11 * hb * t1[c];
            dd[c] = e00 * p0[c] + e10 * ha * t0[c] + e01 * p1[c] + e11 * hb * t1[c];
        }
        // (the sag bump -16 sag u^2 (1-u)^2 on y)
        d[1] -= sag * 16 * (2 * u * (1 - u) * (1 - u) - 2 * u2 * (1 - u));
        dd[1] -= sag * 16 * (2 - 12 * u + 12 * u2);
        double v2 = VoxelGeometry.dot(d, d);
        if (v2 < 1e-12) return new double[]{1e9, 0, 0};
        return VoxelGeometry.scale(VoxelGeometry.axpy(dd, d, -VoxelGeometry.dot(dd, d) / v2), 1 / v2);
    }

    /** The tightest bend as a share of the one whose inner side has no length: a little under it, as the curve between
     *  two of score's samples bends a little harder than at them. */
    static final double TIGHTEST = 0.95;

    /** How far a hung cable's bottom may dip into a blocked voxel (score, clear): landing, its frame still rolls a little
     *  a link before the end, and its corner dips up to a tenth of a voxel into the surface it lands on. */
    static final double SINK = 0.22;

    /** Turn between kept points of the drawn curve (radians), and the most voxels between them. */
    static final double FINE_TURN = Math.toRadians(8), FINE_STEP = 1;

    /**
     * The curve as drawn: sampled eight times as finely as curve(), then thinned to a point where its direction has
     * turned FINE_TURN since the last point kept, or FINE_STEP on (and its ends). A curve sampled evenly in its parameter
     * turned within one link where it bent hard (near a landing), and the cable drawn along it folded there.
     */
    static List<double[]> fine(Route r, double from, double to, double ha, double hb, double sag, List<double[]> tan) {
        List<double[]> t8 = new ArrayList<>();
        List<double[]> p8 = curve8(r, from, to, ha, hb, sag, t8);
        List<double[]> out = new ArrayList<>();
        out.add(p8.get(0));
        tan.add(t8.get(0));
        double[] lastT = t8.get(0), lastP = p8.get(0);
        for (int i = 1; i < p8.size(); i++) {
            boolean end = i == p8.size() - 1;
            double turn = Math.acos(Utils.limit(VoxelGeometry.dot(lastT, t8.get(i)), -1, 1));
            // (keep the point before the one that would turn or step too far: no link turns more than FINE_TURN)
            double[] nextT = end ? null : t8.get(i + 1), nextP = end ? null : p8.get(i + 1);
            boolean keep = end || Math.acos(Utils.limit(VoxelGeometry.dot(lastT, nextT), -1, 1)) > FINE_TURN || VoxelGeometry.dist(lastP, nextP) > FINE_STEP;
            if (!keep && turn <= FINE_TURN) continue;
            out.add(p8.get(i));
            tan.add(t8.get(i));
            lastT = t8.get(i);
            lastP = p8.get(i);
        }
        return out;
    }

    /** curve() with eight times its points. */
    static List<double[]> curve8(Route r, double from, double to, double ha, double hb, double sag, List<double[]> tan) {
        double[] p0 = r.at(from), p1 = r.at(to);
        int n = 8 * (int) Math.max(4, Math.ceil(VoxelGeometry.dist(p0, p1) + (ha + hb) / 3));
        return curve(r, from, to, ha, hb, sag, tan, n);
    }

    /** The energy of a candidate with the routed rest of its stretch (rest; see solve), or MAX_VALUE if that comes to
     *  limit or more, or it touches a blocked voxel, bends tighter than the cable's thickness (toward its body) or half
     *  its width, or is longer than the route it replaces. */
    static double score(CableRouter.Space space, java.util.Map<Long, Boolean> seen, Route r, double from, double to, double ha, double hb, double sag,
                        double height, double width, double y0, double rest, double limit) {
        List<double[]> tan = new ArrayList<>();
        List<double[]> c = curve(r, from, to, ha, hb, sag, tan);
        int n = c.size() - 1;
        double len = 0;
        for (int i = 1; i <= n; i++) len += VoxelGeometry.dist(c.get(i - 1), c.get(i));
        if (len > (to - from) * (1 + SLACK) + 1e-6) return Double.MAX_VALUE;   // (a little more than the route laid)
        double e = 0;
        for (int i = 1; i <= n; i++) {
            double[] p = c.get(i - 1), q = c.get(i);
            double ds = VoxelGeometry.dist(p, q);
            e += (E_GRAVITY * ((p[1] + q[1]) / 2 - y0) + E_TENSION) * ds;
        }
        for (int i = 1; i < n; i++) {
            double[] d0 = VoxelGeometry.unit(sub(c.get(i), c.get(i - 1))), d1 = VoxelGeometry.unit(sub(c.get(i + 1), c.get(i)));
            double cos = Utils.limit(d0[0] * d1[0] + d0[1] * d1[1] + d0[2] * d1[2], -1, 1);
            double turn = Math.acos(cos), ds = (VoxelGeometry.dist(c.get(i), c.get(i - 1)) + VoxelGeometry.dist(c.get(i + 1), c.get(i))) / 2;
            e += E_BEND * turn * turn / Math.max(ds, 0.1);
        }
        // (it needs no frames so far; most candidates end here)
        e += rest;
        if (e >= limit) return Double.MAX_VALUE;
        // no tighter than the cable is thick: the line is its bottom, so bent toward its body round less than its
        // thickness, or sideways round less than half its width (an odd width's far side half a voxel more), its inner
        // side folds through itself; bent both ways at once the two add up, at the corner on the inside of both; bent
        // away from the body its inner side is the line itself
        // (the curve's own curvature, at its ends and twice per link: a short handle bends it hard right where it leaves
        // or lands, which the turn between coarse points averaged away and the finely drawn curve then folded at)
        double side = width / 2 + (Math.round(width) % 2 == 1 ? 0.5 : 0);
        double[][] ends = ends(r, from, to);
        // (the cross-section as it will be drawn: the route's own normals turn at its corners, not where the curve does,
        // and judged by them a curve bending onto a floor was let through too tight for the cable's body, which folded)
        List<double[]> nrm = frames(r, from, to, c, tan);
        for (int i = 0; i <= 2 * n; i++) {
            double[] k = curvature(ends, ha, hb, sag, (double) i / (2 * n));
            double[] nr = i % 2 == 0 ? nrm.get(i / 2) : VoxelGeometry.unit(VoxelGeometry.lerp(nrm.get(i / 2), nrm.get(i / 2 + 1), 0.5));
            double kn = VoxelGeometry.dot(k, nr), kk = VoxelGeometry.dot(k, k);
            double kb = Math.sqrt(Math.max(0, kk - kn * kn));
            if (Math.max(0, kn) * height + kb * side > TIGHTEST) return Double.MAX_VALUE;
        }
        // its cable stays clear of blocks: the body above the line, SINK above its bottom and near its top, at its middle and near
        // both its sides (an odd width's far side half a voxel more: probed on both)
        double across = Math.max(0, side - 0.25);
        for (int i = 1; i < n; i++) {
            double[] nr = nrm.get(i), p = c.get(i);
            double[] bt = VoxelGeometry.unit(VoxelGeometry.cross(tan.get(i), nr), new double[3]);
            for (double f : new double[]{SINK, Math.max(0.5, height - 0.25)})
                for (double g : across > 0 ? new double[]{0, -across, across} : new double[]{0})
                    if (blockedAt(space, seen, new double[]{p[0] + nr[0] * f + bt[0] * g, p[1] + nr[1] * f + bt[1] * g, p[2] + nr[2] * f + bt[2] * g}))
                        return Double.MAX_VALUE;
        }
        return e;
    }

    /**
     * Does the cable stay out of blocked voxels all along the curve as it is drawn (fine()): its section's corners and
     * middle, a hair in, at each drawn point and at quarters of the way to the next? score's probes are a link apart and passed a
     * block's corner between two of them. Asked only of a curve that would be the best so far.
     */
    static boolean clear(CableRouter.Space space, java.util.Map<Long, Boolean> seen, Route r, double from, double to, double ha, double hb, double sag,
                         double height, double width) {
        List<double[]> tan = new ArrayList<>();
        List<double[]> c = fine(r, from, to, ha, hb, sag, tan), nrm = frames(r, from, to, c, tan);
        double side = (width / 2 + (Math.round(width) % 2 == 1 ? 0.5 : 0)) * 0.97;
        double[][] last = null;
        for (int i = 0; i < c.size(); i++) {
            double[] n = nrm.get(i), b = VoxelGeometry.unit(VoxelGeometry.cross(tan.get(i), n), new double[3]);
            double[][] now = new double[6][];
            for (int k = 0; k < 6; k++)
                now[k] = VoxelGeometry.axpy(VoxelGeometry.axpy(c.get(i), n, k < 3 ? SINK : height * 0.97), b, (k % 3 - 1) * side);
            if (last != null)
                for (int k = 0; k < 6; k++)
                    for (double u = 0.25; u < (i + 1 < c.size() ? 1.1 : 0.9); u += 0.25)
                        if (blockedAt(space, seen, VoxelGeometry.lerp(last[k], now[k], u))) return false;
            last = now;
        }
        return true;
    }

    /** Gravity and tension of the route between arcs a and b (it lies flat on its surfaces: no bending). */
    static double routed(Route r, double a, double b, double y0) {
        if (b - a < 1e-9) return 0;
        double e = 0;
        int n = (int) Math.max(1, Math.ceil(b - a));
        for (int i = 0; i < n; i++) {
            double[] p = r.at(a + (b - a) * i / n), q = r.at(a + (b - a) * (i + 1) / n);
            double ds = VoxelGeometry.dist(p, q);
            e += (E_GRAVITY * ((p[1] + q[1]) / 2 - y0) + E_TENSION) * ds;
        }
        return e;
    }

    /** Is the voxel holding point p blocked? Remembered per voxel (the search asks about the same few many times). */
    static boolean blockedAt(CableRouter.Space space, java.util.Map<Long, Boolean> seen, double[] p) {
        long vx = (long) Math.floor(p[0]), vy = (long) Math.floor(p[1]), vz = (long) Math.floor(p[2]);
        long key = (vx & 0x1FFFFF) << 42 | (vy & 0x1FFFFF) << 21 | (vz & 0x1FFFFF);
        return seen.computeIfAbsent(key, k -> space.blocked(vx, vy, vz, vx + 1, vy + 1, vz + 1));
    }

    /** Is the voxel half a voxel off the line, on the cable's body side (normal n), blocked? (The line lies on its
     *  support's surface: the support itself is right under it.) */
    static boolean blocked(CableRouter.Space space, double[] p, double[] n) {
        double x = p[0] + 0.25 * n[0], y = p[1] + 0.25 * n[1], z = p[2] + 0.25 * n[2];
        long vx = (long) Math.floor(x), vy = (long) Math.floor(y), vz = (long) Math.floor(z);
        return space.blocked(vx, vy, vz, vx + 1, vy + 1, vz + 1);
    }

    // --- per piece: what is stored (CablePart.hang2) ---

    /**
     * The hangs' share for one piece (block-local; CablePart.hang2), or null: per hang crossing it, {s0, s1 (the arc
     * range of the piece's own polyline it draws over, in eighths of a voxel), count, then count points x y z and
     * normals nx ny nz, then tangents tx ty tz (eighths, and 64ths; the normal square to the tangent)}. The piece's place on the route comes from projecting its two ends on it.
     */
    static int[] encode(CableRouter.Piece pc, Route r, List<Hang> hangs) {
        if (hangs.isEmpty() || pc.face() < 0) return null;
        long[] base = {pc.bx() * 16, pc.by() * 16, pc.bz() * 16};
        int[] pts = pc.points();
        double[] first = {base[0] + pts[0], base[1] + pts[1], base[2] + pts[2]};
        int k = pts.length - 3;
        double[] last = {base[0] + pts[k], base[1] + pts[k + 1], base[2] + pts[k + 2]};
        double p0 = project(r, first), p1 = project(r, last);
        boolean reversed = p1 < p0;
        double lo = Math.min(p0, p1), hi = Math.max(p0, p1), plen = 0;
        for (int i = 3; i < pts.length; i += 3) plen += Math.abs(pts[i] - pts[i - 3]) + Math.abs(pts[i + 1] - pts[i - 2]) + Math.abs(pts[i + 2] - pts[i - 1]);
        List<Integer> out = new ArrayList<>();
        for (Hang h : hangs) {
            double a = Math.max(lo, h.from()), b = Math.min(hi, h.to());
            if (b - a < 1e-6) continue;
            // piece-local arc (along the piece's own polyline, from its first point)
            double s0 = reversed ? hi - b : a - lo, s1 = reversed ? hi - a : b - lo;
            s0 = Math.max(0, Math.min(plen, s0));
            s1 = Math.max(0, Math.min(plen, s1));
            List<double[]> cp = new ArrayList<>(), cn = new ArrayList<>(), ct = new ArrayList<>();
            int n = h.pts().size() - 1;
            // (the direction along the curve from the whole chain: the pieces either side of a block's face then
            // carry the same cross-section there, with no crack between them; AdventurAgent saw hairlines)
            List<double[]> tan = h.tan();
            double fa = h.indexAt(a), fb = h.indexAt(b);
            double[] arcs = h.arcs();
            cp.add(chainAt(h.pts(), fa));
            cn.add(chainAt(h.nrm(), fa));
            ct.add(VoxelGeometry.unit(chainAt(tan, fa)));
            for (int i = 0; i <= n; i++) {
                double t = arcs[i];
                if (t > a + 1e-9 && t < b - 1e-9) {
                    cp.add(h.pts().get(i));
                    cn.add(h.nrm().get(i));
                    ct.add(tan.get(i).clone());   // (a copy: reversed below, and the hang's own are shared)
                }
            }
            cp.add(chainAt(h.pts(), fb));
            cn.add(chainAt(h.nrm(), fb));
            ct.add(VoxelGeometry.unit(chainAt(tan, fb)));
            if (reversed) {
                java.util.Collections.reverse(cp);
                java.util.Collections.reverse(cn);
                java.util.Collections.reverse(ct);
                for (double[] t : ct) for (int c = 0; c < 3; c++) t[c] = -t[c];
            }
            out.add((int) Math.round(s0 * 8));
            out.add((int) Math.round(s1 * 8));
            out.add(cp.size());
            for (int i = 0; i < cp.size(); i++) {
                double[] t = ct.get(i), nr = cn.get(i);
                double dot = nr[0] * t[0] + nr[1] * t[1] + nr[2] * t[2];
                // (the normal off the tangent; fallback x, not up: on a vertical drop up is the tangent)
                double[] sq = VoxelGeometry.unit(new double[]{nr[0] - dot * t[0], nr[1] - dot * t[1], nr[2] - dot * t[2]}, X);
                for (int c = 0; c < 3; c++) out.add((int) Math.round((cp.get(i)[c] - base[c]) * 8));
                for (int c = 0; c < 3; c++) out.add((int) Math.round(sq[c] * 64));
                for (int c = 0; c < 3; c++) out.add((int) Math.round(t[c] * 64));
            }
        }
        if (out.isEmpty()) return null;
        int[] res = new int[out.size()];
        for (int i = 0; i < res.length; i++) res[i] = out.get(i);
        return res;
    }

    /** The arc length on the route nearest point q. */
    static double project(Route r, double[] q) {
        double best = 0, bd = Double.MAX_VALUE;
        for (int i = 1; i < r.n(); i++) {
            double[] a = r.pts().get(i - 1), b = r.pts().get(i);
            double len = r.s()[i] - r.s()[i - 1];
            double f = 0;
            if (len > 1e-9) {
                f = ((q[0] - a[0]) * (b[0] - a[0]) + (q[1] - a[1]) * (b[1] - a[1]) + (q[2] - a[2]) * (b[2] - a[2])) / (len * len);
                f = Utils.limit(f, 0, 1);
            }
            double[] p = {a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f, a[2] + (b[2] - a[2]) * f};
            double d = VoxelGeometry.dist(p, q);
            if (d < bd - 1e-9) {
                bd = d;
                best = r.s()[i - 1] + len * f;
            }
        }
        return best;
    }

    private static final double[] X = {1, 0, 0};

    /** The chain's point at fractional node index f (linear between nodes). */
    static double[] chainAt(List<double[]> chain, double f) {
        int i = (int) Math.max(0, Math.min(chain.size() - 2, Math.floor(f)));
        double t = Utils.limit(f - i, 0, 1);
        double[] a = chain.get(i), b = chain.get(i + 1);
        return new double[]{a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t};
    }

    /** Hangs for laying: the route and its hung spans (both needed to encode each piece's share). */
    public record Laid(Route route, List<Hang> hangs) {
    }

    public static Laid laid(CableRouter.Space space, RouteKind kind, List<CableRouter.Step> steps) {
        Route r = route(space, kind, steps);
        return new Laid(r, hangs(space, kind, steps));
    }
}
