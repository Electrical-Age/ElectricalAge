package mods.eln.node.voxel;

import org.erisia.cad.Face;
import org.erisia.cad.Model;
import org.erisia.cad.Solid;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Drawn cables are continuous: random small worlds (a floor, blocks to climb, old cables and pipes to cross), a cable
 * routed and laid across them as the kit lays it, every block drawn by VoxelGeometry. Where the route runs straight
 * through a voxel boundary, the drawn cable is cut by planes either side of it: both cuts must hold cable (no gap),
 * and their centres and extents must change no more than the run's own slope says (no jog, no step in size).
 * Every third scene is hops: the route across several old cables side by side. Laid cables are drawn from their
 * route's shape (CableShape), so any finding fails the test; the old drawing (from boxes, hung spans swept per piece)
 * had them at hung spans and where hangs met boxes. Bends are only checked as a whole (the drawn route in one piece).
 * Gradle: -PcableContinuity=FILE writes the report, -PcableContinuityReportOnly reports without failing,
 * -PcableContinuityScenes=N (default 60), -PcableContinuitySeeds=A,B only those scenes, -PcableContinuityPictures=DIR
 * draws the findings.
 */
public class CableContinuityTest {
    static final int SCENES = Integer.getInteger("cable.continuity.scenes", 60);
    /** Px: how far a cut's centre or extent may jump past the run's slope. */
    static final double JOG = 0.25, SIZE = 0.3;
    /** Px: the window round the route in y, in the cut's plane (wide enough for a hanging span's sag); across, the
     *  cable's width and 3. */
    static final double SAG = 10;
    /** No cable near the steps either side: a hung span drawn as its chord, off the routed path (not a finding). */
    static final String OFF = "off";

    record Finding(int seed, String scene, String what, long[] at) {
        @Override
        public String toString() {
            return String.format("seed %d (%s): %s at %d %d %d", seed, scene, what, at[0], at[1], at[2]);
        }
    }

    @Test
    void drawnCablesAreContinuous() throws Exception {
        List<Finding> found = new ArrayList<>();
        int routed = 0, cuts = 0, off = 0, hungCuts = 0;
        long t0 = System.nanoTime();
        List<String> errors = new ArrayList<>();
        String only = System.getProperty("cable.continuity.seeds");
        int[] seeds = seeds(SCENES);
        for (int seed : seeds) {
            if (only != null && !java.util.Arrays.asList(only.split(",")).contains(Integer.toString(seed))) continue;
            Object[] sc = scene(seed);
            Object[] l = laid(sc);
            if (l.length < 4) {
                if (errors.size() < 10) errors.add(seed + ": " + l[1]);
                continue;
            }
            routed++;
            @SuppressWarnings("unchecked") List<CableRouter.Step> steps = (List<CableRouter.Step>) l[2];
            @SuppressWarnings("unchecked") List<CablePart> cps = (List<CablePart>) l[3];
            List<double[]> boxes = new ArrayList<>();
            List<double[]> faces = drawn((RestPreviewTest.World) l[0], cps, boxes);
            int bodies = bodies(boxes);
            if (bodies != 1) found.add(new Finding(seed, (String) sc[5], "drawn in " + bodies + " pieces apart", ((long[]) sc[2]).clone()));
            String name = (String) sc[5];
            CablePart.Tier ti = CablePlacer.tierOf((int) sc[1], spec(sc));
            int width = ti.width(), margin = Math.max(width / 2, ti.height()) + 2, reach = width + 3;
            List<CableHang.Hang> hangs = hangs(sc, steps);
            List<CableShape.Seg> segs = CableShape.segments(steps, 1, 1);
            for (String bad : sections(sc, steps, hangs, faces)) found.add(new Finding(seed, name, bad, ((long[]) sc[2]).clone()));
            double arc = 0;
            for (int i = 1; i < steps.size(); i++) {
                CableRouter.Step a = steps.get(i - 1), b = steps.get(i);
                int k = axis(a, b);
                if (k < 0) continue;
                long len = Math.abs(c(b, k) - c(a, k)), dir = Long.signum(c(b, k) - c(a, k));
                double from = arc;
                arc += len;
                // (every boundary in the segment holds cable either side; jogs and size steps only clear of the bends
                // at its ends, where the other leg would be in the cuts)
                // (not the boundaries at a vertex: the route's ends, or a bend whose knee turns before the cut)
                for (long t = 1; t + 1 < len; t++) {
                    // (a span hung round a corner cuts it: it needn't cross the planes across the route's own runs. The
                    // drawn cable is cut across the span itself instead: sections)
                    if (roundCorner(hangs, segs, from + t, 1)) {
                        hungCuts++;
                        continue;
                    }
                    long[] p = {a.x(), a.y(), a.z()};
                    p[k] += dir * t;
                    long[] q = p.clone();
                    q[k] += dir;
                    cuts++;
                    String bad = seam(faces, p, q, k, t >= margin && t + margin < len && !roundCorner(hangs, segs, from + t, margin), reach);
                    if (bad == OFF) off++;
                    else if (bad != null) found.add(new Finding(seed, name, bad, q));
                }
        }
            }
        pictures(found);
        StringBuilder rep = new StringBuilder(String.format("%d scenes, %d routed, %d cuts (%d off the route's steps: hung chords; %d more in spans hung round a corner), %d findings%n",
            seeds.length, routed, cuts, off, hungCuts, found.size()));
        rep.append(String.format("%.0f s%n", (System.nanoTime() - t0) / 1e9));
        for (String e : errors) rep.append("unrouted ").append(e).append('\n');
        for (Finding f : found) rep.append(f).append('\n');
        String out = System.getProperty("cable.continuity");
        if (out != null) Files.writeString(Path.of(out), rep);
        if (!Boolean.getBoolean("cable.continuity.reportOnly"))
            org.junit.jupiter.api.Assertions.assertTrue(found.isEmpty(), rep.substring(0, Math.min(rep.length(), 4000)));
    }

