package org.erisia.cad;

import java.util.ArrayList;
import java.util.List;

/**
 * A hollowed solid: a box or a prism/frustum with some of its faces taken away and a wall left behind (a cup, a trough,
 * a tray, a square duct), made as one closed, concave Mesh. Every solid is closed (Baughn 2026-12-08: "there should be
 * no zero-volume parts to a model"), so an opening is modelled as a hollow, never as a missing face. The mesh is not
 * convex: the checker never takes it as hiding what lies in it, nor does the culling pass (Cull).
 */
public final class Hollow {
    private Hollow() {
    }

    /**
     * The solid with these faces taken away and a wall `wall` px thick left on the others (and round the opening). A Box:
     * faces by Box face number (0 -x, 1 +x, 2 -y, 3 +y, 4 -z, 5 +z), any non-empty set but all six, and not one that
     * keeps only two opposite faces (two walls apart, no one solid); the wall is measured square to each face. A
     * Frustum: Frustum.CAP0 and/or CAP1 (its side always stays, so it is one solid); the wall is measured across the
     * axis on the sides and along it at a kept cap. The mesh takes the solid's name, material, colour, part, frame,
     * body, free reason, culling and ghost flags (a UvMap made for the solid's own face kinds is not carried over); it
     * can't be layered. It is a new solid: a relation (attach, abut, within...) must name it, not the solid it was made
     * from, which is left out of the model.
     */
    public static Mesh hollow(Solid solid, int[] faces, double wall) {
        if (faces == null || faces.length == 0) throw new IllegalArgumentException("hollow: no faces taken away from " + solid);
        if (!(wall > 0)) throw new IllegalArgumentException("hollow: wall " + wall + " px of " + solid);
        if (solid.layer != 0) throw new IllegalArgumentException("hollow: " + solid + " is layered");
        Mesh m;
        if (solid instanceof Box b) m = box(b, faces, wall);
        else if (solid instanceof Frustum f) m = frustum(f, faces, wall);
        else throw new IllegalArgumentException("hollow: only a Box or a Frustum, not " + solid);
        m.name = solid.name;
        m.argb = solid.argb;
        m.part = solid.part;
        m.frame = solid.frame;
        m.body = solid.body;
        m.free = solid.free;
        m.cull = solid.cull;
        m.ghost = solid.ghost;
        return m;
    }

    /** A box less an inner box that reaches the outer one on the taken faces, as the faces of a 3 x 3 x 3 grid of cells. */
    static Mesh box(Box b, int[] faces, double wall) {
        boolean[] gone = new boolean[6];
        for (int f : faces) {
            if (f < 0 || f > 5) throw new IllegalArgumentException("hollow: no Box face " + f);
            gone[f] = true;
        }
        int kept = 0;
        for (boolean g : gone) if (!g) kept++;
        if (kept == 0) throw new IllegalArgumentException("hollow: all six faces of " + b + " taken away");
        for (int k = 0; k < 3; k++)
            if (kept == 2 && !gone[2 * k] && !gone[2 * k + 1])
                throw new IllegalArgumentException("hollow: only the two opposite faces " + 2 * k + " and " + (2 * k + 1) + " of " + b
                    + " kept: two walls apart, not one solid");
        double[] ilo = new double[3], ihi = new double[3];
        double[][] grid = new double[3][];
        for (int k = 0; k < 3; k++) {
            ilo[k] = gone[2 * k] ? b.lo[k] : b.lo[k] + wall;
            ihi[k] = gone[2 * k + 1] ? b.hi[k] : b.hi[k] - wall;
            if (ihi[k] - ilo[k] < Checker.EPS)
                throw new IllegalArgumentException("hollow: a wall of " + wall + " px leaves no inside in " + b + " along axis " + k);
            grid[k] = distinct(b.lo[k], ilo[k], ihi[k], b.hi[k]);
        }
        Mesh m = new Mesh(null);
        m.material = b.material;
        int[] n = {grid[0].length - 1, grid[1].length - 1, grid[2].length - 1};
        for (int i = 0; i < n[0]; i++)
            for (int j = 0; j < n[1]; j++)
                for (int l = 0; l < n[2]; l++) {
                    int[] c = {i, j, l};
                    if (!solid(grid, c, ilo, ihi)) continue;
                    for (int k = 0; k < 3; k++)
                        for (int s = 0; s < 2; s++) {
                            int[] d = c.clone();
                            d[k] += s == 0 ? -1 : 1;
                            if (d[k] >= 0 && d[k] < n[k] && solid(grid, d, ilo, ihi)) continue;
                            m.polys.add(cellFace(grid, c, k, s));
                        }
                }
        return m;
    }

    static double[] distinct(double... v) {
        List<Double> out = new ArrayList<>();
        for (double x : v) if (out.isEmpty() || x > out.get(out.size() - 1)) out.add(x);
        double[] r = new double[out.size()];
        for (int i = 0; i < r.length; i++) r[i] = out.get(i);
        return r;
    }

    /** Is the cell (grid indices) outside the inner box? */
    static boolean solid(double[][] grid, int[] c, double[] ilo, double[] ihi) {
        for (int k = 0; k < 3; k++) {
            double mid = (grid[k][c[k]] + grid[k][c[k] + 1]) / 2;
            if (mid < ilo[k] || mid > ihi[k]) return true;
        }
        return false;
    }

