package org.erisia.cad;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Checks a model (board #44; Baughn: stop whack-a-moling clipping bugs). It reports, it never nudges:
 * <ul>
 * <li>degenerate: a solid thinner than EPS on some dimension, or a face of no area;</li>
 * <li>closed (closure, not part of check: the device models' catalog runs it; the runtime voxel geometry still leaves
 * faces out): every drawn solid is a closed surface enclosing a volume (Baughn 2026-12-08: "there should be no
 * zero-volume parts to a model"; an open prism end showed the prism's inside, its back faces culled);</li>
 * <li>z-fight: two faces of different solids facing the same way, in the same plane (within EPS), overlapping by more
 * than AREA, that look different there (another material, colour or texture mapping). Opposite-facing faces in one
 * plane don't z-fight: back faces are culled;</li>
 * <li>the model's declared relations (Relation).</li>
 * </ul>
 * Decals that are meant to sit over a surface say so with Solid.layer.
 */
public final class Checker {
    private Checker() {
    }

    /** Distance (px) under which two planes are the same and a solid is too thin. */
    public static final double EPS = 0.05;
    /** Overlap (px^2) over which coplanar faces z-fight. */
    public static final double AREA = 1e-4;

    public record Issue(String rule, String what) {
        @Override
        public String toString() {
            return rule + ": " + what;
        }
    }

    public static List<Issue> check(Model m) {
        List<Issue> out = new ArrayList<>();
        for (Solid s : m.solids)
            if (s.thickness() < EPS) out.add(new Issue("degenerate", s + " is " + fmt(s.thickness()) + " px thin"));
        List<Solid> convex = new ArrayList<>();
        for (Solid s : m.solids) if (!s.ghost && (s instanceof Box || s instanceof Frustum || s instanceof Mesh me && me.convex)) convex.add(s);
        out.addAll(faces(m.faces(), convex));
        out.addAll(relations(m));
        out.addAll(connectivity(m));
        return out;
    }

    /** How near (px) two corners of a solid must be to be one vertex, and a corner to an edge to split it there. */
    static final double WELD = 1e-4;
    /** The volume (px^3) a closed solid must enclose. */
    public static final double VOLUME = 1e-4;

    /** Every drawn solid that isn't closed (Checker.open says how). */
    public static List<Issue> closure(Model m) {
        List<Issue> out = new ArrayList<>();
        for (Solid s : m.solids) {
            if (s.ghost) continue;
            String why = open(s.faces());
            if (why != null) out.add(new Issue("closed", s + " " + why));
        }
        return out;
    }

    /**
     * Why these faces (one solid's) aren't a closed surface, or null if they are: each edge (corners welded within
     * WELD; an edge with another face's corner on it is split there, as a cap fanned to a ring's corners meets a side)
     * must be met once each way, by exactly two faces wound alike; the faces must hang together through their edges as
     * one surface (not two shells, nor a shell with a two-sided sheet inside it), and it must enclose over VOLUME, outward.
     */
    public static String open(List<Face> faces) {
        List<double[]> verts = new ArrayList<>();
        Map<Long, List<Integer>> grid = new HashMap<>();
        List<int[]> polys = new ArrayList<>();
        for (Face f : faces) {
            int[] ids = new int[f.n];
            int k = 0;
            for (int i = 0; i < f.n; i++) {
                int id = weld(verts, grid, f.xyz[3 * i], f.xyz[3 * i + 1], f.xyz[3 * i + 2]);
                if (k == 0 || ids[k - 1] != id) ids[k++] = id;
            }
            while (k > 1 && ids[k - 1] == ids[0]) k--;
            if (k >= 3) polys.add(java.util.Arrays.copyOf(ids, k));
        }
        if (polys.isEmpty()) return "has no faces";
        Map<Long, Integer> edges = new HashMap<>();
        Map<Long, Integer> owner = new HashMap<>();   // (an edge, either way, to the first polygon on it: to join them)
        int[] shell = new int[polys.size()];
        for (int i = 0; i < shell.length; i++) shell[i] = i;
        double[] part = new double[polys.size()];
        long nv = verts.size();
        double volume = 0;
        for (int pi = 0; pi < polys.size(); pi++) {
            int[] p = polys.get(pi);
            for (int i = 0; i < p.length; i++) {
                int a = p[i], b = p[(i + 1) % p.length];
                List<double[]> on = new ArrayList<>();   // (corners lying inside the edge: t, id)
                double[] va = verts.get(a), vb = verts.get(b);
                double dx = vb[0] - va[0], dy = vb[1] - va[1], dz = vb[2] - va[2], len2 = dx * dx + dy * dy + dz * dz;
                for (int v = 0; v < verts.size(); v++) {
                    if (v == a || v == b) continue;
                    double[] c = verts.get(v);
                    double t = ((c[0] - va[0]) * dx + (c[1] - va[1]) * dy + (c[2] - va[2]) * dz) / len2;
                    if (t <= 0 || t >= 1) continue;
                    double ex = va[0] + t * dx - c[0], ey = va[1] + t * dy - c[1], ez = va[2] + t * dz - c[2];
                    if (ex * ex + ey * ey + ez * ez < WELD * WELD) on.add(new double[]{t, v});
                }
                on.sort((x, y) -> Double.compare(x[0], y[0]));
                int from = a;
                for (double[] o : on) {
                    edges.merge(from * nv + (int) o[1], 1, Integer::sum);
                    join(owner, shell, from, (int) o[1], nv, pi);
                    from = (int) o[1];
                }
                edges.merge(from * nv + b, 1, Integer::sum);
                join(owner, shell, from, b, nv, pi);
            }
            double[] o = verts.get(p[0]);
            for (int i = 1; i + 1 < p.length; i++) {
                double[] u = verts.get(p[i]), w = verts.get(p[i + 1]);
                part[pi] += (o[0] * (u[1] * w[2] - u[2] * w[1]) + o[1] * (u[2] * w[0] - u[0] * w[2]) + o[2] * (u[0] * w[1] - u[1] * w[0])) / 6;
            }
            volume += part[pi];
        }
        int lone = 0, twice = 0;
        long eg = -1;
        for (var e : edges.entrySet()) {
            long a = e.getKey() / nv, b = e.getKey() % nv;
            int back = edges.getOrDefault(b * nv + a, 0);
            if (back == 0) lone++;
            else if (e.getValue() != 1 || back != 1) twice++;
            else continue;
            if (eg < 0) eg = e.getKey();
        }
        if (lone + twice > 0) {
            double[] a = verts.get((int) (eg / nv)), b = verts.get((int) (eg % nv));
            String at = String.format(java.util.Locale.ROOT, " (e.g. %.2f %.2f %.2f to %.2f %.2f %.2f)", a[0], a[1], a[2], b[0], b[1], b[2]);
            if (lone > 0) return "is open: " + lone + " edge" + (lone == 1 ? "" : "s") + " with a face on one side only" + (twice > 0 ? ", " + twice
                + " met by more than two faces or wound against their neighbours" : "") + at;
            return "isn't one closed surface: " + twice + " edge" + (twice == 1 ? "" : "s") + " met by more than two faces or wound against their neighbours" + at;
        }
        Map<Integer, Double> shells = new java.util.TreeMap<>();
        for (int i = 0; i < part.length; i++) shells.merge(find(shell, i), part[i], Double::sum);
        if (shells.size() > 1) {
            double least = Double.MAX_VALUE;
            for (double v : shells.values()) least = Math.min(least, v);
            return "isn't one closed surface: " + shells.size() + " separate shells, the least enclosing " + fmt(least) + " px^3"
                + (least <= VOLUME ? " (a two-sided sheet)" : "");
        }
        if (volume < 0) return "is inside out (its faces wound inward, " + fmt(-volume) + " px^3)";
        if (volume <= VOLUME) return "encloses no volume (" + fmt(volume) + " px^3)";
        return null;
    }

    /** Polygon pi is on the edge a-b (either way): join it to the first polygon seen on that edge. */
    static void join(Map<Long, Integer> owner, int[] shell, int a, int b, long nv, int pi) {
        Integer first = owner.putIfAbsent(Math.min(a, b) * nv + Math.max(a, b), pi);
        if (first != null) union(shell, first, pi);
    }

    /** The vertex within WELD of (x, y, z), added if there is none. */
    static int weld(List<double[]> verts, Map<Long, List<Integer>> grid, double x, double y, double z) {
        long ix = Math.round(x / (4 * WELD)), iy = Math.round(y / (4 * WELD)), iz = Math.round(z / (4 * WELD));
        for (long a = ix - 1; a <= ix + 1; a++)
            for (long b = iy - 1; b <= iy + 1; b++)
                for (long c = iz - 1; c <= iz + 1; c++)
                    for (int id : grid.getOrDefault(cell(a, b, c), List.of())) {
                        double[] v = verts.get(id);
                        if (Math.abs(v[0] - x) < WELD && Math.abs(v[1] - y) < WELD && Math.abs(v[2] - z) < WELD) return id;
                    }
        verts.add(new double[]{x, y, z});
        grid.computeIfAbsent(cell(ix, iy, iz), k -> new ArrayList<>()).add(verts.size() - 1);
        return verts.size() - 1;
    }

    static long cell(long a, long b, long c) {
        return (a * 73856093L) ^ (b * 19349663L) ^ (c * 83492791L);
    }

    /** The contact share two solids of a body must reach to count as joined. */
    public static final double CONNECT_SHARE = 0.5;

    /**
     * Every drawn solid hangs together with its body (Solid.body; else its moving part, else the model): linked to the
     * body's main piece (its biggest solid's) through contacts that each hold over CONNECT_SHARE of the narrower
     * piece's outline, seen along the contact. Solids marked free are left out. Reports each solid that isn't linked,
     * with its best link to the rest if it has a weak one.
     */
    public static List<Issue> connectivity(Model m) {
        Map<Object, List<Solid>> bodies = new java.util.LinkedHashMap<>();
        Object root = new Object();
        for (Solid s : m.solids) {
            if (s.ghost || s.free != null) continue;
            Object key = s.body != null ? s.body : s.part != null && s.part.movingAncestor() != null ? s.part.movingAncestor() : root;
            bodies.computeIfAbsent(key, k -> new ArrayList<>()).add(s);
        }
        List<Issue> out = new ArrayList<>();
        Map<Solid, List<Face>> faces = new HashMap<>();
        Map<Solid, Geom.Hull> hulls = new HashMap<>();
        for (List<Solid> body : bodies.values()) {
            int n = body.size();
            if (n < 2) continue;
            int[] comp = new int[n];
            for (int i = 0; i < n; i++) comp[i] = i;
            double[][] share = new double[n][n];
            double[][] box = new double[n][];
            for (int i = 0; i < n; i++) box[i] = bounds(faces.computeIfAbsent(body.get(i), Solid::faces));
            for (int i = 0; i < n; i++)
                for (int j = i + 1; j < n; j++) {
                    Solid a = body.get(i), b = body.get(j);
                    double co = coaxJoint(a, b);   // (coaxial pieces the hull test can't see; else the hull test as ever)
                    if (co >= CONNECT_SHARE - 1e-9) {
                        share[i][j] = share[j][i] = co;
                        union(comp, i, j);
                        continue;
                    }
                    if (apart(box[i], box[j])) continue;   // (the hull test would say so too, slowly on a coil or a bent tube)
                    Geom.Hull ha = hulls.computeIfAbsent(a, k -> new Geom.Hull(faces.computeIfAbsent(k, Solid::faces)));
                    Geom.Hull hb = hulls.computeIfAbsent(b, k -> new Geom.Hull(faces.computeIfAbsent(k, Solid::faces)));
                    double[] sa = Geom.separationAxis(ha, hb);
                    if (sa[0] > EPS) continue;
                    double[] axis = {sa[1], sa[2], sa[3]};
                    // (both ways: a piece's part inside the other; an open or hollow piece holds nothing inside itself)
                    double s = Math.max(Geom.joint(faces.get(a), faces.get(b), axis, EPS, false), Geom.joint(faces.get(b), faces.get(a), axis, EPS, false));
                    share[i][j] = share[j][i] = s;
                    if (s >= CONNECT_SHARE - 1e-9) union(comp, i, j);
                }
            // the main piece: the component with the most bulk (its solids' bounding volumes), named by its biggest solid
            Map<Integer, Double> bulk = new HashMap<>();
            double[] vol = new double[n];
            for (int i = 0; i < n; i++) {
                double[] bb = box[i];
                vol[i] = (bb[3] - bb[0] + 0.01) * (bb[4] - bb[1] + 0.01) * (bb[5] - bb[2] + 0.01);
                bulk.merge(find(comp, i), vol[i], Double::sum);
            }
            int main = 0;
            for (int i = 0; i < n; i++)
                if (bulk.get(find(comp, i)) > bulk.get(find(comp, main)) || find(comp, i) == find(comp, main) && vol[i] > vol[main]) main = i;
            int mainRoot = find(comp, main);
            for (int i = 0; i < n; i++) {
                if (find(comp, i) == mainRoot) continue;
                int best = -1;
                for (int j = 0; j < n; j++) if (find(comp, j) != find(comp, i) && (best < 0 || share[i][j] > share[i][best])) best = j;
                String why = best >= 0 && share[i][best] > 0 ? "its best link, to " + body.get(best) + ", holds " + Math.round(100 * share[i][best]) + " %"
                    : "it touches nothing else of its body";
                out.add(new Issue("connected", body.get(i) + " isn't joined to the main piece (" + body.get(main) + "): " + why));
            }
        }
        return out;
    }

    /** How far apart (px) two coaxial skins or ends may be and still meet (a polygon's flats sit inside its radius). */
    public static final double COAX_TOL = 0.1;

    /**
     * The joint between two coaxial solids of revolution (Mesh.coax), as a share like Geom.joint's, or 0 if they aren't
     * coaxial or don't meet: one on the other's skin (a band on a former) by their common length over the shorter one's;
     * their walls overlapping (a piece sunk into the other) 1; butted end to end (a flange on a tube's end) by the ring
     * they share over the narrower one's.
     */
    static double coaxJoint(Solid a, Solid b) {
        if (!(a instanceof Mesh ma) || !(b instanceof Mesh mb) || ma.coax == null || mb.coax == null) return 0;
        double[] p = ma.coax, q = mb.coax;
        if (p[0] != q[0] || Math.abs(p[1] - q[1]) > EPS || Math.abs(p[2] - q[2]) > EPS) return 0;
        double axial = Math.min(p[6], q[6]) - Math.max(p[5], q[5]);
        if (axial > EPS) {
            double shorter = Math.min(p[6] - p[5], q[6] - q[5]);
            if (Math.abs(p[3] - q[4]) <= COAX_TOL || Math.abs(q[3] - p[4]) <= COAX_TOL) return Math.min(1, axial / shorter);
            if (Math.min(p[4], q[4]) - Math.max(p[3], q[3]) > EPS) return 1;
            return 0;
        }
        if (Math.abs(p[6] - q[5]) <= EPS || Math.abs(q[6] - p[5]) <= EPS) {
            double lo = Math.max(p[3], q[3]), hi = Math.min(p[4], q[4]);
            if (hi <= lo) return 0;
            double ringA = p[4] * p[4] - p[3] * p[3], ringB = q[4] * q[4] - q[3] * q[3];
            return Math.min(1, (hi * hi - lo * lo) / Math.min(ringA, ringB));
        }
        return 0;
    }

    static int find(int[] c, int i) {
        while (c[i] != i) i = c[i] = c[c[i]];
        return i;
    }

    static void union(int[] c, int i, int j) {
        c[find(c, i)] = find(c, j);
    }

    /** Are these bounds (lo x y z, hi x y z) more than COAX_TOL (over EPS) apart, so that what is in them is too? */
    static boolean apart(double[] a, double[] b) {
        for (int k = 0; k < 3; k++) if (a[k] - b[k + 3] > COAX_TOL || b[k] - a[k + 3] > COAX_TOL) return true;
        return false;
    }

    static double[] bounds(List<Face> faces) {
        double[] r = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        for (Face f : faces)
            for (int i = 0; i < f.n; i++)
                for (int k = 0; k < 3; k++) {
                    r[k] = Math.min(r[k], f.xyz[3 * i + k]);
                    r[k + 3] = Math.max(r[k + 3], f.xyz[3 * i + k]);
                }
        return r;
    }

    /** Degenerate faces and z-fights in a soup of faces (a model's, or another engine's output). */
    public static List<Issue> faces(List<Face> faces) {
        return faces(faces, List.of());
    }

    /**
     * ... where an overlap lying wholly inside one of the occluders (convex solids: a fitting ring over a bend) is
     * hidden and not reported.
     */
    public static List<Issue> faces(List<Face> faces, List<Solid> occluders) {
        return scan(faces, occluders, null);
    }

    /** The pairs of faces that z-fight (for pictures that mark them). */
    public static List<Face[]> fights(List<Face> faces) {
        List<Face[]> pairs = new ArrayList<>();
        scan(faces, List.of(), pairs);
        return pairs;
    }

    static List<Issue> scan(List<Face> faces, List<Solid> occluders, List<Face[]> pairs) {
        Map<Solid, List<Face>> occ = new HashMap<>();
        List<Issue> out = new ArrayList<>();
        Map<Long, List<Face>> byNormal = new HashMap<>();
        for (Face f : faces) {
            if (Geom.distinct(f).length < 9 || f.area() < 1e-6) {
                out.add(new Issue("degenerate", "a face of no area: " + f));
                continue;
            }
            byNormal.computeIfAbsent(key(f), k -> new ArrayList<>()).add(f);
        }
        double[] area = new double[1];
        for (List<Face> group : byNormal.values()) {
            group.sort((a, b) -> Double.compare(a.plane(), b.plane()));
            for (int i = 0; i < group.size(); i++) {
                Face a = group.get(i);
                for (int j = i + 1; j < group.size(); j++) {
                    Face b = group.get(j);
                    if (b.plane() - a.plane() >= EPS) break;
                    if (a.solid != null && a.solid == b.solid) continue;
                    if (a.nx * b.nx + a.ny * b.ny + a.nz * b.nz < 1 - 1e-4) continue;
                    double[] poly = Geom.overlap(a, b, area);
                    if (poly == null || area[0] <= AREA) continue;
                    if (looksSame(a, b, poly) || hidden(poly, a.solid, b.solid, occluders, occ)) continue;
                    out.add(new Issue("z-fight", fmt(area[0]) + " px^2 of " + a + "\n    and " + b));
                    if (pairs != null) pairs.add(new Face[]{a, b});
                }
            }
        }
        return out;
    }

    /** The normal, quantised, as a map key (a neighbour bucket's faces are rarer than exact ones; both are checked by dot). */
    static long key(Face f) {
        long x = Math.round(f.nx * 1000), y = Math.round(f.ny * 1000), z = Math.round(f.nz * 1000);
        return (x + 1000) * 4_000_000L + (y + 1000) * 2001 + (z + 1000);
    }

    /** Is the polygon inside one solid (not a or b), clear of its surface? */
    static boolean hidden(double[] poly, Solid a, Solid b, List<Solid> occluders, Map<Solid, List<Face>> cache) {
        for (Solid s : occluders) {
            if (s == a || s == b) continue;
            if (Geom.inConvex(poly, cache.computeIfAbsent(s, Solid::faces), -1e-6, null)) return true;
        }
        return false;
    }

    /** Same material and colour, and the same texture coordinates over the overlap: drawn the same, no visible fight. */
    static boolean looksSame(Face a, Face b, double[] poly) {
        if (a.argb() != b.argb() || !java.util.Objects.equals(a.material(), b.material())) return false;
        if (a.uv == null && b.uv == null) return true;
        if (a.uv == null || b.uv == null) return false;
        for (int i = 0; i < poly.length; i += 3) {
            double[] ua = Geom.uvAt(a, poly, i), ub = Geom.uvAt(b, poly, i);
            if (ua == null || ub == null || Math.abs(ua[0] - ub[0]) > 1e-4 || Math.abs(ua[1] - ub[1]) > 1e-4) return false;
        }
        return true;
    }

    public static List<Issue> relations(Model m) {
        List<Issue> out = new ArrayList<>();
        Map<Solid, Geom.Hull> hulls = new HashMap<>();
        java.util.function.Function<Solid, Geom.Hull> hull = s -> hulls.computeIfAbsent(s, k -> new Geom.Hull(k.faces()));
        for (Relation r : m.relations) {
            switch (r) {
                case Relation.Attach a -> {
                    double[] sa = Geom.separationAxis(hull.apply(a.a()), hull.apply(a.b()));
                    double sep = sa[0];
                    if (sep > EPS) out.add(new Issue("attach", a.a() + " floats " + fmt(sep) + " px clear of " + a.b()));
                    else if (-sep > a.maxSink() + EPS)
                        out.add(new Issue("attach", a.a() + " is sunk " + fmt(-sep) + " px into " + a.b() + " (at most " + fmt(a.maxSink()) + ")"));
                    else {
                        double[] axis = {sa[1], sa[2], sa[3]};
                        double share = Geom.joint(a.a().faces(), a.b().faces(), axis, EPS, true);
                        double[] c = Geom.contact(a.a().faces(), a.b().faces(), axis, EPS);
                        if (share < a.minShare() - 1e-9 || c[0] < a.minArea())
                            out.add(new Issue("attach", a.a() + " barely attached to " + a.b() + ": " + Math.round(100 * share) + " % contact ("
                                + fmt(c[0]) + " px^2 across the contact; needs " + Math.round(100 * a.minShare()) + " %"
                                + (a.minArea() > 0 ? " and " + fmt(a.minArea()) + " px^2" : "") + ")"));
                    }
                }
                case Relation.Disjoint d -> {
                    double sep = Geom.separation(hull.apply(d.a()), hull.apply(d.b()));
                    if (sep < -EPS) out.add(new Issue("disjoint", d.a() + " clips " + d.b() + " by " + fmt(-sep) + " px"));
                }
                case Relation.Within w -> {
                    double worst = 0;
                    for (Face f : w.outer().faces()) {
                        double d = f.plane();
                        for (Face g : w.inner().faces())
                            for (int i = 0; i < g.n; i++)
                                worst = Math.max(worst, f.nx * g.xyz[3 * i] + f.ny * g.xyz[3 * i + 1] + f.nz * g.xyz[3 * i + 2] - d);
                    }
                    if (worst > EPS) out.add(new Issue("within", w.inner() + " pokes " + fmt(worst) + " px out of " + w.outer()));
                }
                case Relation.Ratio q -> {
                    if (q.value() < q.min() - 1e-9 || q.value() > q.max() + 1e-9)
                        out.add(new Issue("proportion", q.what() + " is " + fmt(q.value()) + ", not in " + fmt(q.min()) + ".." + fmt(q.max())));
                }
            }
        }
        return out;
    }

    static String fmt(double v) {
        return String.format(java.util.Locale.ROOT, "%.3g", v);
    }
}