    /** The scene's hung spans, as laid (from the scene as it was before the lay). */
    static List<CableHang.Hang> hangs(Object[] sc, List<CableRouter.Step> steps) {
        boolean was = Rests.enabled;
        Rests.enabled = (boolean) sc[4];
        try {
            return CableHang.hangs(((RestPreviewTest.World) sc[0]).copy(), RouteKind.cable((int) sc[1], spec(sc)), steps);
        } finally {
            Rests.enabled = was;
        }
    }

    /** Does arc s lie in a hung span with a corner of the route in it, or within near of one? */
    static boolean roundCorner(List<CableHang.Hang> hangs, List<CableShape.Seg> segs, double s, double near) {
        for (CableHang.Hang h : hangs)
            if (s > h.from() - near && s < h.to() + near)
                for (int i = 1; i < segs.size(); i++) if (segs.get(i).s0() > h.from() - 1e-6 && segs.get(i).s0() < h.to() + 1e-6) return true;
        return false;
    }

    /**
     * The drawn cable cut square across each hung span, a hair either side of each point of its curve: both cuts hold the
     * whole cross-section, where the span is and turned as it is, each of its four sides drawn all along. What is wrong
     * (the first two of a span). It can't see the last ENDS voxels at either end (the joints there are mitred, not
     * square: shapesHoldTogether checks their rings), a step under JOG or a gap in a side under
     * twice that (what a hard bend's lean comes to), a caved-in side, or a face too many inside.
     */
    static List<String> sections(Object[] sc, List<CableRouter.Step> steps, List<CableHang.Hang> hangs, List<double[]> faces) {
        List<String> bad = new ArrayList<>();
        CablePart.Tier t = CablePlacer.tierOf((int) sc[1], spec(sc));
        CableShape.Shape shape = CableShape.of(steps, t.width(), t.height(), hangs, (RestPreviewTest.World) sc[0]);
        double w = t.width() / 2.0, h = t.height() / 2.0;
        for (CableHang.Hang hg : hangs) {
            int n = 0;
            for (CableShape.Ring r : shape.rings()) {
                if (r.kind() != CableShape.SMOOTH || r.s() < hg.from() + ENDS || r.s() > hg.to() - ENDS) continue;
                double[] dir = CableShape.ringDir(r);
                for (double off : new double[]{-0.05, 0.05}) {
                    double[] at = VoxelGeometry.axpy(r.c(), dir, off), lo = {9, 9}, hi = {-9, -9};
                    List<double[]> cuts = new ArrayList<>();   // (each face's cut, u0 v0 u1 v1)
                    for (double[] q : faces) {
                        int m = (int) q[0];
                        double[] first = null;
                        for (int i = 0; i < m; i++) {
                            int j = (i + 1) % m;
                            double[] a = {q[1 + 3 * i] - at[0], q[2 + 3 * i] - at[1], q[3 + 3 * i] - at[2]}, b = {q[1 + 3 * j] - at[0], q[2 + 3 * j] - at[1], q[3 + 3 * j] - at[2]};
                            double pa = VoxelGeometry.dot(a, dir), pb = VoxelGeometry.dot(b, dir);
                            if ((pa < 0) == (pb < 0)) continue;
                            double[] x = VoxelGeometry.lerp(a, b, pa / (pa - pb));
                            double[] uv = {VoxelGeometry.dot(x, r.b()), VoxelGeometry.dot(x, r.n())};
                            if (first == null) first = uv;
                            else cuts.add(new double[]{first[0], first[1], uv[0], uv[1]});
                            // (past it: another leg of the route, or the bend's far side, its middle hardly further off)
                            if (Math.abs(uv[0]) > w + JOG || Math.abs(uv[1]) > h + JOG) continue;
                            for (int c = 0; c < 2; c++) {
                                lo[c] = Math.min(lo[c], uv[c]);
                                hi[c] = Math.max(hi[c], uv[c]);
                            }
                        }
                    }
                    double miss = Math.max(Math.max(Math.abs(lo[0] + w), Math.abs(hi[0] - w)), Math.max(Math.abs(lo[1] + h), Math.abs(hi[1] - h)));
                    if (miss > JOG && n++ < 2)
                        bad.add(String.format("hung span's section off by %.2f px at %s [%.2f,%.2f..%.2f,%.2f]", miss, CableShapeTest.p(r.c()), lo[0], lo[1], hi[0], hi[1]));
                    for (int e = 0; e < 4 && miss <= JOG; e++) {
                        double open = open(cuts, e / 2, (e % 2 == 0 ? -1 : 1) * (e < 2 ? w : h), e < 2 ? h : w);
                        if (open > 2 * JOG && n++ < 2)
                            bad.add(String.format("hung span's %s side open over %.2f px at %s", e == 0 ? "-b" : e == 1 ? "+b" : e == 2 ? "under" : "top", open, CableShapeTest.p(r.c())));
                    }
                }
            }
        }
        return bad;
    }

