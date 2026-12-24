package mods.eln.node.voxel;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The pipe router on thousands of random little worlds of blocks and slabs (CableRoutePropertyTest's), every pipe tier,
 * random ends (ports on top of a column and free points in the air) and waypoints: every route
 * runs from its start to its end, axis-aligned, through each waypoint, in pieces that are valid pipes whose bore is
 * clear of every solid voxel. With no time
 * budget, so a deadline never decides. Enough of the cases must find a route (it finds about 2200 of 3000), from and to ports and through waypoints,
 * or the test proves little. (The cable router's own: CableRoutePropertyTest. This was the pipe half of the comparison
 * with the routers before their merge, retired 2026-11-29 once a router change passed it unchanged; Baughn.)
 */
public class PipeRoutePropertyTest {
    static final int CASES = 3000;
    static final long NO_BUDGET = 60_000;

    /** The little world as the router's Space: its blocks and slabs, walled in. */
    static PipeRouter.Space space(int[][][] w) {
        return (x0, y0, z0, x1, y1, z1) -> {
            if (x0 < 0 || y0 < 0 || z0 < 0 || x1 > CableRoutePropertyTest.SX * 16L || y1 > CableRoutePropertyTest.SY * 16L + 32
                || z1 > CableRoutePropertyTest.SZ * 16L) return true;
            if (x0 >= x1 || y0 >= y1 || z0 >= z1) return false;
            // (a block at a time: CableRoutePropertyTest.voxel of each voxel is ten times slower)
            for (long bx = x0 >> 4; bx <= x1 - 1 >> 4; bx++)
                for (long by = y0 >> 4; by <= Math.min(y1 - 1 >> 4, CableRoutePropertyTest.SY - 1); by++)
                    for (long bz = z0 >> 4; bz <= z1 - 1 >> 4; bz++) {
                        int k = w[(int) bx][(int) by][(int) bz];
                        if (k == 1 || k == 2 && y0 < by * 16 + 8 || k == 3 && y1 > by * 16 + 8) return true;
                    }
            return false;
        };
    }

    /** A point on the top surface of a column, off-centre on the cable lattice (in 2..14), or null. */
    static long[] top(int[][][] w, Random r, int bx, int bz) {
        long vx = bx * 16L + 2 + 2 * r.nextInt(7), vz = bz * 16L + 2 + 2 * r.nextInt(7);
        for (long vy = CableRoutePropertyTest.SY * 16L - 1; vy >= 0; vy--)
            if (CableRoutePropertyTest.voxel(w, vx, vy, vz)) return new long[]{vx, vy + 1, vz};
        return null;
    }

    static boolean at(long[] p, PipeRouter.End e) {
        return p[0] == e.x() && p[1] == e.y() && p[2] == e.z();
    }

    /** Is the voxel in the block a port (up, on a top face) stands on, within the bore's half-width of it: the end cap of
     *  the bore box reaches past the flange into it. */
    static boolean underPort(long x, long y, long z, int h, PipeRouter.End... ends) {
        for (PipeRouter.End e : ends)
            if (e.dir() == 1 && Math.abs(x + 0.5 - e.x()) < h && Math.abs(z + 0.5 - e.z()) < h && y < e.y() && y >= e.y() - h) return true;
        return false;
    }

    /** A random routing problem in a little world w (space sp). */
    record Scene(int[][][] w, PipeRouter.Space sp, int tier, PipeRouter.End start, List<PipeRouter.End> waypoints, PipeRouter.End end) {
        int bore() {
            return PipeSpec.ofTier(tier).grid();
        }

        PipeRouter.Result route() {
            return PipeRouter.route(sp, bore(), start, waypoints, end, NO_BUDGET);
        }

        /** The scene's ends and its route's points, or why it has none. */
        String text(PipeRouter.Result n) {
            return "tier " + tier + " " + start + " via " + waypoints + " to " + end + ": "
                + (n.error != null ? n.error : n.points.stream().map(java.util.Arrays::toString).toList());
        }
    }

    /** The next scene of r, or null (no top to end on): from a port on top of a column, or a free point in the air, to
     *  another, through a waypoint in a third of them. */
    static Scene scene(Random r) {
        int[][][] w = CableRoutePropertyTest.world(r.nextLong());
        int tier = r.nextInt(PipePart.TIER_NAME.length);
        // start: a port on top of a column (on the lattice), or a free point in the air
        long[] a = top(w, r, r.nextInt(CableRoutePropertyTest.SX), r.nextInt(CableRoutePropertyTest.SZ));
        long[] b = top(w, r, r.nextInt(CableRoutePropertyTest.SX), r.nextInt(CableRoutePropertyTest.SZ));
        if (a == null || b == null) return null;
        boolean portA = r.nextBoolean(), portB = r.nextInt(3) == 0;
        long ay = portA ? a[1] : a[1] + 4 + 4 * r.nextInt(2), by = portB ? b[1] : b[1] + 4 + 4 * r.nextInt(2);
        long ax = Math.floorDiv(a[0], 4) * 4, az = Math.floorDiv(a[2], 4) * 4, bx = Math.floorDiv(b[0], 4) * 4, bz = Math.floorDiv(b[2], 4) * 4;
        if (!portA) {
            ax = ax - Math.floorMod(ax, 16) + 8;
            az = az - Math.floorMod(az, 16) + 8;
        }
        if (!portB) {
            bx = bx - Math.floorMod(bx, 16) + 8;
            bz = bz - Math.floorMod(bz, 16) + 8;
        }
        PipeRouter.End na = new PipeRouter.End(ax, ay, az, portA ? 1 : -1), nb = new PipeRouter.End(bx, by, bz, portB ? 1 : -1);
        List<PipeRouter.End> nw = new ArrayList<>();
        if (r.nextInt(3) == 0) {
            long[] p = top(w, r, r.nextInt(CableRoutePropertyTest.SX), r.nextInt(CableRoutePropertyTest.SZ));
            if (p != null) {
                long px = p[0] - Math.floorMod(p[0], 16) + 8, py = p[1] - Math.floorMod(p[1], 16) + 8, pz = p[2] - Math.floorMod(p[2], 16) + 8;
                nw.add(new PipeRouter.End(px, py, pz, -1));
            }
        }
        return new Scene(w, space(w), tier, na, nw, nb);
    }

    /** The kind of block (bx, by, bz) of w, or -1 outside it. */
    static int block(int[][][] w, int bx, int by, int bz) {
        return bx < 0 || by < 0 || bz < 0 || bx >= CableRoutePropertyTest.SX || by >= CableRoutePropertyTest.SY || bz >= CableRoutePropertyTest.SZ ? -1 : w[bx][by][bz];
    }

    /** A random port on a solid block's face with air in front, any way round, at any voxel of the face (a machine's
     *  drawn flange may lie off the lattice: Router.jog), or on the lattice in a third of them; or null. */
    static PipeRouter.End port(int[][][] w, Random r) {
        for (int i = 0; i < 60; i++) {
            int[] at = {r.nextInt(CableRoutePropertyTest.SX), r.nextInt(CableRoutePropertyTest.SY), r.nextInt(CableRoutePropertyTest.SZ)};
            int d = r.nextInt(6);
            boolean on = r.nextInt(3) == 0;
            int u = on ? 4 + 4 * r.nextInt(3) : 3 + r.nextInt(11), v = on ? 4 + 4 * r.nextInt(3) : 3 + r.nextInt(11);
            int[] dv = CableRouter.DV[d];
            if (block(w, at[0], at[1], at[2]) != 1 || block(w, at[0] + dv[0], at[1] + dv[1], at[2] + dv[2]) != 0) continue;
            long[] p = new long[3];
            boolean first = true;
            for (int a = 0; a < 3; a++) {
                if (dv[a] != 0) p[a] = at[a] * 16L + (dv[a] > 0 ? 16 : 0);
                else {
                    p[a] = at[a] * 16L + (first ? u : v);
                    first = false;
                }
            }
            return new PipeRouter.End(p[0], p[1], p[2], d);
        }
        return null;
    }

    /** A random lattice point inside an air block, or null. */
    static PipeRouter.End inAir(int[][][] w, Random r) {
        for (int i = 0; i < 60; i++) {
            int bx = r.nextInt(CableRoutePropertyTest.SX), by = r.nextInt(CableRoutePropertyTest.SY), bz = r.nextInt(CableRoutePropertyTest.SZ);
            int x = 4 + 4 * r.nextInt(3), y = 4 + 4 * r.nextInt(3), z = 4 + 4 * r.nextInt(3);
            if (block(w, bx, by, bz) == 0) return new PipeRouter.End(bx * 16L + x, by * 16L + y, bz * 16L + z, -1);
        }
        return null;
    }

    /** The next scene of r between machines' ports, on any face and mostly off the lattice, or free points, through up to
     *  three waypoints, some a lattice step or two from the last; or null. */
    static Scene portScene(Random r) {
        int[][][] w = CableRoutePropertyTest.world(r.nextLong());
        int tier = r.nextInt(PipePart.TIER_NAME.length);
        PipeRouter.End a = r.nextInt(4) > 0 ? port(w, r) : inAir(w, r), b = r.nextInt(4) > 0 ? port(w, r) : inAir(w, r);
        if (a == null || b == null) return null;
        List<PipeRouter.End> wps = new ArrayList<>();
        for (int n = Math.max(0, r.nextInt(6) - 2); n > 0; n--) {
            PipeRouter.End p = inAir(w, r);
            if (!wps.isEmpty() && r.nextBoolean()) {
                PipeRouter.End q = wps.get(wps.size() - 1);
                int[] dv = CableRouter.DV[r.nextInt(6)];
                int k = 4 * (1 + r.nextInt(2));
                p = new PipeRouter.End(q.x() + k * dv[0], q.y() + k * dv[1], q.z() + k * dv[2], -1);
            }
            if (p != null) wps.add(p);
        }
        return new Scene(w, space(w), tier, a, wps, b);
    }

    /** A scene and its route as the search found it. */
    record Found(int c, Scene s, PipeRouter.Result r) {
    }

    /** n scenes' routes, and what their searches expanded in all. */
    record Batch(List<Found> routes, long expanded) {
        static Batch of(java.util.function.Function<Random, Scene> scenes, long seed, int n) {
            Random r = new Random(seed);
            long[] expanded = {0};
            List<Found> out = new ArrayList<>();
            Router.TRACE.set(new Router.Trace() {
                @Override
                public void searched(int expansions, int stale, int pushes, boolean ok, boolean gaveUp) {
                    expanded[0] += expansions;
                }
            });
            try {
                for (int c = 0; c < n; c++) {
                    Scene s = scenes.apply(r);
                    if (s != null) out.add(new Found(c, s, s.route()));
                }
            } finally {
                Router.TRACE.remove();
            }
            return new Batch(out, expanded[0]);
        }

        /** How many routes were found, the states expanded, and a digest of every scene's ends and route. */
        String digest() throws Exception {
            var sha = java.security.MessageDigest.getInstance("SHA-256");
            int found = 0;
            for (Found f : routes) {
                if (f.r.error == null) found++;
                sha.update((f.c + " " + f.s.text(f.r) + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            return found + " found, " + expanded + " expanded, " + java.util.HexFormat.of().formatHex(sha.digest(), 0, 12);
        }
    }

    /** The tests' scenes, routed once. */
    static final class Scenes {
        static final Batch TOPS = Batch.of(PipeRoutePropertyTest::scene, 1111, CASES), PORTS = Batch.of(PipeRoutePropertyTest::portScene, 2222, CASES);
    }

    /** The search finds the very routes it found when this was recorded (2026-12-24), with as
     *  many states expanded. A change meant to alter pipe routes records the new lines here. */
    @Test
    void theSearchFindsTheSameRoutes() throws Exception {
        String tops = Scenes.TOPS.digest(), ports = Scenes.PORTS.digest();
        assertAll(() -> assertEquals("2226 found, 27504544 expanded, 0aac5c99864b3188edd29cbf", tops, "ports on tops and free points"),
            () -> assertEquals("2851 found, 26565964 expanded, 681aed17ebb520c520ffc991", ports, "machines' ports, off the lattice too"));
    }

    @Test
    void pipeRoutesAreWhole() {
        int found = 0, ports = 0, withWaypoints = 0, toPort = 0;
        for (Found f : Scenes.TOPS.routes()) {
            int c = f.c();
            Scene s = f.s();
            int[][][] w = s.w();
            int tier = s.tier(), bore = s.bore();
            PipeRouter.End na = s.start(), nb = s.end();
            List<PipeRouter.End> nw = s.waypoints();
            boolean portA = na.dir() >= 0, portB = nb.dir() >= 0;
            PipeRouter.Result n = f.r();
            if (n.error != null) continue;
            final String what = "case " + c + " tier " + tier;
            List<long[]> pts = n.points;
            if (na.x() == nb.x() && na.y() == nb.y() && na.z() == nb.z() && nw.isEmpty()) {
                assertEquals(1, pts.size(), what + ": from a point to itself, the point");
                continue;
            }
            assertTrue(pts.size() >= 2, what + ": a route has two points or more: " + pts.size() + " from " + na + " to " + nb + " via " + nw);
            assertTrue(at(pts.get(0), na), what + ": starts at its start");
            assertTrue(at(pts.get(pts.size() - 1), nb), what + ": ends at its end");
            for (int i = 1; i < pts.size(); i++) {
                int axes = 0;
                for (int k = 0; k < 3; k++) if (pts.get(i)[k] != pts.get(i - 1)[k]) axes++;
                assertEquals(1, axes, what + ": axis-aligned, point " + i);
            }
            for (PipeRouter.End wp : nw) {
                boolean seen = false;
                for (int i = 1; i < pts.size() && !seen; i++) seen = PipeRouterTest.between(pts.get(i - 1), pts.get(i), wp);
                assertTrue(seen, what + ": passes its waypoint");
            }
            for (var e : PipeRouter.perBlock(pts).entrySet())
                for (int[] p : e.getValue()) {
                    PipePart part = new PipePart(tier, p);
                    assertTrue(part.valid(), what + ": a valid pipe in block " + e.getKey() + ": " + java.util.Arrays.toString(p));
                    long ox = e.getKey().get(0) * 16, oy = e.getKey().get(1) * 16, oz = e.getKey().get(2) * 16;
                    for (int[] q : part.boxes())   // (its bore clear of every solid voxel)
                        for (long x = ox + q[0]; x < ox + q[3]; x++)
                            for (long y = oy + q[1]; y < oy + q[4]; y++)
                                for (long z = oz + q[2]; z < oz + q[5]; z++)
                                    if (CableRoutePropertyTest.voxel(w, x, y, z) && !underPort(x, y, z, bore / 2, na, nb))
                                        fail(what + ": a pipe's bore in a solid voxel at " + x + "," + y + "," + z + ", piece " + java.util.Arrays.toString(p) + " in block " + e.getKey() + "; route " + na + " via " + nw + " to " + nb + ": " + pts.stream().map(java.util.Arrays::toString).toList());
                }
            found++;
            if (portA) ports++;
            if (!nw.isEmpty()) withWaypoints++;
            if (portB) toPort++;
        }
        String cov = "found " + found + ", from ports " + ports + ", with waypoints " + withWaypoints + ", to ports " + toPort;
        System.out.println("pipe routes: " + cov);
        assertTrue(found >= 2000 && ports > 100 && withWaypoints > 50 && toPort > 50, cov);
    }
}
