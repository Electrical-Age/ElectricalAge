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
 * <li>K tears (5 to 7) running out from the hole along wandering lines, each ending at its own length, open widest at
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
    /** A petal rolls at most this far (rad): a turn and a quarter. */
    static final double MAX_ROLL = 2.5 * Math.PI;
    /** Triangles near the burst at most after cutting (each drawn twice, outside and in; the rest once, as they were). */
    static final int BUDGET = 1500;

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
        double best = Double.MAX_VALUE;
        for (float[] t : tris) {
            double[] h = ray(ctr, dir, t);
            if (h != null && h[0] < best) {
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
        // cut finer near the burst: cells of 8 % of its size, coarser if that would pass the budget (a 1/40 cell made a
        // quarter of a million quads: 1-3 fps with a few wrecks in view, AdventurAgent 2026-12-02)
        double cell = 0.08 * size;
        List<float[]> fine = new ArrayList<>();
        for (int tries = 0; tries < 8; tries++, cell *= 1.3) {
            fine.clear();
            for (float[] t : tris) subdivide(t, s, cell, fine, 0);
            if (fine.size() - tris.size() <= BUDGET) break;
        }
        // emit
        List<float[]> out = new ArrayList<>();
        for (float[] t : fine) s.emit(t, out);
        float[] q = new float[out.size() * STRIDE];
        for (int i = 0; i < out.size(); i++) System.arraycopy(out.get(i), 0, q, i * STRIDE, STRIDE);
        return q;
    }

    /** Split t into 4 until its longest edge is under cell, where it reaches the torn region (Shape.reaches: the same
     *  bounds as Shape.near, so what is cut is what the budget counts). */
    static void subdivide(float[] t, Shape s, double cell, List<float[]> out, int depth) {
        double edge = 0;
        for (int c = 0; c < 3; c++) {
            int d = (c + 1) % 3;
            edge = Math.max(edge, Math.sqrt(sq(t[c * 5] - t[d * 5]) + sq(t[c * 5 + 1] - t[d * 5 + 1]) + sq(t[c * 5 + 2] - t[d * 5 + 2])));
        }
        if (depth >= 5 || edge < cell || !s.reaches(t, edge)) {
            out.add(t);
            return;
        }
        float[] a = mid(t, 0, 1), b = mid(t, 1, 2), c = mid(t, 2, 0);
        float[] p0 = corner(t, 0), p1 = corner(t, 1), p2 = corner(t, 2);
        subdivide(tri(p0, a, c), s, cell, out, depth + 1);
        subdivide(tri(a, p1, b), s, cell, out, depth + 1);
        subdivide(tri(c, b, p2), s, cell, out, depth + 1);
        subdivide(tri(a, b, c), s, cell, out, depth + 1);
    }

    /** The tear's layout round the burst point: hole, tears and petals. */
    static final class Shape {
        final double[] p, n, u0, v0;
        final double size, hole, reach;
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
            k = 5 + (int) (r.next() * 3);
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
        }

        /** Is a point near the burst, on its side of the vessel (torn and curled)? Polar pc. */
        boolean near(double[] pc) {
            return pc[0] < reach * 1.2 && pc[2] > -0.45 * size;
        }

        /** May triangle t, of longest edge edge, hold points near the burst (any corner within an edge of it)? */
        boolean reaches(float[] t, double edge) {
            for (int c = 0; c < 3; c++) {
                double[] pc = polar(t[c * 5], t[c * 5 + 1], t[c * 5 + 2]);
                if (pc[0] - edge < reach * 1.2 && pc[2] + edge > -0.45 * size) return true;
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
            return tAng[i] + tWander[i] * Math.sin(d / size * 9 + tPhase[i]) + 0.5 * tWander[i] * Math.sin(d / size * 23 + 2 * tPhase[i]);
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

        /** Emit triangle t (torn: dropped, moved, scorched) as two degenerate quads, outside and inside. */
        void emit(float[] t, List<float[]> out) {
            double cx = (t[0] + t[5] + t[10]) / 3, cy = (t[1] + t[6] + t[11]) / 3, cz = (t[2] + t[7] + t[12]) / 3;
            double[] pc = polar(cx, cy, cz);
            // (near the burst, on its side of the vessel: a point of the far wall projects near it too)
            boolean near = near(pc);
            if (near && gone(pc[0], pc[1])) return;
            int petal = near ? petal(pc[1], pc[0]) : 0;
            double[][] pos = new double[3][];
            float[] col = new float[3];
            for (int cIdx = 0; cIdx < 3; cIdx++) {
                double x = t[cIdx * 5], y = t[cIdx * 5 + 1], z = t[cIdx * 5 + 2];
                if (near) {
                    double[] pv = polar(x, y, z);
                    // (moved with the petal of the triangle's centre: one triangle, one petal)
                    pos[cIdx] = move(x, y, z, petal);
                    double e = edgeDist(pv[0], pv[1]);
                    col[cIdx] = (float) (soot(x, y, z) * Math.max(0.35, Math.min(1, 0.35 + e / (0.05 * size))));
                } else {
                    pos[cIdx] = new double[]{x, y, z};
                    col[cIdx] = (float) soot(x, y, z);
                }
            }
            double[] nrm = norm(cross(sub(pos[1], pos[0]), sub(pos[2], pos[0])));
            if (Double.isNaN(nrm[0])) return;
            out.add(vert(pos[0], t, 0, col[0], 1, nrm));
            out.add(vert(pos[1], t, 1, col[1], 1, nrm));
            out.add(vert(pos[2], t, 2, col[2], 1, nrm));
            out.add(vert(pos[2], t, 2, col[2], 1, nrm));
            // inside: reversed, dark soot (everywhere: through the hole a single-skin vessel's far wall is seen from
            // inside, and its outside faces are culled there)
            double[] inv = {-nrm[0], -nrm[1], -nrm[2]};
            out.add(vert(pos[0], t, 0, col[0], 0.16f, inv));
            out.add(vert(pos[2], t, 2, col[2], 0.16f, inv));
            out.add(vert(pos[1], t, 1, col[1], 0.16f, inv));
            out.add(vert(pos[1], t, 1, col[1], 0.16f, inv));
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

    static float[] mid(float[] t, int a, int b) {
        float[] o = new float[5];
        for (int i = 0; i < 5; i++) o[i] = (t[a * 5 + i] + t[b * 5 + i]) / 2;
        return o;
    }

    static float[] tri(float[] a, float[] b, float[] c) {
        float[] o = new float[15];
        System.arraycopy(a, 0, o, 0, 5);
        System.arraycopy(b, 0, o, 5, 5);
        System.arraycopy(c, 0, o, 10, 5);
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