    /** The voxels at a hung span's ends that sections can't look at. */
    static final double ENDS = 0.3;

    /** How much of a section's side (at at on axis, half long either way along the other) no cut lies on (a hard bend's
     *  sides lean a little off it a hair from the ring). */
    private static double open(List<double[]> cuts, int axis, double at, double half) {
        List<double[]> on = new ArrayList<>();
        for (double[] c : cuts)
            if (Math.abs(c[axis] - at) < 2 * JOG && Math.abs(c[2 + axis] - at) < 2 * JOG) on.add(new double[]{Math.min(c[1 - axis], c[3 - axis]), Math.max(c[1 - axis], c[3 - axis])});
        on.sort(java.util.Comparator.comparingDouble(q -> q[0]));
        double reach = -half, open = 0;
        for (double[] q : on) {
            if (q[1] < -half || q[0] > half) continue;   // (another leg of the route)
            open += Math.max(0, q[0] - reach);
            reach = Math.max(reach, q[1]);
        }
        return open + Math.max(0, half - reach);
    }

    /** -Dcable.continuity.pictures=DIR: each finding's scene drawn close round it, from two sides (the first 24). */
    static void pictures(List<Finding> found) throws Exception {
        String dir = System.getProperty("cable.continuity.pictures");
        if (dir == null || found.isEmpty()) return;
        List<String> rows = new ArrayList<>();
        List<List<org.erisia.cad.preview.Raster>> pics = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Finding f : found) {
            if (rows.size() >= 24 || !seen.add(f.seed() + "/" + f.at()[0] / 8 + "/" + f.at()[1] / 8 + "/" + f.at()[2] / 8)) continue;
            Object[] sc = scene(f.seed());
            Object[] l = laid(sc);
            long[] a = f.at();
            double[] fit = {a[0] - 10, a[1] - 6, a[2] - 10, a[0] + 10, a[1] + 10, a[2] + 10};
            CableLookPreviewTest.Scene s = RestPreviewTest.scene((RestPreviewTest.World) l[0], fit);
            rows.add(f.toString().replaceAll(" \\[cuts.*\\]", ""));
            pics.add(List.of(CableLookPreviewTest.pic(s, 35, 30, 420), CableLookPreviewTest.pic(s, 215, 30, 420), CableLookPreviewTest.pic(s, 125, 60, 420)));
        }
        CableLookPreviewTest.sheet(Path.of(dir, "continuity.png"), "Cable continuity findings", new String[]{"south-west", "north-east", "from above"}, rows, pics);
    }

    /** The axis a route segment from a to b runs along, or -1 (no move, or more than one axis). */
    static int axis(CableRouter.Step a, CableRouter.Step b) {
        long dx = b.x() - a.x(), dy = b.y() - a.y(), dz = b.z() - a.z();
        int n = (dx != 0 ? 1 : 0) + (dy != 0 ? 1 : 0) + (dz != 0 ? 1 : 0);
        if (n != 1) return -1;
        return dx != 0 ? 0 : dy != 0 ? 1 : 2;
    }

    static long c(CableRouter.Step s, int k) {
        return k == 0 ? s.x() : k == 1 ? s.y() : s.z();
    }

    /** The new cable's drawn faces in world px (n, then n xyz), from each block's model: the solids of the laid pieces;
     *  each solid's bounds into boxes. */
    static List<double[]> drawn(RestPreviewTest.World w, List<CablePart> cps, List<double[]> boxes) {
        Set<Object> mine = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        mine.addAll(cps);
        List<double[]> out = new ArrayList<>();
        for (Map.Entry<List<Long>, List<VoxelPart>> e : w.blocks.entrySet()) {
            if (e.getValue().stream().noneMatch(mine::contains)) continue;
            long ox = e.getKey().get(0) * 16, oy = e.getKey().get(1) * 16, oz = e.getKey().get(2) * 16;
            Model m = VoxelGeometry.model(e.getValue(), null);
            for (Solid s : m.solids) {
                if (s.ghost || !mine.contains(s.body) || s.name == null || !s.name.startsWith("cable") || s.name.startsWith("cable joint")) continue;
                double[] bb = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
                for (Face f : s.faces()) {
                    for (int i = 0; i < f.n; i++)
                        for (int c = 0; c < 3; c++) {
                            double x = f.xyz[3 * i + c] + (c == 0 ? ox : c == 1 ? oy : oz);
                            bb[c] = Math.min(bb[c], x);
                            bb[c + 3] = Math.max(bb[c + 3], x);
                        }
                    double[] q = new double[1 + 3 * f.n];
                    q[0] = f.n;
                    for (int i = 0; i < f.n; i++) {
                        q[1 + 3 * i] = f.xyz[3 * i] + ox;
                        q[2 + 3 * i] = f.xyz[3 * i + 1] + oy;
                        q[3 + 3 * i] = f.xyz[3 * i + 2] + oz;
                    }
                    out.add(q);
                }
                if (bb[0] <= bb[3]) boxes.add(bb);
            }
        }
        return out;
    }

    /** How many apart groups the solids' bounds make (touching within 0.02 px): 1 for a cable drawn in one piece. A
     *  coarse test (bounds, not surfaces), but a missing or shifted piece leaves a group apart. */
    static int bodies(List<double[]> boxes) {
        int n = boxes.size();
        int[] parent = new int[n];
        for (int i = 0; i < n; i++) parent[i] = i;
        for (int i = 0; i < n; i++)
            for (int j = i + 1; j < n; j++) {
                double[] a = boxes.get(i), b = boxes.get(j);
                boolean touch = true;
                for (int c = 0; c < 3; c++) touch &= a[c] <= b[c + 3] + 0.02 && b[c] <= a[c + 3] + 0.02;
                if (touch) parent[find(parent, i)] = find(parent, j);
            }
        int groups = 0;
        for (int i = 0; i < n; i++) if (find(parent, i) == i) groups++;
        return groups;
    }

    static int find(int[] parent, int i) {
        while (parent[i] != i) i = parent[i] = parent[parent[i]];
        return i;
    }

    /** Cuts at -0.75, -0.25, +0.25, +0.75 px from the boundary between voxels p and q (neighbours along k): null, or
     *  what is wrong. */
    static String seam(List<double[]> faces, long[] p, long[] q, int k, boolean shape, int reach) {
        double sign = q[k] - p[k];
        double plane = Math.max(p[k], q[k]);   // (voxel v spans v..v+1: the boundary is the larger index)
        int u = (k + 1) % 3, v = (k + 2) % 3;
        double cu = p[u] + 0.5, cv = p[v] + 0.5;
        double[][] cut = new double[4][];
        double[] off = {-0.75, -0.25, 0.25, 0.75};
        for (int i = 0; i < 4; i++) cut[i] = cut(faces, k, plane + sign * off[i], u, v, cu, cv, u == 1 ? SAG : reach, v == 1 ? SAG : reach);
        if (cut[1] == null && cut[2] == null) return OFF;
        if (cut[1] == null || cut[2] == null) return "gap" + cuts(cut, u, v);
        if (!shape) return null;
        for (int ax = 0; ax < 2; ax++) {
            String axn = "xyz".charAt(ax == 0 ? u : v) + "";
            double jog = jump(cut, ax, true), size = jump(cut, ax, false);
            if (jog > JOG) return String.format("jog %.2f px in %s", jog, axn) + cuts(cut, u, v);
            if (size > SIZE) return String.format("size step %.2f px in %s", size, axn) + cuts(cut, u, v);
        }
        return null;
    }

    /** The cuts' bounds, for the report. */
    static String cuts(double[][] cut, int u, int v) {
        StringBuilder b = new StringBuilder(" [cuts " + "xyz".charAt(u) + "xyz".charAt(v) + ":");
        for (double[] c : cut) b.append(c == null ? " -" : String.format(" %.2f,%.2f..%.2f,%.2f", c[0], c[1], c[2], c[3]));
        return b.append(']').toString();
    }

    /** How far the middle step of the cuts' centre (or extent) along ax departs from its neighbours' mean. */
    static double jump(double[][] cut, int ax, boolean centre) {
        double[] m = new double[4];
        for (int i = 0; i < 4; i++)
            if (cut[i] != null) m[i] = centre ? (cut[i][ax] + cut[i][ax + 2]) / 2 : cut[i][ax + 2] - cut[i][ax];
        double mid = m[2] - m[1];
        if (cut[0] == null || cut[3] == null) return Math.abs(mid);
        return Math.abs(mid - ((m[1] - m[0]) + (m[3] - m[2])) / 2);
    }

    /**
     * The bounds {u0 v0 u1 v1} of the cable where the faces cross the plane x[k] = at, within (wu, wv) of (cu, cv): of
     * the touching pieces of the cut nearest (cu, cv), so another leg of the route alongside is not counted; null if
     * none.
     */
    static double[] cut(List<double[]> faces, int k, double at, int u, int v, double cu, double cv, double wu, double wv) {
        List<double[]> segs = new ArrayList<>();
        for (double[] q : faces) {
            int n = (int) q[0];
            double[] r = {Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
            boolean any = false;
            for (int i = 0; i < n; i++) {
                int j = (i + 1) % n;
                double pa = q[1 + 3 * i + k] - at, pb = q[1 + 3 * j + k] - at;
                if ((pa < 0) == (pb < 0)) continue;
                double t = pa / (pa - pb);
                double pu = q[1 + 3 * i + u] + t * (q[1 + 3 * j + u] - q[1 + 3 * i + u]);
                double pv = q[1 + 3 * i + v] + t * (q[1 + 3 * j + v] - q[1 + 3 * i + v]);
                if (Math.abs(pu - cu) > wu || Math.abs(pv - cv) > wv) continue;
                r[0] = Math.min(r[0], pu);
                r[1] = Math.min(r[1], pv);
                r[2] = Math.max(r[2], pu);
                r[3] = Math.max(r[3], pv);
                any = true;
            }
            if (any) segs.add(r);
        }
        if (segs.isEmpty()) return null;
        // (touching pieces: bounds within 0.05 px, merged until none touch)
        List<double[]> groups = new ArrayList<>();
        for (double[] sg : segs) {
            double[] g = sg.clone();
            boolean merged = true;
            while (merged) {
                merged = false;
                for (int i = 0; i < groups.size(); i++) {
                    double[] o = groups.get(i);
                    if (o[0] <= g[2] + 0.05 && g[0] <= o[2] + 0.05 && o[1] <= g[3] + 0.05 && g[1] <= o[3] + 0.05) {
                        g = new double[]{Math.min(g[0], o[0]), Math.min(g[1], o[1]), Math.max(g[2], o[2]), Math.max(g[3], o[3])};
                        groups.remove(i);
                        merged = true;
                        break;
                    }
                }
            }
            groups.add(g);
        }
        double[] best = null;
        double bd = Double.MAX_VALUE;
        for (double[] g : groups) {
            double du = Math.max(0, Math.max(g[0] - cu, cu - g[2])), dv = Math.max(0, Math.max(g[1] - cv, cv - g[3]));
            double d = du * du + dv * dv;
            if (d < bd) {
                bd = d;
                best = g;
            }
        }
        return best;
    }

    /**
     * A random scene: blocks x 0..7, z 0..7 on a floor at y -1; some solid blocks (one or two high), old cables and
     * pipes along block rows; two ends on the floor or on a block's top. {world, tier, a, b, rests, description}.
     */
    static Object[] scene(int seed) {
        if (seed >= ROOM) return room(seed);
        Random rnd = new Random(seed * 7919L + 17);
        RestPreviewTest.World w = new RestPreviewTest.World();
        RestPreviewTest.floor(w, -1, 8, -1, 8);
        StringBuilder d = new StringBuilder();
        if (seed % 3 == 2) return hops(w, rnd, d);
        int n = rnd.nextInt(6);
        for (int i = 0; i < n; i++) {
            int x = rnd.nextInt(8), z = rnd.nextInt(8);
            switch (rnd.nextInt(4)) {
                case 0 -> {
                    w.solid.add(RestPreviewTest.World.key(x, 0, z));
                    if (rnd.nextBoolean()) w.solid.add(RestPreviewTest.World.key(x, 1, z));
                    d.append("block ");
                }
                case 1 -> {
                    int t = rnd.nextInt(5);
                    boolean alongX = rnd.nextBoolean();
                    for (int s = 0; s < 8; s++) {
                        int bx = alongX ? s : x, bz = alongX ? z : s;
                        if (w.solid.contains(RestPreviewTest.World.key(bx, 0, bz))) continue;
                        w.at(bx, 0, bz).add(new CablePart(t, null, 0, alongX ? new int[]{0, 0, 8, 16, 0, 8} : new int[]{8, 0, 0, 8, 0, 16}));
                    }
                    d.append("cable ");
                }
                case 2 -> {
                    int t = rnd.nextInt(3), y = 2 + rnd.nextInt(3) * 2;
                    boolean alongX = rnd.nextBoolean();
                    for (int s = 0; s < 8; s++) {
                        int bx = alongX ? s : x, bz = alongX ? z : s;
                        if (w.solid.contains(RestPreviewTest.World.key(bx, 0, bz))) continue;
                        w.at(bx, 0, bz).add(new PipePart(t, alongX ? new int[]{0, y, 8, 16, y, 8} : new int[]{8, y, 0, 8, y, 16}));
                    }
                    d.append("pipe ");
                }
                default -> {
                    // (a ledge: a row of blocks one high)
                    boolean alongX = rnd.nextBoolean();
                    int from = rnd.nextInt(5), len = 2 + rnd.nextInt(3);
                    for (int s = from; s < Math.min(8, from + len); s++) w.solid.add(RestPreviewTest.World.key(alongX ? s : x, 0, alongX ? z : s));
                    d.append("ledge ");
                }
            }
        }
        long[] a = end(w, rnd), b = end(w, rnd);
        int tier = rnd.nextInt(5);
        boolean rests = rnd.nextBoolean();
        d.append(CablePart.TIERS[tier].name()).append(rests ? ", rests" : "");
        return new Object[]{w, tier, a, b, rests, d.toString().trim()};
    }

    /**
     * Hops: two to six old cables along x (mixed tiers, anywhere across their block, some side by side in one block, some
     * on a ledge), the route across them from one side to the other.
     */
    static Object[] hops(RestPreviewTest.World w, Random rnd, StringBuilder d) {
        int n = 2 + rnd.nextInt(5);
        java.util.Set<Integer> used = new java.util.HashSet<>();
        for (int i = 0; i < n; i++) {
            int t = rnd.nextInt(5), bz = 1 + rnd.nextInt(6), off = 2 + 2 * rnd.nextInt(7);
            int lo = (off - CablePlacer.tierOf(t, null).width() / 2) - 1, hi = off + CablePlacer.tierOf(t, null).width() / 2 + 1;
            boolean clash = false;
            for (int z = lo; z <= hi; z++) clash |= used.contains(bz * 16 + z);
            if (clash) continue;
            for (int z = lo; z <= hi; z++) used.add(bz * 16 + z);
            int by = 0;
            if (rnd.nextInt(4) == 0) {
                // (on a ledge: the row of blocks under it)
                if (used.contains(-1000 - bz)) continue;
                for (int x = 0; x < 8; x++) w.solid.add(RestPreviewTest.World.key(x, 0, bz));
                used.add(-1000 - bz);
                by = 1;
            }
            for (int x = 0; x < 8; x++) w.at(x, by, bz).add(new CablePart(t, null, 0, new int[]{0, 0, off, 16, 0, off}));
            d.append(CablePart.TIERS[t].name().replace(" Cable", "")).append(by > 0 ? " on a ledge" : "").append(" at ").append(bz).append('/').append(off).append(", ");
        }
        // (ledge rows hold cables only on top: drop parts left inside a solid block)
        w.blocks.keySet().removeIf(w.solid::contains);
        int x0 = rnd.nextInt(8), x1 = rnd.nextInt(8);
        long[] a = {x0 * 16L + 2 + 2 * rnd.nextInt(6), 0, 2 + 2 * rnd.nextInt(6)};
        long[] b = {x1 * 16L + 2 + 2 * rnd.nextInt(6), 0, 7 * 16L + 2 + 2 * rnd.nextInt(6)};
        int tier = rnd.nextInt(5);
        boolean rests = rnd.nextBoolean();
        d.append("hops; ").append(CablePart.TIERS[tier].name()).append(rests ? ", rests" : "");
        return new Object[]{w, tier, a, b, rests, d.toString()};
    }

    /** The first room's seed (room). */
    static final int ROOM = 1000, ROOMS = Integer.getInteger("cable.rooms", 120);

    /** Rooms past the first ROOMS that found a fault once: a route's end off its wall half a voxel (1146), a hung span
     *  through a block's corner (1439, 1712, 2189, 2513), a cut on a knee's turn (1909), pieces parting a hair off a ring (2069,
     *  2419). One the checker was wrong about (282), and spans that hang only as the landing may dip a little
     *  (1152, 1240, 2838) or from past a corner (1197, 1412, 1753, 2941). Corners marked
     *  outer whose wall is missing, drawn round an edge that isn't there (10972, 12613, 16226, 22189). */
    static final int[] FOUND = {282, 1146, 1152, 1197, 1240, 1412, 1439, 1712, 1753, 1909, 2069, 2189, 2419, 2513, 2838, 2941, 10972, 12613, 16226, 22189};

    /** The scenes the drawing tests run: the first n of scene, the rooms, and those that found a fault. */
    static int[] seeds(int n) {
        return java.util.stream.Stream.of(java.util.stream.IntStream.range(0, n), java.util.stream.IntStream.range(ROOM, ROOM + ROOMS), java.util.stream.IntStream.of(FOUND))
            .flatMapToInt(q -> q).distinct().toArray();
    }

    /** The scene laid as the kit lays it (RestPreviewTest.laid). */
    static Object[] laid(Object[] sc) {
        return RestPreviewTest.laid((RestPreviewTest.World) sc[0], (int) sc[1], spec(sc), (long[]) sc[2], (long[]) sc[3], (boolean) sc[4], 1500);
    }

    /** A scene's cable spec (null: its tier's preset). */
    static CableSpec spec(Object[] sc) {
        return sc.length > 6 ? (CableSpec) sc[6] : null;
    }

    /**
     * A room 5 x 3 x 5 blocks inside: walls, a floor with holes and a ceiling, blocks standing or hanging in it, old
     * cables along any face and pipes through the air; two ends on any faces (floor, ceiling, wall, a block's side). Every
     * cable tier (thermal, field bus and 1 kV too), a power cable of any cross-section (its width and height follow).
     * As scene, and the spec.
     */
    static Object[] room(int seed) {
        Random rnd = new Random(seed * 6151L + 5);
        RestPreviewTest.World w = new RestPreviewTest.World();
        StringBuilder d = new StringBuilder("room ");
        for (int x = -1; x <= 5; x++)
            for (int y = -1; y <= 3; y++)
                for (int z = -1; z <= 5; z++) {
                    boolean shell = x < 0 || x > 4 || y < 0 || y > 2 || z < 0 || z > 4;
                    if (shell ? y >= 0 || rnd.nextInt(4) > 0 : rnd.nextInt(14) == 0) w.solid.add(RestPreviewTest.World.key(x, y, z));
                }
        for (int i = rnd.nextInt(5); i > 0; i--) {
            // (an old cable along a face, or a pipe, right through the room; its blocks' parts kept clear of what is there)
            int along = rnd.nextInt(3), t = rnd.nextInt(CablePart.TIERS.length), n = (along + 1 + rnd.nextInt(2)) % 3, side = rnd.nextInt(2);
            boolean pipe = rnd.nextInt(3) == 0;
            int[] cell = {rnd.nextInt(5), rnd.nextInt(3), rnd.nextInt(5)}, size = {5, 3, 5};
            int off = 4 + 2 * rnd.nextInt(5);
            for (cell[along] = 0; cell[along] < size[along]; cell[along]++) {
                if (w.solid.contains(RestPreviewTest.World.key(cell[0], cell[1], cell[2]))) continue;
                int[] pts = new int[6];
                pts[3 + along] = 16;
                pts[n] = pts[3 + n] = pipe ? 8 : 16 * side;
                pts[3 - n - along] = pts[6 - n - along] = off;
                VoxelPart part = pipe ? new PipePart(t % 3, pts) : new CablePart(t, null, 2 * (n == 1 ? 0 : n == 2 ? 1 : 2) + side, pts);
                List<VoxelPart> there = w.at(cell[0], cell[1], cell[2]);
                java.util.BitSet u = w.used(there, false), v = w.used(List.of(part), false);
                if (!u.intersects(v)) there.add(part);
            }
            d.append(pipe ? "pipe " : "cable ");
        }
        w.blocks.values().removeIf(List::isEmpty);
        long[] a = faceEnd(w, rnd), b = faceEnd(w, rnd);
        int tier = rnd.nextInt(CablePart.TIERS.length);
        CableSpec spec = CableSpec.power(tier) && rnd.nextInt(3) > 0 ? new CableSpec(rnd.nextInt(CableSpec.MM2.length), rnd.nextInt(16)).forTier(tier) : null;
        boolean rests = rnd.nextInt(4) > 0;
        CablePart.Tier ti = CablePlacer.tierOf(tier, spec);
        d.append("faces ").append(a[3]).append(" to ").append(b[3]).append(", ").append(ti.name()).append(' ').append(ti.width()).append('x').append(ti.height()).append(rests ? ", rests" : "");
        return new Object[]{w, tier, a, b, rests, d.toString(), spec};
    }

    /** A random end in a room: an even point on any face of a solid block that a free one lies against, {x, y, z, face}. */
    static long[] faceEnd(RestPreviewTest.World w, Random rnd) {
        while (true) {
            long[] c = {rnd.nextInt(5), rnd.nextInt(3), rnd.nextInt(5)};
            int f = rnd.nextInt(6), n = CableRouter.axis(f);
            int[] dv = CableRouter.DV[f];
            if (w.solid.contains(RestPreviewTest.World.key(c[0], c[1], c[2])) || !w.solid.contains(RestPreviewTest.World.key(c[0] + dv[0], c[1] + dv[1], c[2] + dv[2]))) continue;
            long[] e = {c[0] * 16 + 2 + 2 * rnd.nextInt(6), c[1] * 16 + 2 + 2 * rnd.nextInt(6), c[2] * 16 + 2 + 2 * rnd.nextInt(6), f};
            e[n] = c[n] * 16 + (f % 2 == 0 ? 0 : 16);
            return e;
        }
    }

    /** A random end: an even point on the floor, or on top of a solid block, lying on -y. */
    static long[] end(RestPreviewTest.World w, Random rnd) {
        int x = rnd.nextInt(8), z = rnd.nextInt(8), y = 0;
        while (w.solid.contains(RestPreviewTest.World.key(x, y, z))) y++;
        // (even voxels, as the kit's clicks: RoutePreviewDriver snaps them)
        return new long[]{x * 16L + 2 + 2 * rnd.nextInt(6), y * 16L, z * 16L + 2 + 2 * rnd.nextInt(6)};
    }
}
