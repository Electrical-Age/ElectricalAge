package mods.eln.cad.models;

import org.erisia.cad.Mesh;

import java.util.ArrayList;
import java.util.List;

import static mods.eln.cad.models.Mc.v;

/**
 * Curved closed solids for bodywork (the quad bike's): a skin over a row of cross-sections (loft), a bent tube in one
 * piece (pipe), a turned ring (lathe), a coil spring. px, any origin; the winding follows from the volume. Straight ones: Mc.prism, Column.rod.
 */
public final class LoftKit {
    private LoftKit() {
    }

    /** The skin over these cross-sections (each the same number of corners, in the same order, convex and flat), capped at both ends. */
    public static Mesh loft(String mat, double[][]... rings) {
        return skin(mat, rings, false);
    }

    /** round: the last ring joins the first again (a hoop), so there are no caps. */
    static Mesh skin(String mat, double[][][] rings, boolean round) {
        int k = rings.length, n = rings[0].length;
        List<double[][]> polys = new ArrayList<>();
        for (int i = 0; i < (round ? k : k - 1); i++)
            for (int j = 0; j < n; j++) {
                double[] a = rings[i][j], b = rings[i][(j + 1) % n], c = rings[(i + 1) % k][(j + 1) % n], d = rings[(i + 1) % k][j];
                if (flat(a, b, c, d)) polys.add(new double[][]{a, b, c, d});
                else {
                    polys.add(new double[][]{a, b, c});
                    polys.add(new double[][]{a, c, d});
                }
            }
        if (!round) {
            polys.add(Mc.reversed(rings[0]));
            polys.add(rings[k - 1]);
        }
        double vol = 0;
        for (double[][] p : polys) for (int i = 1; i + 1 < p.length; i++) vol += dot(p[0], cross(p[i], p[i + 1]));
        Mesh m = new Mesh(mat);
        for (double[][] p : polys) m.poly(vol < 0 ? Mc.reversed(p) : p);
        return m;
    }

    /** Is d within 0.02 px of the plane of a, b and c (well under the checker's EPS)? Then one face does, and is drawn as one quad. */
    static boolean flat(double[] a, double[] b, double[] c, double[] d) {
        double[] n = cross(sub(b, a), sub(c, a));
        return Math.abs(dot(n, sub(d, a))) <= 0.02 * len(n);
    }

    /** A tube along these points, bent in one piece (a ring of n corners at each, square to the way through it). */
    public static Mesh pipe(String mat, double r, int n, double[]... pts) {
        return tube(mat, r, n, pts, false);
    }

    /** The same closed into a hoop: the last point runs on to the first. */
    public static Mesh hoop(String mat, double r, int n, double[]... pts) {
        return tube(mat, r, n, pts, true);
    }

    private static Mesh tube(String mat, double r, int n, double[][] pts, boolean round) {
        int k = pts.length;
        double[][][] rings = new double[k][n][];
        double[] side = null;
        for (int i = 0; i < k; i++) {
            double[] in = i > 0 || round ? unit(sub(pts[i], pts[(i + k - 1) % k])) : null, out = i < k - 1 || round ? unit(sub(pts[(i + 1) % k], pts[i])) : null;
            double[] t = in == null ? out : out == null ? in : unit(add(in, out, 1));
            if (side == null) side = Math.abs(t[1]) < 0.9 ? v(0, 1, 0) : v(0, 0, 1);
            side = unit(add(side, t, -dot(side, t)));   // (carried along the tube without twisting)
            double[] up = cross(t, side);
            for (int j = 0; j < n; j++) {
                double a = Math.PI / n + 2 * Math.PI * j / n;
                rings[i][j] = add(add(pts[i], side, r * Math.cos(a)), up, r * Math.sin(a));
            }
        }
        return skin(mat, rings, round);
    }

