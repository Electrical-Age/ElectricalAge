package mods.eln.gl;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A burst vessel's shell torn open (Baughn 2026-12-02, todo #698: "a machine that burst shouldn't display an intact
 * tank"; option A, petals, procedural throughout). From a seeded burst point on the shell's outer surface:
 * <ul>
 * <li>a ragged hole, its radius wandering with the angle round the point;</li>
 * <li>K tears (4 to 6) running out from the hole along wandering lines, each ending at its own length, open widest at
 * the hole and closing to nothing at their ends;</li>
 * <li>between two tears a petal, hinged where the shorter of its tears ends, curled outward about that hinge as a
 * cylinder of its own radius (more curl toward its free edge at the hole), twisted a little about its middle;</li>
 * <li>the rest of the shell as it was.</li>
 * </ul>
 * The mesh is cut finer near the burst so the edges and curls are smooth. Every face is emitted twice, outside and
 * inside (reversed, dark: the vessel's sooty inside shows through the hole and on the petals' backs), and the torn edges
 * are scorched by vertex colour. Built once per shell and seed (cached), in the shell's own model space, as quads in
 * GlFrame's vertex layout.
 */
final class Tear {
    private Tear() {
    }

    /** Tears per shell model: a wreck takes one by its seed, so a row of wrecks shares a few meshes (built 5-16 ms
     *  each, up to a few MB for the Large Boiler's): memory and build work stay bounded however many are in view. */
    static final int VARIANTS = 8;
    private record Key(Object shell, int variant) {
    }

