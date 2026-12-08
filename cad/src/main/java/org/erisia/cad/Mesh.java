package org.erisia.cad;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A solid given as its polygons (convex, wound counter-clockwise seen from outside), for shapes the other solids
 * don't make: what mcmodel.py's primitives made, oriented boxes, swept and turned pieces. closed: the polygons enclose
 * a volume (its thickness is checked); an open mesh is a surface (a single face, a tube without caps). A layer grows it
 * by moving its corners so that each polygon lies layer x LAYER px further out, the corners still shared.
 */
public final class Mesh extends Solid {
    public final List<double[]> polys = new ArrayList<>();
    public boolean closed;
    /** Closed and convex (a box, a capped prism): it may hide what lies inside it from the checker. */
    public boolean convex;
    /**
     * A solid of revolution about an axis (a tube or a straight prism, as its builder made it): {axis (0 x, 1 y, 2 z), c1,
     * c2 (the centre on the other two axes), inner radius (0 for a prism), outer radius, a0, a1 (its extent along the
     * axis)}, or null. The checker joins coaxial pieces that sit on each other's skin or butt end to end, which the
     * convex-hull contact test can't see. A mapped copy has none.
     */
    public double[] coax;

    public Mesh(String material) {
        this.material = material;
    }

    /** Add a polygon (x y z per corner). */
    public Mesh poly(double[]... corners) {
        double[] p = new double[3 * corners.length];
        for (int i = 0; i < corners.length; i++) System.arraycopy(corners[i], 0, p, 3 * i, 3);
        polys.add(p);
        return this;
    }

    @Override
    public Mesh free(String why) {
        super.free(why);
        return this;
    }

    @Override
    public Mesh named(String n) {
        super.named(n);
        return this;
    }

    @Override
    public Mesh layer(int n) {
        super.layer(n);
        return this;
    }

    public Mesh closed(boolean c) {
        closed = c;
        return this;
    }

    /** A copy with each corner mapped (in place on the copy's arrays) and, if flip, the winding reversed. */
    public Mesh mapped(java.util.function.Consumer<double[]> map, boolean flip) {
        Mesh m = new Mesh((String) material);
        m.closed = closed;
        m.convex = convex;
        m.name = name;
        m.argb = argb;
        for (double[] p : polys) {
            int n = p.length / 3;
            double[] q = new double[p.length];
            for (int i = 0; i < n; i++) {
                int src = flip ? n - 1 - i : i;
                double[] v = {p[3 * src], p[3 * src + 1], p[3 * src + 2]};
                map.accept(v);
                System.arraycopy(v, 0, q, 3 * i, 3);
            }
            m.polys.add(q);
        }
        return m;
    }

    @Override
    public double thickness() {
        if (!closed) return Double.POSITIVE_INFINITY;
        double[] lo = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE}, hi = {-Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        for (double[] p : polys)
            for (int i = 0; i < p.length; i++) {
                lo[i % 3] = Math.min(lo[i % 3], p[i]);
                hi[i % 3] = Math.max(hi[i % 3], p[i]);
            }
        return Math.min(hi[0] - lo[0], Math.min(hi[1] - lo[1], hi[2] - lo[2]));
    }

    @Override
    public String toString() {
        double[] lo = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE}, hi = {-Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        for (double[] p : polys)
            for (int i = 0; i < p.length; i++) {
                lo[i % 3] = Math.min(lo[i % 3], p[i]);
                hi[i % 3] = Math.max(hi[i % 3], p[i]);
            }
        return (name.isEmpty() ? "" : name + " ") + material + String.format(java.util.Locale.ROOT, " [%.2f..%.2f %.2f..%.2f %.2f..%.2f]", lo[0], hi[0], lo[1], hi[1],
            lo[2], hi[2]) + (body == null ? "" : " in " + body);
    }

    @Override
    public void emit(FaceSink sink) {
        Frame f = placeOrNull();
        Map<String, double[]> grown = layer != 0 ? grown(layer * LAYER) : null;
        int idx = 0;
        for (double[] p : polys) {
            double[] q = p.clone();
            if (grown != null)
                for (int i = 0; i < q.length; i += 3) {
                    double[] d = grown.get(key(p, i));
                    q[i] += d[0];
                    q[i + 1] += d[1];
                    q[i + 2] += d[2];
                }
            if (f != null) for (int i = 0; i < q.length; i += 3) f.apply(q, i);
            int[] vid = new int[q.length / 3];
            for (int i = 0; i < vid.length; i++) vid[i] = i;
            Face face = new Face(this, q, vid, 0, idx++);
            if (uv != null) face.uv = uv.map(face);
            sink.accept(face);
        }
    }

    static String key(double[] p, int i) {
        return Math.round(p[i] * 1e6) + "," + Math.round(p[i + 1] * 1e6) + "," + Math.round(p[i + 2] * 1e6);
    }

    /**
     * How far each corner moves for a layer g px out: the move that puts every polygon meeting at it g out along its own
     * normal (least squares where more than three meet, as at a cone's tip), so the corners stay shared and the mesh
     * stays closed. Moving each polygon on its own parted the seams.
     */
    Map<String, double[]> grown(double g) {
        Map<String, List<double[]>> normals = new HashMap<>();
        for (double[] p : polys) {
            Face raw = new Face(this, p, new int[p.length / 3], 0, 0);
            if (raw.nx == 0 && raw.ny == 0 && raw.nz == 0) continue;
            for (int i = 0; i < p.length; i += 3) {
                List<double[]> ns = normals.computeIfAbsent(key(p, i), k -> new ArrayList<>());
                boolean seen = false;
                for (double[] n : ns) seen |= n[0] * raw.nx + n[1] * raw.ny + n[2] * raw.nz > 1 - 1e-9;
                if (!seen) ns.add(new double[]{raw.nx, raw.ny, raw.nz});
            }
        }
        Map<String, double[]> out = new HashMap<>();
        for (double[] p : polys)
            for (int i = 0; i < p.length; i += 3) out.computeIfAbsent(key(p, i), k -> solve(normals.getOrDefault(k, List.of()), g));
        return out;
    }

    /** The least move d (min norm) with n . d = g for each normal n, as nearly as they allow. */
    static double[] solve(List<double[]> ns, double g) {
        double[][] a = new double[3][4];
        for (double[] n : ns)
            for (int r = 0; r < 3; r++) {
                for (int c = 0; c < 3; c++) a[r][c] += n[r] * n[c];
                a[r][3] += n[r] * g;
            }
        for (int r = 0; r < 3; r++) a[r][r] += 1e-9;   // (a corner on a flat or an edge: no move along it)
        for (int c = 0; c < 3; c++) {
            int piv = c;
            for (int r = c + 1; r < 3; r++) if (Math.abs(a[r][c]) > Math.abs(a[piv][c])) piv = r;
            double[] t = a[c];
            a[c] = a[piv];
            a[piv] = t;
            for (int r = 0; r < 3; r++) {
                if (r == c) continue;
                double k = a[r][c] / a[c][c];
                for (int j = c; j < 4; j++) a[r][j] -= k * a[c][j];
            }
        }
        return new double[]{a[0][3] / a[0][0], a[1][3] / a[1][1], a[2][3] / a[2][2]};
    }
}
