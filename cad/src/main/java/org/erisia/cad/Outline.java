package org.erisia.cad;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * A device's outline (its selection boxes) from its drawn solids, block by block (Baughn chose this, option B, over
 * boxes from a voxel cover of the model's triangles: exact edges, few big boxes, independent of faces and culling).
 * Pure; px, the model's frame.
 * <ol>
 * <li>Candidates: each drawn solid's tight bounding box, cut to the block (a slanted or round solid cut by the block's
 *     side: its cut box, tightened to the samples it fills).</li>
 * <li>Merge: the pair whose union box adds the least empty space is merged, while that box stays filled by solid to at
 *     least {@link Settings#fill} (fill: the share of a box's samples, every {@link #STEP} px, inside some solid), and
 *     again; a box wholly inside another is absorbed.</li>
 * <li>Keep the {@link Settings#max} largest by volume (not a cap: big pieces dropped by it come back below).</li>
 * <li>Islands: kept boxes are grouped by gaps up to {@link Settings#gap}; the group with the most volume stays, another
 *     only if its volume is over {@link Settings#minIsland} of the largest box. A dropped box within the gap of a kept
 *     box joins (is merged into) the nearest kept box that grows by at most the gap on each side for it (a bolt, a knob); any
 *     other is dropped unless it is over minIsland itself: then it stays a box of its own, past max (dropped, a
 *     compact turbine's whole side went unselectable).</li>
 * </ol>
 */
public final class Outline {
    private Outline() {
    }

    /** The sample spacing (px) for fills, and the samples a block has along each axis. */
    public static final double STEP = 0.25;
    public static final int N = 64;
    /** A block counts as part of the model if its solids hold more than this (px^3) of sample centres: a flange sunk
     *  a hair into a neighbouring block makes none. */
    public static final double MIN_BLOCK = 1;
    /** A solid filling less than this share of its own box makes no box (a flare stack's slanted guy wires: 0.1 %). */
    public static final double MIN_OWN_FILL = 0.05;

    /**
     * fill: the least share of a merged box inside solids; max: the boxes kept; gap (px): how close a box must be to a
     * kept one to join it; minIsland: the share of the largest box's volume over which a far box stays on its own.
     */
    public record Settings(double fill, int max, double gap, double minIsland) {
        /** The game's (Baughn chose these from the previews). */
        public static final Settings DEFAULT = new Settings(0.6, 8, 2, 0.03);

        @Override
        public String toString() {
            return "fill " + fill + ", N " + max + ", gap " + gap + ", island " + minIsland;
        }
    }

    /** The blocks ({bx, by, bz}, block units from the model's corner block) the drawn solids fill more than MIN_BLOCK of. */
    public static List<int[]> blocks(List<? extends Solid> solids) {
        List<Solid> drawn = drawn(solids);
        List<int[]> out = new ArrayList<>();
        if (drawn.isEmpty()) return out;
        List<Face> all = new ArrayList<>();
        for (Solid s : drawn) all.addAll(s.faces());
        double[] b = Checker.bounds(all);
        int[] lo = new int[3], hi = new int[3];
        for (int k = 0; k < 3; k++) {
            lo[k] = (int) Math.floor(b[k] / 16 + 1e-9);
            hi[k] = (int) Math.ceil(b[k + 3] / 16 - 1e-9) - 1;
        }
        for (int x = lo[0]; x <= hi[0]; x++)
            for (int y = lo[1]; y <= hi[1]; y++)
                for (int z = lo[2]; z <= hi[2]; z++)
                    if (new Block(drawn, x, y, z).sampled > MIN_BLOCK) out.add(new int[]{x, y, z});
        return out;
    }

    /** The outline boxes (x0 y0 z0 x1 y1 z1 px, model frame) of the solids in one block. */
    public static List<double[]> boxes(List<? extends Solid> solids, int bx, int by, int bz, Settings s) {
        return boxes(new Block(drawn(solids), bx, by, bz), s);
    }

    static List<Solid> drawn(List<? extends Solid> solids) {
        List<Solid> out = new ArrayList<>();
        for (Solid s : solids) if (!s.ghost) out.add(s);
        return out;
    }

    /** The outline boxes of a block's solids (see the class comment). */
    public static List<double[]> boxes(Block b, Settings s) {
        List<double[]> boxes = absorbed(new ArrayList<>(b.candidates));
        merge(b, boxes, s.fill);
        boxes.sort(Comparator.comparingDouble(Outline::volume).reversed());
        List<double[]> kept = new ArrayList<>(boxes.subList(0, Math.min(s.max, boxes.size())));
        List<double[]> dropped = new ArrayList<>(boxes.subList(kept.size(), boxes.size()));
        if (kept.isEmpty()) return kept;
        double minVol = s.minIsland * volume(kept.get(0));
        kept = mainland(kept, s.gap, minVol);
        List<double[]> before = new ArrayList<>(kept), islands = new ArrayList<>();
        for (double[] d : dropped) {
            // (it joins the nearest kept box it fits, grown by the gap, as that box was before any joined: joined
            // unbounded, a pipe dragged the body's box out along it, and joins chained into one block-sized box)
            int join = -1;
            double best = Double.MAX_VALUE, far = Double.MAX_VALUE;
            for (int i = 0; i < before.size(); i++) {
                double g = distance(d, before.get(i));
                far = Math.min(far, g);
                if (g <= s.gap && g < best && inside(d, grown(before.get(i), s.gap))) {
                    best = g;
                    join = i;
                }
            }
            if (join >= 0) kept.set(join, union(kept.get(join), d));
            else if (volume(d) > minVol) islands.add(d);
        }
        kept.addAll(islands);
        return absorbed(kept);
    }

    /** The groups of boxes linked by gaps up to gap: the one with the most volume, and any other over minVol. */
    static List<double[]> mainland(List<double[]> kept, double gap, double minVol) {
        int n = kept.size();
        int[] c = new int[n];
        for (int i = 0; i < n; i++) c[i] = i;
        for (int i = 0; i < n; i++)
            for (int j = i + 1; j < n; j++)
                if (distance(kept.get(i), kept.get(j)) <= gap) Checker.union(c, i, j);
        double[] vol = new double[n];
        for (int i = 0; i < n; i++) vol[Checker.find(c, i)] += volume(kept.get(i));
        int main = 0;
        for (int i = 0; i < n; i++) if (vol[i] > vol[main]) main = i;
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            int r = Checker.find(c, i);
            if (r == main || vol[r] > minVol) out.add(kept.get(i));
        }
        return out;
    }

    /** Merges pairs, the least empty space added first, while the merged box's fill stays at least fill. */
    static void merge(Block b, List<double[]> boxes, double fill) {
        while (true) {
            int bi = -1, bj = -1;
            double best = Double.MAX_VALUE;
            for (int i = 0; i < boxes.size(); i++)
                for (int j = i + 1; j < boxes.size(); j++) {
                    double[] p = boxes.get(i), q = boxes.get(j), m = union(p, q);
                    if (b.fill(m) < fill) continue;
                    double[] pq = intersection(p, q);
                    double empty = b.space(m) - b.filled(m);
                    double before = b.space(p) + b.space(q) - b.filled(p) - b.filled(q) - (pq == null ? 0 : b.space(pq) - b.filled(pq));
                    double cost = empty - before;
                    if (cost < best - 1e-9) {
                        best = cost;
                        bi = i;
                        bj = j;
                    }
                }
            if (bi < 0) return;
            double[] m = union(boxes.get(bi), boxes.get(bj));
            boxes.remove(bj);
            boxes.set(bi, m);
            boxes.removeIf(o -> o != m && inside(o, m));
        }
    }

    /** The boxes without those wholly inside another (of two equal boxes, the first stays). */
    static List<double[]> absorbed(List<double[]> boxes) {
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i < boxes.size(); i++) {
            boolean in = false;
            for (int j = 0; j < boxes.size() && !in; j++)
                if (i != j && inside(boxes.get(i), boxes.get(j)) && !(j > i && inside(boxes.get(j), boxes.get(i)))) in = true;
            if (!in) out.add(boxes.get(i));
        }
        return out;
    }

    public static double volume(double[] b) {
        return Math.max(0, b[3] - b[0]) * Math.max(0, b[4] - b[1]) * Math.max(0, b[5] - b[2]);
    }

    static double[] union(double[] a, double[] b) {
        return new double[]{Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.min(a[2], b[2]), Math.max(a[3], b[3]), Math.max(a[4], b[4]), Math.max(a[5], b[5])};
    }

    static double[] grown(double[] b, double g) {
        return new double[]{b[0] - g, b[1] - g, b[2] - g, b[3] + g, b[4] + g, b[5] + g};
    }

    static double[] intersection(double[] a, double[] b) {
        double[] r = {Math.max(a[0], b[0]), Math.max(a[1], b[1]), Math.max(a[2], b[2]), Math.min(a[3], b[3]), Math.min(a[4], b[4]), Math.min(a[5], b[5])};
        return r[0] < r[3] && r[1] < r[4] && r[2] < r[5] ? r : null;
    }

    static boolean inside(double[] a, double[] b) {
        double e = 1e-6;
        return a[0] >= b[0] - e && a[1] >= b[1] - e && a[2] >= b[2] - e && a[3] <= b[3] + e && a[4] <= b[4] + e && a[5] <= b[5] + e;
    }

    /** The gap between two boxes (px; 0 if they touch or overlap). */
    public static double distance(double[] a, double[] b) {
        double s = 0;
        for (int k = 0; k < 3; k++) {
            double g = Math.max(0, Math.max(a[k] - b[k + 3], b[k] - a[k + 3]));
            s += g * g;
        }
        return Math.sqrt(s);
    }

    /**
     * The drawn solids in one block (px o..o+16 on each axis), sampled every STEP px at the samples' centres (a sample is
     * solid inside any solid: ray parity along x, sound because every solid is closed), with the candidates: each
     * solid's bounding box cut to the block.
     */
    public static final class Block {
        public final double[] o;
        final boolean[] in = new boolean[N * N * N];
        final int[] sum = new int[(N + 1) * (N + 1) * (N + 1)];
        public final List<double[]> candidates = new ArrayList<>();
        private int[] dist2;
        /** The solid its sample centres found (px^3, overlaps counted again), thin plates' marked samples left out. */
        double sampled;

        public Block(List<? extends Solid> solids, int bx, int by, int bz) {
            o = new double[]{bx * 16, by * 16, bz * 16};
            double[] cell = {o[0], o[1], o[2], o[0] + 16, o[1] + 16, o[2] + 16};
            for (Solid s : solids) {
                if (s.ghost) continue;
                List<Face> faces = s.faces();
                double[] b = intersection(Checker.bounds(faces), cell);
                if (b == null) continue;
                double before = sampled;
                int[] got = fill(faces, b);
                if (Math.min(b[3] - b[0], Math.min(b[4] - b[1], b[5] - b[2])) < 2 * STEP) {
                    // (a plate thinner than two samples (a decal, a 0.1 px sight glass) may hold no sample centre: the
                    // samples its box passes through count, or a box round it would seem to reach past nothing)
                    int[] r = new int[6];
                    for (int k = 0; k < 3; k++) {
                        r[k] = Math.max(0, (int) Math.floor((b[k] - o[k]) / STEP));
                        r[k + 3] = Math.min(N - 1, (int) Math.ceil((b[k + 3] - o[k]) / STEP) - 1);
                    }
                    for (int x = r[0]; x <= r[3]; x++) for (int y = r[1]; y <= r[4]; y++) for (int z = r[2]; z <= r[5]; z++) in[(x * N + y) * N + z] = true;
                    candidates.add(b);
                    continue;
                }
                // (it doesn't reach into the block, or is nearly all air in its box)
                if (got == null || sampled - before < MIN_OWN_FILL * Outline.volume(b)) continue;
                for (int k = 0; k < 3; k++) {
                    b[k] = Math.max(b[k], o[k] + (got[k] - 0.5) * STEP);
                    b[k + 3] = Math.min(b[k + 3], o[k] + (got[k + 3] + 1.5) * STEP);
                }
                candidates.add(b);
            }
            for (int x = 0; x < N; x++)
                for (int y = 0; y < N; y++)
                    for (int z = 0; z < N; z++)
                        sum[at(x + 1, y + 1, z + 1)] = (in[(x * N + y) * N + z] ? 1 : 0) + sum[at(x, y + 1, z + 1)] + sum[at(x + 1, y, z + 1)] + sum[at(x + 1, y + 1, z)]
                            - sum[at(x, y, z + 1)] - sum[at(x, y + 1, z)] - sum[at(x + 1, y, z)] + sum[at(x, y, z)];
        }

        static int at(int x, int y, int z) {
            return (x * (N + 1) + y) * (N + 1) + z;
        }

        /** Marks the samples inside one closed solid within the box b; the sample range it marked (i j k lo, hi) or null. */
        int[] fill(List<Face> faces, double[] b) {
            List<double[]> tris = new ArrayList<>();
            for (Face f : faces)
                for (int i = 1; i + 1 < f.n; i++)
                    tris.add(new double[]{f.xyz[0], f.xyz[1], f.xyz[2], f.xyz[3 * i], f.xyz[3 * i + 1], f.xyz[3 * i + 2], f.xyz[3 * i + 3], f.xyz[3 * i + 4], f.xyz[3 * i + 5]});
            int y0 = first(b[1], 1), y1 = last(b[4], 1), z0 = first(b[2], 2), z1 = last(b[5], 2);
            int[] got = {N, N, N, -1, -1, -1};
            for (int j = y0; j <= y1; j++)
                for (int k = z0; k <= z1; k++) {
                    double[] hits = hits(tris, o[1] + (j + 0.5) * STEP + 1.3e-7, o[2] + (k + 0.5) * STEP + 2.9e-7);
                    if (hits == null) hits = hits(tris, o[1] + (j + 0.5) * STEP - 3.1e-6, o[2] + (k + 0.5) * STEP + 1.7e-6);
                    if (hits == null) continue;
                    for (int h = 0; h + 1 < hits.length; h += 2) {
                        int i0 = first(Math.max(hits[h], b[0]), 0), i1 = last(Math.min(hits[h + 1], b[3]), 0);
                        sampled += Math.max(0, i1 - i0 + 1) * STEP * STEP * STEP;
                        for (int i = i0; i <= i1; i++) {
                            in[(i * N + j) * N + k] = true;
                            got[0] = Math.min(got[0], i);
                            got[3] = Math.max(got[3], i);
                            got[1] = Math.min(got[1], j);
                            got[4] = Math.max(got[4], j);
                            got[2] = Math.min(got[2], k);
                            got[5] = Math.max(got[5], k);
                        }
                    }
                }
            return got[3] < 0 ? null : got;
        }

        /** Where a ray along x at (y, z) crosses the triangles, sorted; null if an odd number (through an edge). */
        static double[] hits(List<double[]> tris, double py, double pz) {
            double[] out = new double[8];
            int n = 0;
            for (double[] t : tris) {
                double u0 = t[1], v0 = t[2], u1 = t[4], v1 = t[5], u2 = t[7], v2 = t[8];
                if (py < Math.min(u0, Math.min(u1, u2)) || py > Math.max(u0, Math.max(u1, u2)) || pz < Math.min(v0, Math.min(v1, v2)) || pz > Math.max(v0, Math.max(v1, v2)))
                    continue;
                double d = (v1 - v2) * (u0 - u2) + (u2 - u1) * (v0 - v2);
                if (Math.abs(d) < 1e-15) continue;   // (seen edge-on)
                double l0 = ((v1 - v2) * (py - u2) + (u2 - u1) * (pz - v2)) / d, l1 = ((v2 - v0) * (py - u2) + (u0 - u2) * (pz - v2)) / d, l2 = 1 - l0 - l1;
                if (l0 < 0 || l1 < 0 || l2 < 0) continue;
                if (n == out.length) out = Arrays.copyOf(out, n * 2);
                out[n++] = l0 * t[0] + l1 * t[3] + l2 * t[6];
            }
            if ((n & 1) == 1) return null;
            out = Arrays.copyOf(out, n);
            Arrays.sort(out);
            return out;
        }

        /** The first sample along axis k whose centre is at or past v, and the last at or before it (clamped). */
        int first(double v, int k) {
            return Math.max(0, (int) Math.ceil((v - o[k]) / STEP - 0.5));
        }

        int last(double v, int k) {
            return Math.min(N - 1, (int) Math.floor((v - o[k]) / STEP - 0.5));
        }

        int count(int x0, int y0, int z0, int x1, int y1, int z1) {
            if (x1 < x0 || y1 < y0 || z1 < z0) return 0;
            x1++;
            y1++;
            z1++;
            return sum[at(x1, y1, z1)] - sum[at(x0, y1, z1)] - sum[at(x1, y0, z1)] - sum[at(x1, y1, z0)] + sum[at(x0, y0, z1)] + sum[at(x0, y1, z0)]
                + sum[at(x1, y0, z0)] - sum[at(x0, y0, z0)];
        }

        int[] range(double[] b) {
            return new int[]{first(b[0], 0), first(b[1], 1), first(b[2], 2), last(b[3], 0), last(b[4], 1), last(b[5], 2)};
        }

        /** The solid in box b (px^3, by samples). */
        public double filled(double[] b) {
            int[] r = range(b);
            return count(r[0], r[1], r[2], r[3], r[4], r[5]) * STEP * STEP * STEP;
        }

        /** The space of box b's samples (px^3). */
        public double space(double[] b) {
            int[] r = range(b);
            return Math.max(0, r[3] - r[0] + 1) * Math.max(0, r[4] - r[1] + 1) * Math.max(0, r[5] - r[2] + 1) * STEP * STEP * STEP;
        }

        /** The share of box b inside solids; 1 for a box thinner than a sample (a solid's own sliver). */
        public double fill(double[] b) {
            double sp = space(b);
            return sp == 0 ? 1 : filled(b) / sp;
        }

        /** The solid in the block (px^3). */
        public double volume() {
            return count(0, 0, 0, N - 1, N - 1, N - 1) * STEP * STEP * STEP;
        }

        /** How far box b reaches past the solids (px, to a sample): the farthest of its samples from a solid one. */
        public double overshoot(double[] b) {
            if (dist2 == null) dist2 = distances();
            int[] r = range(b);
            int m = 0;
            for (int x = r[0]; x <= r[3]; x++)
                for (int y = r[1]; y <= r[4]; y++)
                    for (int z = r[2]; z <= r[5]; z++) m = Math.max(m, dist2[(x * N + y) * N + z]);
            return Math.sqrt(m) * STEP;
        }

        /**
         * Over the union of boxes: {the share of the block's solid it covers, the share of it that is solid} (1, 1 for no
         * solid or no space).
         */
        public double[] cover(List<double[]> boxes) {
            boolean[] u = new boolean[in.length];
            for (double[] b : boxes) {
                int[] r = range(b);
                for (int x = r[0]; x <= r[3]; x++) for (int y = r[1]; y <= r[4]; y++) for (int z = r[2]; z <= r[5]; z++) u[(x * N + y) * N + z] = true;
            }
            int solid = 0, covered = 0, space = 0;
            for (int i = 0; i < in.length; i++) {
                if (in[i]) solid++;
                if (u[i]) space++;
                if (in[i] && u[i]) covered++;
            }
            return new double[]{solid == 0 ? 1 : covered / (double) solid, space == 0 ? 1 : covered / (double) space};
        }

        /** Squared distances (samples) from each sample to the nearest solid one (exact, separable: Felzenszwalb). */
        int[] distances() {
            int big = 3 * N * N * 4;
            int[] d = new int[in.length];
            for (int i = 0; i < in.length; i++) d[i] = in[i] ? 0 : big;
            int[] f = new int[N], g = new int[N];
            for (int axis = 0; axis < 3; axis++)
                for (int a = 0; a < N; a++)
                    for (int c = 0; c < N; c++) {
                        for (int t = 0; t < N; t++) f[t] = d[index(axis, a, c, t)];
                        edt(f, g, big);
                        for (int t = 0; t < N; t++) d[index(axis, a, c, t)] = g[t];
                    }
            return d;
        }

        static int index(int axis, int a, int c, int t) {
            return switch (axis) {
                case 0 -> (t * N + a) * N + c;
                case 1 -> (a * N + t) * N + c;
                default -> (a * N + c) * N + t;
            };
        }

        /** 1D squared distance transform of f into g (lower envelope of parabolas). */
        static void edt(int[] f, int[] g, int big) {
            int n = f.length;
            int[] v = new int[n];
            double[] z = new double[n + 1];
            int k = -1;
            for (int q = 0; q < n; q++) {
                if (f[q] >= big) continue;
                if (k < 0) {
                    k = 0;
                    v[0] = q;
                    z[0] = Double.NEGATIVE_INFINITY;
                    z[1] = Double.POSITIVE_INFINITY;
                    continue;
                }
                double s;
                while (true) {   // (z[0] is minus infinity, so k stays at 0 or above)
                    s = ((f[q] + (double) q * q) - (f[v[k]] + (double) v[k] * v[k])) / (2.0 * q - 2.0 * v[k]);
                    if (s <= z[k]) k--;
                    else break;
                }
                k++;
                v[k] = q;
                z[k] = s;
                z[k + 1] = Double.POSITIVE_INFINITY;
            }
            if (k < 0) {
                Arrays.fill(g, big);
                return;
            }
            int j = 0;
            for (int q = 0; q < n; q++) {
                while (z[j + 1] < q) j++;
                g[q] = (q - v[j]) * (q - v[j]) + f[v[j]];
            }
        }
    }
}