    /** Built meshes by (shell part, variant); every vessel model's variants fit. */
    private static final Map<Key, float[]> CACHE = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Key, float[]> e) {
            return size() > 12 * VARIANTS;
        }
    };

    /** The torn mesh (GlFrame quads: x y z u v colour nx ny nz, 4 corners each, coloured) for shell's triangles tris, by
     *  the wreck's seed. */
    static synchronized float[] mesh(Object shell, long seed, List<float[]> tris) {
        int variant = (int) Long.remainderUnsigned(GlFrame.mix(seed), VARIANTS);
        return CACHE.computeIfAbsent(new Key(shell, variant), k -> build(tris, 0x7EA2L * (variant + 1)));
    }

    // ---- the build

    private static final int STRIDE = GlFrame.STRIDE;
    /** A petal rolls at most this far (rad), 150 degrees: past that it rolled into itself or back into the shell (Baughn). */
    static final double MAX_ROLL = 0.85 * Math.PI;
    /** Triangles the cut may add near the burst (every triangle is drawn outside and in; torn edges get rims). */
    static final int BUDGET = 1500;
    /** The outside faces at the head of the last mesh built (TearPreviewTest). */
    static int lastOutside;
    /** The triangles torn away or clipped in the last mesh built (TearPreviewTest). */
    static int lastGone;

    static float[] build(List<float[]> tris, long seed) {
        if (tris.isEmpty()) return new float[0];
        Rand rnd = new Rand(seed);
        // its size and centre
        float[] lo = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE}, hi = {-Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        for (float[] t : tris)
            for (int c = 0; c < 3; c++)
                for (int a = 0; a < 3; a++) {
                    lo[a] = Math.min(lo[a], t[c * 5 + a]);
                    hi[a] = Math.max(hi[a], t[c * 5 + a]);
                }
        double[] ctr = {(lo[0] + hi[0]) / 2, (lo[1] + hi[1]) / 2, (lo[2] + hi[2]) / 2};
        double size = 0.5 * Math.sqrt(sq(hi[0] - lo[0]) + sq(hi[1] - lo[1]) + sq(hi[2] - lo[2]));
        // the burst point: where a seeded ray from the centre first meets the part, a little above or below level (the
        // vessel's wall round its middle; the outermost hit was often a frame or pipe in front of it)
        double ang = rnd.next() * 2 * Math.PI, el = (rnd.next() - 0.4) * 0.7;
        double[] dir = norm(new double[]{Math.cos(ang) * Math.cos(el), Math.sin(el), Math.sin(ang) * Math.cos(el)});
        double[] hit = null, n = null;
        // (the outermost wall within a quarter of the nearest hit: a double-walled shell, the tank's, tore its hidden
        // inner wall; a frame or pipe further out stays out of it)
        double nearest = Double.MAX_VALUE;
        for (float[] t : tris) {
            double[] h = ray(ctr, dir, t);
            if (h != null) nearest = Math.min(nearest, h[0]);
        }
        double best = -1;
        for (float[] t : tris) {
            double[] h = ray(ctr, dir, t);
            if (h != null && h[0] <= nearest * 1.25 && h[0] > best) {
                best = h[0];
                hit = new double[]{ctr[0] + dir[0] * h[0], ctr[1] + dir[1] * h[0], ctr[2] + dir[2] * h[0]};
                n = normal(t);
            }
        }
        if (hit == null) {
            hit = new double[]{ctr[0] + dir[0] * size, ctr[1] + dir[1] * size, ctr[2] + dir[2] * size};
            n = dir;
        }
        if (dot(n, dir) < 0) n = new double[]{-n[0], -n[1], -n[2]};
        Shape s = new Shape(rnd, hit, n, size);
        // cut finer near the burst: cells of 9 % of its size, the cutting stopping at the budget (a 1/40 cell made a
        // quarter of a million quads: 1-3 fps with a few wrecks in view, AdventurAgent 2026-12-02)
        List<float[]> fine = new ArrayList<>();
        Bisect.refine(tris, s, 0.09 * size, BUDGET + tris.size(), fine);
        // emit
        List<float[]> out = new ArrayList<>();
        s.emitAll(fine, out);
        lastOutside = s.outside;
        lastGone = s.torn;
        float[] q = new float[out.size() * STRIDE];
        for (int i = 0; i < out.size(); i++) System.arraycopy(out.get(i), 0, q, i * STRIDE, STRIDE);
        return q;
    }

    /**
     * The shell cut finer near the burst by bisecting longest edges, the triangle across each split edge split with it,
     * so the mesh stays closed and its triangles keep their shape (cutting each in four kept the CAD shells' tall thin
     * facets as slivers: petals frayed into combs, Baughn 2026-12-02). Corners are shared by position and texture
     * coordinates; a texture seam is a border it doesn't cross.
     */
    static final class Bisect {
        /** Corner positions; triangles index them, and carry their own texture coordinates per corner (a texture
         *  seam left the mesh open: a split on one side only made a crack, the inner skin's black showing, AdventurAgent). */
        final List<float[]> v = new ArrayList<>();
        final List<int[]> t = new ArrayList<>();
        final List<float[]> uv = new ArrayList<>();   // (per triangle: u0 v0 u1 v1 u2 v2)
        final Map<Long, int[]> edgeTris = new java.util.HashMap<>();   // (edge -> its up to 2 triangles; -1 none)
        final Map<String, Integer> ids = new java.util.HashMap<>();

        int vertex(float x, float y, float z) {
            String k = Float.floatToIntBits(x) + "," + Float.floatToIntBits(y) + "," + Float.floatToIntBits(z);
            return ids.computeIfAbsent(k, q -> {
                v.add(new float[]{x, y, z});
                return v.size() - 1;
            });
        }

        static long ek(int a, int b) {
            return a < b ? ((long) a << 32) | b : ((long) b << 32) | a;
        }

        void link(int ti) {
            int[] tr = t.get(ti);
            for (int e = 0; e < 3; e++) {
                int[] pair = edgeTris.computeIfAbsent(ek(tr[e], tr[(e + 1) % 3]), x -> new int[]{-1, -1});
                if (pair[0] < 0) pair[0] = ti;
                else if (pair[1] < 0) pair[1] = ti;
            }
        }

        void unlink(int ti) {
            int[] tr = t.get(ti);
            for (int e = 0; e < 3; e++) {
                int[] pair = edgeTris.get(ek(tr[e], tr[(e + 1) % 3]));
                if (pair == null) continue;
                if (pair[0] == ti) {
                    pair[0] = pair[1];
                    pair[1] = -1;
                } else if (pair[1] == ti) pair[1] = -1;
            }
        }

        double len(int a, int b) {
            float[] p = v.get(a), q = v.get(b);
            return Math.sqrt(sq(p[0] - q[0]) + sq(p[1] - q[1]) + sq(p[2] - q[2]));
        }

        float[] tri(int ti) {
            int[] tr = t.get(ti);
            float[] w = uv.get(ti);
            float[] o = new float[15];
            for (int c = 0; c < 3; c++) {
                System.arraycopy(v.get(tr[c]), 0, o, c * 5, 3);
                o[c * 5 + 3] = w[c * 2];
                o[c * 5 + 4] = w[c * 2 + 1];
            }
            return o;
        }

        /** Replace triangle ti (whose edge a-b is split at m) by its two halves, each with its own texture coordinates
         *  (the mid-point's from this triangle's own); return the new one's index. */
        int halve(int ti, int a, int b, int m) {
            int[] tr = t.get(ti);
            float[] w = uv.get(ti);
            unlink(ti);
            int i = 0;
            while (!(tr[i] == a && tr[(i + 1) % 3] == b || tr[i] == b && tr[(i + 1) % 3] == a)) i++;
            int j = (i + 1) % 3, k = (i + 2) % 3;
            int p = tr[i], q = tr[j], r = tr[k];
            float mu = (w[i * 2] + w[j * 2]) / 2, mv = (w[i * 2 + 1] + w[j * 2 + 1]) / 2;
            t.set(ti, new int[]{p, m, r});
            uv.set(ti, new float[]{w[i * 2], w[i * 2 + 1], mu, mv, w[k * 2], w[k * 2 + 1]});
            t.add(new int[]{m, q, r});
            uv.add(new float[]{mu, mv, w[j * 2], w[j * 2 + 1], w[k * 2], w[k * 2 + 1]});
            link(ti);
            link(t.size() - 1);
            return t.size() - 1;
        }

        static void refine(List<float[]> tris, Shape s, double cell, int max, List<float[]> out) {
            Bisect b = new Bisect();
            for (float[] tr : tris) {
                int i0 = b.vertex(tr[0], tr[1], tr[2]), i1 = b.vertex(tr[5], tr[6], tr[7]), i2 = b.vertex(tr[10], tr[11], tr[12]);
                if (i0 == i1 || i1 == i2 || i0 == i2) continue;
                b.t.add(new int[]{i0, i1, i2});
                b.uv.add(new float[]{tr[3], tr[4], tr[8], tr[9], tr[13], tr[14]});
                b.link(b.t.size() - 1);
            }
            java.util.ArrayDeque<Integer> queue = new java.util.ArrayDeque<>();
            for (int i = 0; i < b.t.size(); i++) queue.add(i);
            while (!queue.isEmpty() && b.t.size() < max) {
                int ti = queue.poll();
                int[] tr = b.t.get(ti);
                int e = 0;
                double longest = -1;
                for (int k = 0; k < 3; k++) {
                    double l = b.len(tr[k], tr[(k + 1) % 3]);
                    if (l > longest) {
                        longest = l;
                        e = k;
                    }
                }
                if (!b.needs(s, b.tri(ti), longest, cell)) continue;
                int a = tr[e], c = tr[(e + 1) % 3];
                int[] pair = b.edgeTris.get(ek(a, c));
                int other = pair == null ? -1 : pair[0] == ti ? pair[1] : pair[0];
                float[] pa = b.v.get(a), pc = b.v.get(c);
                int m = b.vertex((pa[0] + pc[0]) / 2, (pa[1] + pc[1]) / 2, (pa[2] + pc[2]) / 2);
                int n1 = b.halve(ti, a, c, m);
                queue.add(ti);
                queue.add(n1);
                if (other >= 0) {
                    int n2 = b.halve(other, a, c, m);
                    queue.add(other);
                    queue.add(n2);
                }
            }
            for (int i = 0; i < b.t.size(); i++) out.add(b.tri(i));
        }

        /** Should a triangle of longest edge edge be split: within reach of the torn region, and coarser than the cell
         *  (half of it along a torn edge: the clip draws the edge itself, this keeps the petal near it supple)? */
        boolean needs(Shape s, float[] tr, double edge, double cell) {
            if (edge < cell / 2 || !s.reaches(tr, edge)) return false;
            if (edge >= cell) return true;
            double[] pc = s.polar((tr[0] + tr[5] + tr[10]) / 3, (tr[1] + tr[6] + tr[11]) / 3, (tr[2] + tr[7] + tr[12]) / 3);
            return Math.abs(s.edgeDist(pc[0], pc[1])) < edge;
        }
    }

    /** The tear's layout round the burst point: hole, tears and petals. */
    static final class Shape {
        final double[] p, n, u0, v0;
        final double size, hole, reach;
        /** The wall's thickness (model units): 2.5 % of its size, 0.02 to 0.05 block. */
        final double thick;
        final int k;
        /** Per tear: its angle, length, opening at the hole, wander phase and amount. */
        final double[] tAng, tLen, tOpen, tPhase, tWander;
        /** Per petal (between tear i and i+1): curl radius, twist. */
        final double[] pCurl, pTwist;
        /** The hole's radius by angle: harmonics. */
        final double[] hAmp = new double[5], hPhase = new double[5];

        Shape(Rand r, double[] p, double[] n, double size) {
            this.p = p;
            this.n = norm(n);
            double[] any = Math.abs(this.n[1]) < 0.9 ? new double[]{0, 1, 0} : new double[]{1, 0, 0};
            u0 = norm(cross(any, this.n));
            v0 = cross(this.n, u0);
            this.size = size;
            hole = size * (0.14 + 0.10 * r.next());
            k = 4 + (int) (r.next() * 3);
            tAng = new double[k];
            tLen = new double[k];
            tOpen = new double[k];
            tPhase = new double[k];
            tWander = new double[k];
            pCurl = new double[k];
            pTwist = new double[k];
            double a0 = r.next() * 2 * Math.PI, maxLen = 0;
            for (int i = 0; i < k; i++) {
                tAng[i] = a0 + (i + 0.5 * (r.next() - 0.5)) * 2 * Math.PI / k;
                tLen[i] = size * (0.45 + 0.35 * r.next());
                tOpen[i] = size * (0.03 + 0.03 * r.next());
                tPhase[i] = r.next() * 10;
                tWander[i] = 0.10 + 0.12 * r.next();
                pCurl[i] = size * (0.12 + 0.18 * r.next());
                pTwist[i] = (r.next() - 0.5) * 0.5;
                maxLen = Math.max(maxLen, tLen[i]);
            }
            for (int i = 0; i < 5; i++) {
                hAmp[i] = 0.25 / (i + 1) * r.next();
                hPhase[i] = r.next() * 2 * Math.PI;
            }
            reach = maxLen;
            thick = Math.max(0.02, Math.min(0.05, 0.025 * size));
        }

        /** How far round (off the tangent plane, a share of its size) the torn region reaches: the far wall stays out. */
        static final double FAR = 0.7;

        /** Is a point near the burst, on its side of the vessel (torn and curled)? Polar pc. */
        boolean near(double[] pc) {
            return pc[0] < reach * 1.2 && pc[2] > -FAR * size;
        }

        /** May triangle t, of longest edge edge, hold points near the burst (any corner within an edge of it)? */
        boolean reaches(float[] t, double edge) {
            for (int c = 0; c < 3; c++) {
                double[] pc = polar(t[c * 5], t[c * 5 + 1], t[c * 5 + 2]);
                if (pc[0] - edge < reach * 1.2 && pc[2] + edge > -FAR * size) return true;
            }
            return false;
        }

        double dist(double x, double y, double z) {
            return Math.sqrt(sq(x - p[0]) + sq(y - p[1]) + sq(z - p[2]));
        }

        /** The hole's radius at angle a. */
        double holeAt(double a) {
            double f = 1;
            for (int i = 0; i < 5; i++) f += hAmp[i] * Math.sin((i + 2) * a + hPhase[i]);
            return hole * f;
        }

        /** Tear i's angle at distance d from the point (its line wanders). */
        double tearAt(int i, double d) {
            return tAng[i] + tWander[i] * Math.sin(d / size * 9 + tPhase[i]) + 0.35 * tWander[i] * Math.sin(d / size * 15 + 2 * tPhase[i]);
        }

        /** Polar coordinates of x round the point in its tangent plane: {d, angle, height off the plane}. */
        double[] polar(double x, double y, double z) {
            double dx = x - p[0], dy = y - p[1], dz = z - p[2];
            double a = dx * u0[0] + dy * u0[1] + dz * u0[2], b = dx * v0[0] + dy * v0[1] + dz * v0[2];
            double h = dx * n[0] + dy * n[1] + dz * n[2];
            return new double[]{Math.sqrt(a * a + b * b), Math.atan2(b, a), h};
        }

        /** Signed angle from a to b in (-pi, pi]. */
        static double ad(double a, double b) {
            double d = (b - a) % (2 * Math.PI);
            if (d > Math.PI) d -= 2 * Math.PI;
            if (d <= -Math.PI) d += 2 * Math.PI;
            return d;
        }

        /** Which petal angle a at distance d is in: i, between tear i and i + 1 (the nearest tear below it). */
        int petal(double a, double d) {
            int best = 0;
            double bestGap = Double.MAX_VALUE;
            for (int i = 0; i < k; i++) {
                double gap = ad(tearAt(i, d), a);
                if (gap >= 0 && gap < bestGap) {
                    bestGap = gap;
                    best = i;
                }
            }
            return best;
        }

        /** Is the material at polar (d, a) torn away: in the hole or a tear's open gap. */
        boolean gone(double d, double a) {
            if (d < holeAt(a)) return true;
            for (int i = 0; i < k; i++) {
                if (d > tLen[i]) continue;
                double lateral = Math.abs(ad(tearAt(i, d), a)) * d;
                double open = tOpen[i] * Math.pow(1 - d / tLen[i], 1.5);
                if (lateral < open / 2) return true;
            }
            return false;
        }

        /** How far (length) material at polar (d, a) is from a torn edge, roughly; for scorching. */
        double edgeDist(double d, double a) {
            double e = d - holeAt(a);
            for (int i = 0; i < k; i++) {
                if (d > tLen[i]) continue;
                double lateral = Math.abs(ad(tearAt(i, d), a)) * d - tOpen[i] * Math.pow(1 - d / tLen[i], 1.5) / 2;
                e = Math.min(e, lateral);
            }
            return e;
        }

        /**
         * Where a point of the petal moves: petal i (between tear i and i+1) is hinged where the shorter of its two tears
         * ends, along the line across the petal there; what lies nearer the burst curls outward about that hinge on a
         * cylinder of the petal's curl radius, twisted a little. Out: {x, y, z, rotation angle, axis x, y, z}.
         */
        double[] move(double x, double y, double z, int i) {
            int j = (i + 1) % k;
            double hinge = Math.min(tLen[i], tLen[j]);
            // the petal's own frame: its middle direction m in the tangent plane, across c, out n
            double ai = tAng[i], aj = tAng[j];
            double mid = ai + ad(ai, aj) / 2;
            if (ad(ai, aj) < 0) mid += Math.PI;
            double[] m = {u0[0] * Math.cos(mid) + v0[0] * Math.sin(mid), u0[1] * Math.cos(mid) + v0[1] * Math.sin(mid), u0[2] * Math.cos(mid) + v0[2] * Math.sin(mid)};
            double[] c = cross(n, m);
            double dx = x - p[0], dy = y - p[1], dz = z - p[2];
            double along = dx * m[0] + dy * m[1] + dz * m[2], across = dx * c[0] + dy * c[1] + dz * c[2], up = dx * n[0] + dy * n[1] + dz * n[2];
            double t = hinge - along;   // (inward from the hinge, along the petal)
            if (t <= 0) return new double[]{x, y, z, 0, 0, 0, 1};
            // (rolled as a scroll: the radius shrinks as it turns, so a long petal coils up instead of reaching out as a
            // straight arm past half a turn, AdventurAgent 2026-12-02)
            // (at most a turn and a quarter, the radius down to a third: tighter coils were finer than the mesh, review)
            double R0 = pCurl[i], phi = 0, along2 = hinge, up2 = up, done = 0;
            while (done < t) {
                double R = R0 / (1 + 0.35 * Math.min(phi, MAX_ROLL));
                double ds = Math.min(Math.min(0.2 * R, t - done), phi < MAX_ROLL ? 0.2 * R : t - done);
                along2 -= ds * Math.cos(phi);
                up2 += ds * Math.sin(phi);
                if (phi < MAX_ROLL) phi = Math.min(MAX_ROLL, phi + ds / R);
                done += ds;
            }
            // twist: about the petal's middle line, growing toward the free edge
            double tw = pTwist[i] * (t / hinge);
            double across2 = across * Math.cos(tw);
            double up3 = up2 + across * Math.sin(tw);
            double nx = p[0] + m[0] * along2 + c[0] * across2 + n[0] * up3;
            double ny = p[1] + m[1] * along2 + c[1] * across2 + n[1] * up3;
            double nz = p[2] + m[2] * along2 + c[2] * across2 + n[2] * up3;
            // the surface turned by phi about the across axis (outward: from n toward -m), for normals
            return new double[]{nx, ny, nz, phi, c[0], c[1], c[2]};
        }

        /**
         * The shell's burnt mottling at a point (it gets no ash pass: GlFrame), 0.45 to 0.85: smooth value noise at a
         * sixth of its size, darker toward the burst.
         */
        double soot(double x, double y, double z) {
            double sc = size / 6;
            double v = 0.6 * noise(x / sc, y / sc, z / sc) + 0.4 * noise(x / sc * 2.7 + 11, y / sc * 2.7, z / sc * 2.7);
            double toward = Math.max(0, 1 - dist(x, y, z) / (reach * 1.5));
            return 0.85 - 0.25 * v - 0.15 * toward;
        }

        static double noise(double x, double y, double z) {
            int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y), z0 = (int) Math.floor(z);
            double fx = x - x0, fy = y - y0, fz = z - z0;
            fx = fx * fx * (3 - 2 * fx);
            fy = fy * fy * (3 - 2 * fy);
            fz = fz * fz * (3 - 2 * fz);
            double v = 0;
            for (int i = 0; i < 8; i++) {
                int dx = i & 1, dy = (i >> 1) & 1, dz = (i >> 2) & 1;
                double w = (dx == 1 ? fx : 1 - fx) * (dy == 1 ? fy : 1 - fy) * (dz == 1 ? fz : 1 - fz);
                long h = (x0 + dx) * 73856093L ^ (y0 + dy) * 19349663L ^ (z0 + dz) * 83492791L;
                h = (h ^ (h >>> 13)) * 0x5DEECE66DL;
                v += w * ((h >>> 20) & 1023) / 1023.0;
            }
            return v;
        }

        /** A kept triangle: its corners moved, their scorch, its source (texture coordinates), near the burst or not. */
        record Kept(float[] t, double[][] pos, float[] col, boolean near, V[] ids) {
        }

        /**
         * Emit the torn shell with a thickness (Baughn 2026-12-02: with none it looked like a glitch): every kept
         * triangle outside as moved; inside as well, set in by the wall's thickness along the surface's normal at each
         * corner (averaged over the corners' triangles, so the inner skin is closed); and along every torn edge (an edge
         * near the burst that no other kept triangle shares: the shell's own open edges far off get none) a rim strip from the outer edge to the inner,
         * dark scorched metal, both sides.
         */
        void emitAll(List<float[]> tris, List<float[]> sink) {
            List<float[]> out = sink;
            List<Kept> kept = new ArrayList<>();
            Map<V, double[]> vn = new java.util.HashMap<>();
            for (float[] t0 : tris)
            for (Kept k : keepAll(t0)) {
                double[] n = cross(sub(k.pos[1], k.pos[0]), sub(k.pos[2], k.pos[0]));   // (area-weighted)
                if (Double.isNaN(n[0]) || dot(n, n) == 0) continue;
                kept.add(k);
                for (V id : k.ids) {
                    double[] a = vn.computeIfAbsent(id, x -> new double[3]);
                    a[0] += n[0];
                    a[1] += n[1];
                    a[2] += n[2];
                }
            }
            Map<E, Integer> edges = new java.util.HashMap<>();
            for (Kept k : kept)
                for (int e = 0; e < 3; e++) edges.merge(edgeKey(k.ids[e], k.ids[(e + 1) % 3]), 1, Integer::sum);
            double th = thick;
            // (outside faces first, then the rest: TearPreviewTest measures what of the shell is kept from them)
            List<float[]> rest = new ArrayList<>();
            for (Kept k : kept) {
                double[] nrm = norm(cross(sub(k.pos[1], k.pos[0]), sub(k.pos[2], k.pos[0])));
                out.add(vert(k.pos[0], k.t, 0, k.col[0], 1, nrm));
                out.add(vert(k.pos[1], k.t, 1, k.col[1], 1, nrm));
                out.add(vert(k.pos[2], k.t, 2, k.col[2], 1, nrm));
                out.add(vert(k.pos[2], k.t, 2, k.col[2], 1, nrm));
            }
            outside = kept.size();
            List<float[]> all = out;
            out = rest;
            for (Kept k : kept) {
                double[] nrm = norm(cross(sub(k.pos[1], k.pos[0]), sub(k.pos[2], k.pos[0])));
                double[][] in = new double[3][];
                for (int c = 0; c < 3; c++) {
                    double[] n = norm(vn.get(k.ids[c]));
                    if (Double.isNaN(n[0])) n = nrm;
                    in[c] = new double[]{k.pos[c][0] - n[0] * th, k.pos[c][1] - n[1] * th, k.pos[c][2] - n[2] * th};
                }
                double[] inv = {-nrm[0], -nrm[1], -nrm[2]};
                out.add(vert(in[0], k.t, 0, k.col[0], 0.16f, inv));
                out.add(vert(in[2], k.t, 2, k.col[2], 0.16f, inv));
                out.add(vert(in[1], k.t, 1, k.col[1], 0.16f, inv));
                out.add(vert(in[1], k.t, 1, k.col[1], 0.16f, inv));
                if (!k.near) continue;
                for (int e = 0; e < 3; e++) {
                    int f = (e + 1) % 3;
                    if (edges.get(edgeKey(k.ids[e], k.ids[f])) != 1) continue;
                    double[] rn = norm(cross(sub(k.pos[f], k.pos[e]), nrm));
                    if (Double.isNaN(rn[0])) continue;
                    double[] rni = {-rn[0], -rn[1], -rn[2]};
                    // (one face each way: the rim is seen from outside the tear and from inside the vessel)
                    out.add(vert(k.pos[e], k.t, e, 0.5f, 0.45f, rn));
                    out.add(vert(in[e], k.t, e, 0.5f, 0.45f, rn));
                    out.add(vert(in[f], k.t, f, 0.5f, 0.45f, rn));
                    out.add(vert(k.pos[f], k.t, f, 0.5f, 0.45f, rn));
                    out.add(vert(k.pos[f], k.t, f, 0.5f, 0.45f, rni));
                    out.add(vert(in[f], k.t, f, 0.5f, 0.45f, rni));
                    out.add(vert(in[e], k.t, e, 0.5f, 0.45f, rni));
                    out.add(vert(k.pos[e], k.t, e, 0.5f, 0.45f, rni));
                }
            }
            all.addAll(rest);
        }

        /** Triangles torn away or clipped by the last emitAll (tests). */
        int torn;

        /** How many outside faces the last emitAll wrote first (tests). */
        int outside;

        /** An edge's key from its two corners' ids, either way round. */
        static E edgeKey(V a, V b) {
            return a.compareTo(b) < 0 ? new E(a, b) : new E(b, a);
        }

        /** A corner by its exact source position (shared corners of the cut mesh are bit-equal), and an edge by two. */
        record V(int x, int y, int z) implements Comparable<V> {
            public int compareTo(V o) {
                return x != o.x ? Integer.compare(x, o.x) : y != o.y ? Integer.compare(y, o.y) : Integer.compare(z, o.z);
            }
        }

        record E(V a, V b) {
        }

        static V vid(float x, float y, float z) {
            return new V(Float.floatToIntBits(x), Float.floatToIntBits(y), Float.floatToIntBits(z));
        }

        /**
         * Triangle t torn: what is left of it, as triangles with their corners moved and scorched. One that a torn edge
         * crosses is clipped along it (the edge where edgeDist is 0, its crossing on each side found between the side's
         * corners), so the edges follow the tear's lines whatever the mesh (whole triangles kept or dropped by their centre
         * made sawteeth, AdventurAgent 2026-12-02). A crossing is worked out the same way from either triangle sharing the
         * side (from its lower corner id), so neighbours meet.
         */
        List<Kept> keepAll(float[] t) {
            double cx = (t[0] + t[5] + t[10]) / 3, cy = (t[1] + t[6] + t[11]) / 3, cz = (t[2] + t[7] + t[12]) / 3;
            double[] pc = polar(cx, cy, cz);
            // (near the burst, on its side of the vessel: a point of the far wall projects near it too)
            if (!near(pc)) return List.of(make(t, false));
            double[] f = new double[3];
            int in = 0;
            for (int c = 0; c < 3; c++) {
                double[] pv = polar(t[c * 5], t[c * 5 + 1], t[c * 5 + 2]);
                f[c] = edgeDist(pv[0], pv[1]);
                if (f[c] >= 0) in++;
            }
            if (in == 3) return List.of(make(t, true));
            torn++;
            if (in == 0) return List.of();
            List<float[]> poly = new ArrayList<>();
            for (int c = 0; c < 3; c++) {
                int d = (c + 1) % 3;
                if (f[c] >= 0) poly.add(corner(t, c));
                if ((f[c] >= 0) != (f[d] >= 0)) poly.add(crossing(t, c, d, f));
            }
            List<Kept> out = new ArrayList<>();
            for (int i = 1; i + 1 < poly.size(); i++) {
                float[] tr = new float[15];
                System.arraycopy(poly.get(0), 0, tr, 0, 5);
                System.arraycopy(poly.get(i), 0, tr, 5, 5);
                System.arraycopy(poly.get(i + 1), 0, tr, 10, 5);
                out.add(make(tr, true));
            }
            return out;
        }

        /** Where the side c-d of t crosses the torn edge (f: edgeDist at its corners), from its lower-id corner. */
        static float[] crossing(float[] t, int c, int d, double[] f) {
            int a = c, b = d;
            if (vid(t[d * 5], t[d * 5 + 1], t[d * 5 + 2]).compareTo(vid(t[c * 5], t[c * 5 + 1], t[c * 5 + 2])) < 0) {
                a = d;
                b = c;
            }
            double k = f[a] / (f[a] - f[b]);
            float[] o = new float[5];
            for (int i = 0; i < 5; i++) o[i] = (float) (t[a * 5 + i] + (t[b * 5 + i] - t[a * 5 + i]) * k);
            return o;
        }

        /** A kept triangle: near the burst, its corners moved with the petal of its centre and scorched toward the torn
         *  edges; else as it was, mottled. */
        Kept make(float[] t, boolean near) {
            int petal = 0;
            if (near) {
                double[] pc = polar((t[0] + t[5] + t[10]) / 3, (t[1] + t[6] + t[11]) / 3, (t[2] + t[7] + t[12]) / 3);
                petal = petal(pc[1], pc[0]);
            }
            double[][] pos = new double[3][];
            float[] col = new float[3];
            V[] ids = new V[3];
            for (int c = 0; c < 3; c++) {
                double x = t[c * 5], y = t[c * 5 + 1], z = t[c * 5 + 2];
                ids[c] = vid(t[c * 5], t[c * 5 + 1], t[c * 5 + 2]);
                if (near) {
                    double[] pv = polar(x, y, z);
                    // (the moves fade out toward the far side's cut-off, so torn and whole meet there without a crack)
                    double[] mv = move(x, y, z, petal);
                    double w = Math.max(0, Math.min(1, (pv[2] + FAR * size) / (0.3 * size)));
                    w = w * w * (3 - 2 * w);
                    pos[c] = new double[]{x + (mv[0] - x) * w, y + (mv[1] - y) * w, z + (mv[2] - z) * w};
                    double e = edgeDist(pv[0], pv[1]);
                    col[c] = (float) (soot(x, y, z) * Math.max(0.55, Math.min(1, 0.55 + e / (0.05 * size))));
                } else {
                    pos[c] = new double[]{x, y, z};
                    col[c] = (float) soot(x, y, z);
                }
            }
            return new Kept(t, pos, col, near, ids);
        }
    }

    static float[] vert(double[] p, float[] t, int c, float scorch, float shade, double[] n) {
        float g = scorch * shade;
        int argb = GlFrame.argb(g, g * 0.96f, g * 0.92f, 1);
        return new float[]{(float) p[0], (float) p[1], (float) p[2], t[c * 5 + 3], t[c * 5 + 4], Float.intBitsToFloat(argb),
            (float) n[0], (float) n[1], (float) n[2]};
    }

    // ---- small vector helpers

    static double sq(double v) {
        return v * v;
    }

    static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    static double[] sub(double[] a, double[] b) {
        return new double[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    static double[] norm(double[] a) {
        double l = Math.sqrt(dot(a, a));
        return l == 0 ? new double[]{Double.NaN, 0, 0} : new double[]{a[0] / l, a[1] / l, a[2] / l};
    }

    static double[] normal(float[] t) {
        double[] a = {t[0], t[1], t[2]}, b = {t[5], t[6], t[7]}, c = {t[10], t[11], t[12]};
        return norm(cross(sub(b, a), sub(c, a)));
    }

    /** Möller-Trumbore: {t} of the ray o + t dir hitting triangle tr (t > 0), or null. */
    static double[] ray(double[] o, double[] dir, float[] tr) {
        double[] a = {tr[0], tr[1], tr[2]}, b = {tr[5], tr[6], tr[7]}, c = {tr[10], tr[11], tr[12]};
        double[] e1 = sub(b, a), e2 = sub(c, a), h = cross(dir, e2);
        double det = dot(e1, h);
        if (Math.abs(det) < 1e-12) return null;
        double f = 1 / det;
        double[] s = sub(o, a);
        double u = f * dot(s, h);
        if (u < 0 || u > 1) return null;
        double[] q = cross(s, e1);
        double v = f * dot(dir, q);
        if (v < 0 || u + v > 1) return null;
        double t = f * dot(e2, q);
        return t > 1e-6 ? new double[]{t} : null;
    }

    static float[] corner(float[] t, int c) {
        float[] o = new float[5];
        System.arraycopy(t, c * 5, o, 0, 5);
        return o;
    }

    /** A small seeded generator (GlFrame.mix over a counter), so a variant tears the same way every time. */
    static final class Rand {
        long s;

        Rand(long seed) {
            s = seed;
        }

        double next() {
            return (GlFrame.mix(s += 0x9E3779B97F4A7C15L) >>> 11) * 0x1.0p-53;
        }
    }
}