    /** The cell's face on axis k, side s (0 low, 1 high), wound outward. */
    static double[] cellFace(double[][] grid, int[] c, int k, int s) {
        int[] o = Frustum.others(k);
        double a = grid[k][c[k] + s];
        double u0 = grid[o[0]][c[o[0]]], u1 = grid[o[0]][c[o[0]] + 1], v0 = grid[o[1]][c[o[1]]], v1 = grid[o[1]][c[o[1]] + 1];
        double[][] q = {{u0, v0}, {u1, v0}, {u1, v1}, {u0, v1}};
        double[] p = new double[12];
        for (int i = 0; i < 4; i++) {
            p[3 * i + k] = a;
            p[3 * i + o[0]] = q[i][0];
            p[3 * i + o[1]] = q[i][1];
        }
        double[] hint = new double[3];
        hint[k] = s == 0 ? -1 : 1;
        return outward(p, hint);
    }

    /** A frustum less an inner one (the wall in from its sides and kept caps), open at the taken caps. */
    static Mesh frustum(Frustum f, int[] faces, double wall) {
        boolean open0 = false, open1 = false;
        for (int c : faces) {
            if (c == Frustum.CAP0) open0 = true;
            else if (c == Frustum.CAP1) open1 = true;
            else throw new IllegalArgumentException("hollow: a frustum's faces are Frustum.CAP0 and CAP1, not " + c);
        }
        double len = f.a1 - f.a0;
        double ia0 = open0 ? f.a0 : f.a0 + wall, ia1 = open1 ? f.a1 : f.a1 - wall;
        double ri0 = radius(f, ia0) - wall, ri1 = radius(f, ia1) - wall;
        if (ia1 - ia0 < Checker.EPS || Math.min(ri0, ri1) < Checker.EPS)
            throw new IllegalArgumentException("hollow: a wall of " + wall + " px leaves no inside in " + f + " (" + len + " px long)");
        int S = f.sides;
        double[][] o0 = ring(f, f.r0, f.a0), o1 = ring(f, f.r1, f.a1), i0 = ring(f, ri0, ia0), i1 = ring(f, ri1, ia1);
        Mesh m = new Mesh(null);
        m.material = f.material;
        int[] o = Frustum.others(f.axis);
        double[] down = new double[3], up = new double[3];
        down[f.axis] = -1;
        up[f.axis] = 1;
        for (int k = 0; k < S; k++) {
            int k1 = (k + 1) % S;
            double ang = 2 * Math.PI * (k + f.phase + 0.5) / S;
            double[] out = new double[3];
            out[o[0]] = Math.cos(ang);
            out[o[1]] = Math.sin(ang);
            double[] in = {-out[0], -out[1], -out[2]};
            m.polys.add(outward(corners(o0[k], o0[k1], o1[k1], o1[k]), out));
            m.polys.add(outward(corners(i0[k], i0[k1], i1[k1], i1[k]), in));
            if (open0) m.polys.add(outward(corners(o0[k], o0[k1], i0[k1], i0[k]), down));
            if (open1) m.polys.add(outward(corners(o1[k], o1[k1], i1[k1], i1[k]), up));
        }
        // (a kept cap: the outer one, and the inner one facing into the cavity)
        if (!open0) {
            m.polys.add(outward(corners(o0), down));
            m.polys.add(outward(corners(i0), up));
        }
        if (!open1) {
            m.polys.add(outward(corners(o1), up));
            m.polys.add(outward(corners(i1), down));
        }
        return m;
    }

    static double radius(Frustum f, double a) {
        return f.r0 + (f.r1 - f.r0) * (a - f.a0) / (f.a1 - f.a0);
    }

    /** The corners at radius r, at a along the axis (Frustum's angles). */
    static double[][] ring(Frustum f, double r, double a) {
        int[] o = Frustum.others(f.axis);
        double[][] out = new double[f.sides][];
        for (int k = 0; k < f.sides; k++) {
            double ang = 2 * Math.PI * (k + f.phase) / f.sides;
            double[] v = new double[3];
            v[o[0]] = f.c1 + r * Math.cos(ang);
            v[o[1]] = f.c2 + r * Math.sin(ang);
            v[f.axis] = a;
            out[k] = v;
        }
        return out;
    }

    static double[] corners(double[]... vs) {
        double[] p = new double[3 * vs.length];
        for (int i = 0; i < vs.length; i++) System.arraycopy(vs[i], 0, p, 3 * i, 3);
        return p;
    }

    /** The polygon, its winding reversed if its normal (as a Face reads it) points against the hint. */
    static double[] outward(double[] p, double[] hint) {
        int n = p.length / 3;
        Face f = new Face(null, p, new int[n], 0, 0);
        if (f.nx * hint[0] + f.ny * hint[1] + f.nz * hint[2] >= 0) return p;
        double[] q = new double[p.length];
        for (int i = 0; i < n; i++) System.arraycopy(p, 3 * (n - 1 - i), q, 3 * i, 3);
        return q;
    }
}