    /** The points with each inner corner (every corner, if round) rounded off to radius r in segs steps. */
    public static double[][] bent(double r, int segs, boolean round, double[]... pts) {
        List<double[]> out = new ArrayList<>();
        int k = pts.length;
        for (int i = 0; i < k; i++) {
            // (an end, or a point on a straight: nothing to round)
            if (!round && (i == 0 || i == k - 1) || len(cross(unit(sub(pts[(i + k - 1) % k], pts[i])), unit(sub(pts[(i + 1) % k], pts[i])))) < 1e-6) {
                out.add(pts[i]);
                continue;
            }
            double[] p = pts[i], a = sub(pts[(i + k - 1) % k], p), b = sub(pts[(i + 1) % k], p);
            double half = Math.acos(Math.max(-1, Math.min(1, dot(unit(a), unit(b))))) / 2;
            double cut = Math.min(r / Math.tan(half), 0.45 * Math.min(len(a), len(b)));
            double[] from = add(p, unit(a), cut), to = add(p, unit(b), cut);
            for (int s = 0; s <= segs; s++) {   // (a quadratic curve through the cut: near enough an arc)
                double t = s / (double) segs;
                out.add(add(add(v(0, 0, 0), from, (1 - t) * (1 - t)), add(add(v(0, 0, 0), p, 2 * t * (1 - t)), to, t * t), 1));
            }
        }
        return out.toArray(new double[0][]);
    }

    /** A ring turned about axis x through (cy, cz): its profile {x, r, x, r, ...} (closed, clear of the axis) round n steps. The checker takes it for a tube between its least and greatest radius. */
    public static Mesh lathe(String mat, double cy, double cz, int n, double... profile) {
        int k = profile.length / 2;
        double[][][] rings = new double[n][k][];
        double lo = 1e9, hi = -1e9, in = 1e9, out = 0;
        for (int i = 0; i < n; i++)
            for (int j = 0; j < k; j++) rings[i][j] = Mc.pt('x', cy, cz, profile[2 * j], Math.PI / n + 2 * Math.PI * i / n, profile[2 * j + 1]);
        for (int j = 0; j < k; j++) {
            lo = Math.min(lo, profile[2 * j]);
            hi = Math.max(hi, profile[2 * j]);
            in = Math.min(in, profile[2 * j + 1]);
            out = Math.max(out, profile[2 * j + 1]);
        }
        Mesh m = skin(mat, rings, true);
        m.coax = new double[]{0, cy, cz, in, out, lo, hi};
        return m;
    }

    /** A coil spring from a to b: turns of radius r, wire wr thick (n-sided), segs steps a turn. */
    public static Mesh spring(String mat, double[] a, double[] b, double r, double wr, double turns, int segs, int n) {
        double[] t = unit(sub(b, a)), s = unit(cross(t, Math.abs(t[0]) < 0.9 ? v(1, 0, 0) : v(0, 0, 1))), u = cross(t, s);
        int k = (int) Math.round(turns * segs);
        double[][] pts = new double[k + 1][];
        for (int i = 0; i <= k; i++) {
            double ang = 2 * Math.PI * i / segs;
            pts[i] = add(add(add(a, sub(b, a), i / (double) k), s, r * Math.cos(ang)), u, r * Math.sin(ang));
        }
        return pipe(mat, wr, n, pts);
    }

    static double[] sub(double[] a, double[] b) {
        return v(a[0] - b[0], a[1] - b[1], a[2] - b[2]);
    }

    /** a + k b. */
    static double[] add(double[] a, double[] b, double k) {
        return v(a[0] + k * b[0], a[1] + k * b[1], a[2] + k * b[2]);
    }

    static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    static double[] cross(double[] a, double[] b) {
        return v(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]);
    }

    static double len(double[] a) {
        return Math.sqrt(dot(a, a));
    }

    static double[] unit(double[] a) {
        double l = len(a);
        return v(a[0] / l, a[1] / l, a[2] / l);
    }
}
