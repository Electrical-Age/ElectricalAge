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

    /** The search finds the very routes it found when this was recorded (2026-12-25), with as
     *  many states expanded. A change meant to alter pipe routes records the new lines here. */
    @Test
    void theSearchFindsTheSameRoutes() throws Exception {
        String tops = Scenes.TOPS.digest(), ports = Scenes.PORTS.digest();
        assertAll(() -> assertEquals("2226 found, 27504544 expanded, 0aac5c99864b3188edd29cbf", tops, "ports on tops and free points"),
            () -> assertEquals("2821 found, 26328580 expanded, 814ed4c5d8d3b28ec231f085", ports, "machines' ports, off the lattice too"));
    }

    static RouteKind kind(Scene s) {
        return RouteKind.pipe("pipe", s.bore());
    }

    static List<Found> found() {
        List<Found> out = new ArrayList<>();
        for (Batch b : List.of(Scenes.TOPS, Scenes.PORTS)) for (Found f : b.routes()) if (f.r().error == null) out.add(f);
        return out;
    }

    static long[] plus(long[] p, int d, int n) {
        int[] v = CableRouter.DV[d];
        return new long[]{p[0] + v[0] * (long) n, p[1] + v[1] * (long) n, p[2] + v[2] * (long) n};
    }

    /** The replay (Router.replayFree) takes every route the search finds, and it comes back from the wire as it went (a
     *  client's click: RouteSync.readPoints). */
    @Test
    void theReplayTakesEveryRouteFound() throws java.io.IOException {
        int n = 0, jogs = 0, shortLegs = 0;
        for (Found f : found()) {
            Scene s = f.s();
            assertNull(Router.replayFree(s.sp(), kind(s), s.start(), s.waypoints(), s.end(), f.r().points), () -> "case " + f.c() + " " + s.text(f.r()));
            assertEquals(RouteSyncStepsTest.text(f.r().points), RouteSyncStepsTest.text(RouteSyncStepsTest.pipeBack(f.r().points)));
            n++;
            if (Router.jog(s.sp(), kind(s), s.start()) != null || Router.jog(s.sp(), kind(s), s.end()) != null) jogs++;
            for (int i = 1; i < s.waypoints().size(); i++) {
                PipeRouter.End a = s.waypoints().get(i - 1), b = s.waypoints().get(i);
                if (Math.abs(a.x() - b.x()) + Math.abs(a.y() - b.y()) + Math.abs(a.z() - b.z()) == 4) shortLegs++;
            }
        }
        String cov = n + " routes, " + jogs + " from or to a port off the lattice, " + shortLegs + " legs of one step";
        System.out.println("pipe replay: " + cov);
        assertTrue(n > 5000 && jogs > 1000 && shortLegs > 50, cov);
    }

    /** Put a way round after point i of a route, back on it at its last point (maybe the route's next). */
    static void detour(List<long[]> pts, int i, long[]... by) {
        if (java.util.Arrays.equals(by[by.length - 1], pts.get(i + 1))) pts.remove(i + 1);
        pts.addAll(i + 1, List.of(by));
    }

    /** What the changed routes were refused for, by the change. */
    static final class Refusals {
        final java.util.Map<String, java.util.Map<String, Integer>> by = new java.util.TreeMap<>();

        /** The changed route must be refused. */
        void refused(String change, Found f, PipeRouter.Space sp, PipeRouter.End start, List<PipeRouter.End> wps, PipeRouter.End end, List<long[]> pts) {
            String why = Router.replayFree(sp, kind(f.s()), start, wps, end, pts);
            assertNotNull(why, () -> change + ", case " + f.c() + " " + f.s().text(f.r()) + "; changed: " + start + " via " + wps + " to " + end + ": "
                + pts.stream().map(java.util.Arrays::toString).toList());
            by.computeIfAbsent(change, k -> new java.util.TreeMap<>()).merge(why, 1, Integer::sum);
        }

        void refused(String change, Found f, List<long[]> pts) {
            refused(change, f, f.s().sp(), f.s().start(), f.s().waypoints(), f.s().end(), pts);
        }

        /** The change was refused for this reason at least n times. */
        void mostly(String change, String why, int n) {
            int k = by.getOrDefault(change, java.util.Map.of()).getOrDefault(why, 0);
            assertTrue(k >= n, change + ": \"" + why + "\" " + k + " times: " + by.get(change));
        }
    }

    /** A route changed at one point so that it breaks one part of the rule is refused, for that part. */
    @Test
    void theReplayRefusesARouteThatBreaksTheRule() {
        Refusals t = new Refusals();
        Random r = new Random(3333);
        for (Found f : found()) {
            Scene s = f.s();
            List<long[]> pts = f.r().points;
            int n = pts.size();
            if (n < 2) continue;
            int first = PipeRouter.dirOf(pts.get(0), pts.get(1)), last = PipeRouter.dirOf(pts.get(n - 2), pts.get(n - 1));
            List<long[]> q = new ArrayList<>(pts);
            q.set(0, plus(pts.get(0), first, 1));
            t.refused("starts beside the start", f, q);
            q = new ArrayList<>(pts);
            q.remove(n - 1);
            long[] short4 = plus(pts.get(n - 1), last, -4);
            if (!java.util.Arrays.equals(short4, q.get(n - 2))) q.add(short4);
            t.refused("ends short of the end", f, q);
            q = new ArrayList<>(pts);
            q.add(plus(pts.get(n - 1), last, 4));
            t.refused("goes on past the end", f, q);

            // the plan's ends and waypoints, not the route's
            List<long[]> head = Router.jog(s.sp(), kind(s), s.start()), tail = Router.jog(s.sp(), kind(s), s.end());
            // (with a waypoint on the start the first leg is no step, and the search too leaves any way)
            boolean wpAtStart = !s.waypoints().isEmpty() && at(pts.get(0), s.waypoints().get(0));
            if (head == null && !wpAtStart) t.refused("leaves the port another way", f, s.sp(), new PipeRouter.End(s.start().x(), s.start().y(), s.start().z(),
                (first + 1 + r.nextInt(5)) % 6), s.waypoints(), s.end(), pts);
            if (tail == null) t.refused("ends in the port another way", f, s.sp(), s.start(), s.waypoints(), new PipeRouter.End(s.end().x(), s.end().y(), s.end().z(),
                ((last ^ 1) + 1 + r.nextInt(5)) % 6), pts);
            PipeRouter.End off = inAir(s.w(), r);
            boolean on = off == null;
            for (int i = 1; i < n && !on; i++) on = PipeRouterTest.between(pts.get(i - 1), pts.get(i), off);
            if (!on) {
                List<PipeRouter.End> wps = new ArrayList<>(s.waypoints());
                wps.add(r.nextInt(wps.size() + 1), off);
                t.refused("misses a waypoint", f, s.sp(), s.start(), wps, s.end(), pts);
            }

            // a port off the lattice: a lattice step further out before going across
            if (head != null) {
                int d = s.start().dir();
                q = new ArrayList<>(List.of(pts.get(0)));
                for (int i = 1; i < head.size(); i++) q.add(plus(head.get(i), d, 4));
                q.add(head.get(head.size() - 1));
                t.refused("another jog out", f, q);
            }
            if (tail != null) {
                int d = s.end().dir();
                q = new ArrayList<>(pts);
                for (int i = tail.size() - 1; i > 0; i--) q.remove(q.size() - 1);   // (its port and the jog's points but the last, or the straight run into it)
                long[] in = tail.get(tail.size() - 1);
                if (!java.util.Arrays.equals(q.get(q.size() - 1), in)) q.add(in);
                for (int i = tail.size() - 1; i > 0; i--) q.add(plus(tail.get(i), d, 4));
                q.add(pts.get(n - 1));
                t.refused("another jog in", f, q);
            }

            // at a corner between the jogs
            List<Integer> corners = new ArrayList<>();
            for (int i = head == null ? 1 : head.size(); i < n - (tail == null ? 1 : tail.size()); i++) corners.add(i);
            if (corners.isEmpty()) continue;
            int i = corners.get(r.nextInt(corners.size()));
            long[] c = pts.get(i);
            int in = PipeRouter.dirOf(pts.get(i - 1), c), out = PipeRouter.dirOf(c, pts.get(i + 1));
            q = new ArrayList<>(pts);
            q.set(i, plus(c, out, 1));
            t.refused("a corner moved", f, q);
            q = new ArrayList<>(pts);
            detour(q, i, plus(c, in, 2), plus(plus(c, in, 2), out, 4), plus(c, out, 4));
            t.refused("a bend off the lattice", f, q);
            q = new ArrayList<>(pts);
            q.set(i, plus(c, in, 4));
            q.add(i + 1, c);
            t.refused("doubles back", f, q);
            int side = -1;
            for (int d = 0; d < 6; d++) if (CableRouter.axis(d) != CableRouter.axis(in) && CableRouter.axis(d) != CableRouter.axis(out)) side = d;
            int a = CableRouter.axis(side), k = (int) (16 - Math.floorMod(c[a], 16));   // (to the block's face)
            q = new ArrayList<>(pts);
            detour(q, i, plus(c, side, k), plus(plus(c, side, k), out, 4), plus(c, out, 4));
            t.refused("runs in a face", f, q);
            // a voxel in the way of the next step
            long[] m = plus(c, out, 2);
            t.refused("a block on it since", f, (x0, y0, z0, x1, y1, z1) -> x0 <= m[0] && x1 > m[0] && y0 <= m[1] && y1 > m[1] && z0 <= m[2] && z1 > m[2]
                || s.sp().blocked(x0, y0, z0, x1, y1, z1), s.start(), s.waypoints(), s.end(), pts);
        }
        System.out.println("pipe replay refusals: " + t.by);
        t.mostly("starts beside the start", "doesn't begin at the start", 5000);
        t.mostly("ends short of the end", "doesn't reach the end", 500);
        t.mostly("goes on past the end", "runs on past the end", 5000);
        t.mostly("leaves the port another way", "doesn't leave the port straight out", 500);
        t.mostly("ends in the port another way", "doesn't end straight into the port", 500);
        t.mostly("misses a waypoint", "misses waypoint 1", 500);
        t.mostly("misses a waypoint", "misses waypoint 2", 100);
        t.mostly("another jog out", "doesn't leave the port straight out", 500);
        t.mostly("another jog in", "doesn't end straight into the port", 500);
        t.mostly("a corner moved", "a gap between points", 1000);
        t.mostly("a bend off the lattice", "bends off the lattice", 1000);
        t.mostly("doubles back", "doubles back", 500);
        t.mostly("runs in a face", "runs along a block's face", 200);
        t.mostly("a block on it since", "something is in the way", 1000);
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
