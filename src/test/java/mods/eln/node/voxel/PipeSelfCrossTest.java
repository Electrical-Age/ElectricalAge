package mods.eln.node.voxel;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pipe routes that cross themselves, searched again with their earlier legs in the way (PipeLegs), over
 * PipeRoutePropertyTest's random little worlds: most find a way, one the lay takes and the server's gate too (its replay is
 * in the plain world). (SelfCrossTest: the cables'.)
 */
class PipeSelfCrossTest {
    /** A scene's route without joins as PipePlacer finds it: each search's in turn, and the answer. */
    private static final class Tries extends JoinLoop<List<long[]>> {
        final PipeRoutePropertyTest.Scene s;
        final PipeLegs own;
        final List<RoutePlacer.Routed<List<long[]>>> searches = new ArrayList<>();
        final List<Long> ns = new ArrayList<>();
        final RoutePlacer.Routed<List<long[]>> answer;

        Tries(PipeRoutePropertyTest.Scene s) {
            this(s, new PipeLegs(PipeSpec.ofTier(s.tier())));
        }

        private Tries(PipeRoutePropertyTest.Scene s, PipeLegs own) {
            super("pipe", false, own);
            this.s = s;
            this.own = own;
            answer = search();
        }

        @Override
        RoutePlacer.Routed<List<long[]>> route(boolean free, boolean onFace, boolean again) {
            long t = System.nanoTime();
            PipeRouter.Result r = PipeRouter.route(s.sp(), s.bore(), s.start(), s.waypoints(), s.end(), PipeRoutePropertyTest.NO_BUDGET, own);
            ns.add(System.nanoTime() - t);
            searches.add(r.error != null ? new RoutePlacer.Routed<>(r.error, 0, null) : new RoutePlacer.Routed<>(null, r.length(), r.points));
            return searches.getLast();
        }

        @Override
        boolean crosses(RoutePlacer.Routed<List<long[]>> r) {
            return false;
        }

        /** What the lay refuses of a route by itself, or null. */
        String alone(List<long[]> pts) {
            PipePlacer.Pieces p = PipePlacer.pieces(PipeSpec.ofTier(s.tier()), pts, List.of());
            return Laying.checkAlone(p.at(), p.parts());
        }
    }

    @Test
    void aRouteThatCrossesItselfIsSearchedAgain() {
        Random r = new Random(2222);
        int routes = 0, crossed = 0, round = 0;
        long first = 0, second = 0, most = 0;
        Map<String, Integer> not = new TreeMap<>();
        for (int c = 0; c < 6000; c++) {
            PipeRoutePropertyTest.Scene s = PipeRoutePropertyTest.portScene(r);
            if (s == null) continue;
            Tries t = new Tries(s);
            var a = t.searches.getFirst();
            String what = "case " + c + " " + s.text(new PipeRouter.Result(a.path(), a.error()));
            if (a.error() != null) {
                assertEquals(a.error(), t.answer.error(), what);
                continue;
            }
            routes++;
            if (t.alone(a.path()) == null) {
                assertEquals(1, t.searches.size(), what);
                assertSame(a.path(), t.answer.path(), what);
                assertFalse(doublesBack(a.path()), what);
                continue;
            }
            crossed++;
            assertTrue(t.searches.size() <= 2, what);
            if (t.searches.size() == 2) {
                first += t.ns.get(0);
                second += t.ns.get(1);
                most = Math.max(most, t.ns.get(1));
                // (only the legs that give way are searched again: the route is the one the whole of it would come to)
                int leg = t.own.start().leg();
                PipeRouter.Result all = PipeRouter.route(s.sp(), s.bore(), s.start(), s.waypoints(), s.end(), PipeRoutePropertyTest.NO_BUDGET,
                    (sp, at) -> at.leg() < leg ? sp : t.own.of(sp, at));
                assertEquals(all.error, t.searches.get(1).error(), what);
                if (all.error == null) assertEquals(points(all.points), points(t.searches.get(1).path()), what);
            }
            assertNull(t.answer.error(), what);
            if (t.answer.path() == a.path()) {   // (no way round: the first stands, and the lay refuses it)
                var b = t.searches.getLast();
                not.merge(t.searches.size() == 1 ? "one leg" : b.error() != null ? b.error().replaceAll("\\d+", "N") : "crosses again", 1, Integer::sum);
                continue;
            }
            round++;
            what += " now " + s.text(new PipeRouter.Result(t.answer.path(), null));
            assertNull(t.alone(t.answer.path()), what);
            assertFalse(doublesBack(t.answer.path()), what);
            assertNull(PipeRouter.replay(s.sp(), s.bore(), s.start(), s.waypoints(), s.end(), t.answer.path()), what);
            // (the first leg is as it was)
            PipeRouter.End w = s.waypoints().getFirst();
            assertEquals(upTo(a.path(), w), upTo(t.answer.path(), w), what);
        }
        String found = routes + " routes, " + crossed + " crossed themselves, " + round + " of them went round; the others: " + not;
        System.out.printf("pipe self-crossing: %s; first search %.1f ms, second %.1f ms, %.1f at most%n", found, first / 1e6 / crossed, second / 1e6 / crossed, most / 1e6);
        // (a change meant to alter pipe routes records the new line here)
        assertEquals("5628 routes, 1017 crossed themselves, 729 of them went round; the others: {crosses again=23, no path on leg N=264, one leg=1}", found);
    }

    /** Does a route run back over itself, a lattice step or more? (A port's jog may go back less.) */
    private static boolean doublesBack(List<long[]> pts) {
        for (int i = 2; i < pts.size(); i++) {
            long[] a = pts.get(i - 2), b = pts.get(i - 1), c = pts.get(i);
            if (PipeRouter.dirOf(b, c) == (PipeRouter.dirOf(a, b) ^ 1) && Math.min(length(a, b), length(b, c)) >= 4) return true;
        }
        return false;
    }

    private static long length(long[] a, long[] b) {
        return Math.abs(a[0] - b[0]) + Math.abs(a[1] - b[1]) + Math.abs(a[2] - b[2]);
    }

    /** A waypoint one lattice step from the last: the route goes round, not back over that step, and the gate refuses one
     *  that does. */
    @Test
    void aStepToAWaypointIsNotRunBackOver() {
        PipeRouter.Space open = (x0, y0, z0, x1, y1, z1) -> y0 < 0;
        PipeRouter.End start = at(8, 4, 40), end = at(72, 4, 8);
        List<PipeRouter.End> wps = List.of(at(72, 4, 40), at(72, 4, 44));
        for (PipeSpec spec : List.of(PipeSpec.IRON, PipeSpec.LARGE_ALLOY)) {
            PipeRouter.Result r = PipeRouter.route(open, spec.grid(), start, wps, end, PipeRoutePropertyTest.NO_BUDGET);
            assertNull(r.error);
            assertFalse(doublesBack(r.points), points(r.points).toString());
            assertNull(PipeRouter.replay(open, spec.grid(), start, wps, end, r.points));
            List<long[]> back = List.of(new long[]{8, 4, 40}, new long[]{72, 4, 40}, new long[]{72, 4, 44}, new long[]{72, 4, 8});
            assertEquals("doubles back", PipeRouter.replay(open, spec.grid(), start, wps, end, back));
        }
    }

    private static List<String> points(List<long[]> pts) {
        return pts.stream().map(java.util.Arrays::toString).toList();
    }

    /** The points of a route up to the first time it is at e. */
    private static List<String> upTo(List<long[]> pts, PipeRouter.End e) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < pts.size(); i++) {
            long[] p = pts.get(i), q = pts.get(Math.min(i + 1, pts.size() - 1));
            out.add(p[0] + " " + p[1] + " " + p[2]);
            boolean on = true;   // (on the way from p to q)
            long[] w = {e.x(), e.y(), e.z()};
            for (int a = 0; a < 3; a++) on &= Math.min(p[a], q[a]) <= w[a] && w[a] <= Math.max(p[a], q[a]);
            if (on) return out;
        }
        return out;
    }

    /** Only the legs from the first that crosses on give way: those before it stay, though one comes near its own start. */
    @Test
    void theLegsBeforeTheCrossingStay() {
        PipeRouter.Space open = (x0, y0, z0, x1, y1, z1) -> y0 < 0;
        // (out, a step back and on, home over the first leg)
        List<PipeRouter.End> wps = List.of(at(100, 4, 40), at(100, 4, 88), at(56, 4, 88));
        PipeRoutePropertyTest.Scene s = new PipeRoutePropertyTest.Scene(null, open, 0, at(8, 4, 40), wps, at(56, 4, 8));
        Tries t = new Tries(s);
        List<long[]> a = t.searches.getFirst().path(), b = t.answer.path();
        assertNotNull(t.alone(a));
        assertNull(t.alone(b));
        assertEquals(upTo(a, wps.get(2)), upTo(b, wps.get(2)));
        assertTrue(t.answer.length() > t.searches.getFirst().length());
    }

    /** A loop inside the block of an old pipe it joins, at its start or its finish, is a crossing too: searched again, and
     *  refused if that is the route. */
    @Test
    void aLoopInAJoinsBlockIsACrossing() {
        List<long[]> loop = List.of(new long[]{8, 4, 4}, new long[]{8, 4, 12}, new long[]{12, 4, 12}, new long[]{12, 4, 8}, new long[]{4, 4, 8}, new long[]{4, 4, 40});
        List<long[]> plain = List.of(loop.get(0), loop.get(1), new long[]{4, 4, 12}, loop.get(5));
        for (boolean finish : new boolean[]{false, true}) {
            long[] join = loop.get(0);
            for (List<long[]> pts : List.of(loop, plain)) {
                var r = new RoutePlacer.Routed<>(null, 0, finish ? pts.reversed() : pts, finish ? null : join, finish ? join : null);
                PipeLegs own = new PipeLegs(PipeSpec.IRON);
                own.of((x0, y0, z0, x1, y1, z1) -> false, new Router.LegStart(1, List.of(join), 5));
                assertEquals(pts == loop ? JoinLoop.Next.AGAIN : JoinLoop.Next.FINE, own.next(r));
                assertEquals(pts == loop ? "the route crosses itself at 0, 0, 0" : null, PipePlacer.ROUTE.layCheck(r, 0, PipeSpec.IRON));
                assertEquals(pts == loop ? "the route crosses itself at 0, 0, 0" : null, PipePlacer.pieces(PipeSpec.IRON, r.path(), PipePlacer.joins(r)).alone());
            }
        }
    }

    /** A search whose route was left for a fault at a join (JoinLoop) counts no more: the legs that give way are the next's. */
    @Test
    void theLegsOfASearchBeforeAFaultAreForgotten() {
        PipeRouter.Space open = (x0, y0, z0, x1, y1, z1) -> y0 < 0;
        List<long[]> one = List.of(new long[]{8, 4, 40}, new long[]{104, 4, 40});
        List<long[]> two = List.of(one.get(0), one.get(1), new long[]{104, 4, 88});
        List<long[]> back = List.of(one.get(0), one.get(1), two.get(2), new long[]{56, 4, 88}, new long[]{56, 4, 8});
        PipeLegs own = new PipeLegs(PipeSpec.IRON);
        Router.LegStart first = new Router.LegStart(1, one, 5), second = new Router.LegStart(2, two, 3);
        own.of(open, first);
        own.of(open, new Router.LegStart(2, back, 2));
        own.afresh();
        assertSame(open, own.of(open, first));
        assertSame(open, own.of(open, second));
        assertNull(own.start());
        assertEquals(JoinLoop.Next.AGAIN, own.next(new RoutePlacer.Routed<>(null, 0, back)));
        assertSame(second, own.start());   // (the leg after the first crossed nothing)
        assertNotSame(open, own.of(open, second));
        // (the world changed: every leg again)
        own.afresh();
        assertNull(own.start());
        assertNotSame(open, own.of(open, first));
    }

    /** An extra-large pipe sixty blocks out in a tunnel one block high, and back over itself: the search for a way round
     *  leaves the long legs before the crossing alone (a click's has 200 ms), and one that runs out of time says that. */
    @Test
    void aLongRoutesLegsThatStayAreNotSearchedAgain() {
        long[] asked = {0};
        PipeRouter.Space tunnel = (x0, y0, z0, x1, y1, z1) -> {
            asked[0]++;
            return y0 < 0 || y1 > 16;
        };
        List<PipeRouter.End> wps = List.of(at(968, 4, 40), at(968, 4, 88), at(488, 4, 88));
        PipeRouter.End start = at(8, 4, 40), end = at(488, 4, 8);
        PipeLegs own = new PipeLegs(PipeSpec.LARGE_ALLOY);
        int bore = PipeSpec.LARGE_ALLOY.grid();
        long t0 = System.nanoTime();
        PipeRouter.Result a = PipeRouter.route(tunnel, bore, start, wps, end, PipeRoutePropertyTest.NO_BUDGET, own);
        long t1 = System.nanoTime();
        long first = asked[0];
        assertEquals(JoinLoop.Next.AGAIN, own.next(new RoutePlacer.Routed<>(null, a.length(), a.points)));
        asked[0] = 0;
        long t2 = System.nanoTime();
        PipeRouter.Result b = PipeRouter.route(tunnel, bore, start, wps, end, PipeRoutePropertyTest.NO_BUDGET, own);
        System.out.printf("long pipe: first %d asked %.1f ms, second %d asked %.1f ms%n", first, (t1 - t0) / 1e6, asked[0], (System.nanoTime() - t2) / 1e6);
        assertNull(b.error);
        assertEquals(JoinLoop.Next.FINE, own.next(new RoutePlacer.Routed<>(null, b.length(), b.points)));
        assertEquals(upTo(a.points, wps.get(2)), upTo(b.points, wps.get(2)));
        assertTrue(asked[0] < first / 4, asked[0] + " of " + first);
        assertEquals(JoinLoop.Next.UNKNOWN, own.none(PipeRouter.route(tunnel, bore, start, wps, end, 0, own).error));
    }

    /** A port's jog onto the lattice is part of the route's first leg, in the way as the rest of it. */
    @Test
    void theJogFromAPortIsInTheWay() {
        PipeRouter.Space open = (x0, y0, z0, x1, y1, z1) -> x0 < 0;
        List<List<long[]>> befores = new ArrayList<>();
        PipeRouter.route(open, 4, new PipeRouter.End(16, 22, 24, 5), List.of(at(56, 24, 24)), at(56, 24, 88), PipeRoutePropertyTest.NO_BUDGET, (s, at) -> {
            befores.add(at.before());
            return s;
        });
        assertEquals(1, befores.size());
        assertEquals(List.of(16L, 22L, 24L), java.util.Arrays.stream(befores.getFirst().getFirst()).boxed().toList());
    }

    /** An end on the route's own first leg, or a port the leg lies in front of: no way round. */
    @Test
    void noWayRoundIsTheFirstRoute() {
        PipeRouter.Space open = (x0, y0, z0, x1, y1, z1) -> y0 < 0;
        for (PipeRouter.End end : List.of(at(56, 4, 36), new PipeRouter.End(56, 4, 32, 3))) {
            Tries t = new Tries(new PipeRoutePropertyTest.Scene(null, open, 0, at(8, 4, 36), List.of(at(100, 4, 36), at(100, 4, 88)), end));
            assertEquals(2, t.searches.size());
            // (told without a search: in the open it would go on to its limits, "too far or tangled")
            assertEquals("no path on leg 3", t.searches.getLast().error());
            assertSame(t.searches.getFirst(), t.answer);
            assertNotNull(t.alone(t.answer.path()));
        }
    }

    private static PipeRouter.End at(long x, long y, long z) {
        return new PipeRouter.End(x, y, z, -1);
    }

    /** A route a client may send: n points round a square of a voxel lattice step (side voxels), then on to end. */
    private static List<long[]> circling(long x, long z, int side, int n, long[] end) {
        List<long[]> pts = new ArrayList<>();
        for (int i = 0; i < n; i++) pts.add(new long[]{x + ((i + 1) / 2 % 2) * side, 4, z + (i / 2 % 2) * side});
        long[] l = pts.getLast();
        pts.add(new long[]{l[0], 4, end[2]});
        pts.add(end);
        return pts;
    }

    /**
     * A route as long as the wire takes that goes round and round one spot, by the router's rule: refused as one that crosses
     * itself, at the first place it does, not after comparing every turn with every other (millions: half a second of the
     * server's thread a click). One of as many pieces that doesn't cross itself is looked at block by block.
     */
    @Test
    void theLookForCrossingsIsBounded() {
        PipeRouter.Space open = (x0, y0, z0, x1, y1, z1) -> false;
        var mem = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        long[] end = {40, 4, 72};
        Map<String, List<long[]>> routes = new TreeMap<>();
        routes.put("inside a block", circling(4, 4, 4, 4062, end));
        routes.put("round the edge four blocks share", circling(12, 12, 8, 2000, end));
        for (var e : routes.entrySet()) {
            List<long[]> pts = e.getValue();
            long[] a = pts.getFirst();
            assertTrue(pts.size() <= PipePlacer.MAX_POINTS && new PipeRouter.Result(pts, null).length() <= PipePlacer.MAX_LENGTH, e.getKey());
            assertNull(PipeRouter.replay(open, 2, new PipeRouter.End(a[0], a[1], a[2], -1), List.of(), new PipeRouter.End(end[0], end[1], end[2], -1), pts), e.getKey());
            // (cut at a join at its start too: the join's piece is looked at apart)
            for (List<long[]> joins : List.of(List.<long[]>of(), List.of(a))) {
                if (!joins.isEmpty() && e.getKey().startsWith("round")) continue;   // (more pieces than one in the join's block: refused before)
                PipePlacer.Pieces cut = PipePlacer.pieces(PipeSpec.IRON, pts, joins);
                long before = mem.getCurrentThreadAllocatedBytes();
                String why = cut.alone();
                long kb = mem.getCurrentThreadAllocatedBytes() - before >> 10;
                assertTrue(why != null && why.startsWith("the route crosses itself at "), e.getKey() + ": " + why);
                // (each meeting found takes memory: with all of them hundreds of MB)
                assertTrue(kb < 4096, e.getKey() + ": " + kb + " KB");
            }
        }
        // (a staircase over a thousand blocks: no two of its pieces meet but at their ends)
        List<long[]> stairs = new ArrayList<>(List.of(new long[]{4, 4, 4}));
        for (int i = 0; i < 2000; i++) stairs.add(new long[]{4 + (i / 2 + 1) * 8L, 4, 4 + (i + 1) / 2 * 8L});
        PipePlacer.Pieces cut = PipePlacer.pieces(PipeSpec.IRON, stairs, List.of());
        long[] asked = {0};
        assertNull(Laying.checkAlone(new java.util.AbstractList<>() {
            @Override
            public net.minecraft.core.BlockPos get(int i) {
                asked[0]++;
                return cut.at().get(i);
            }

            @Override
            public int size() {
                return cut.at().size();
            }
        }, cut.parts()));
        assertTrue(cut.at().size() > 900 && asked[0] <= 10L * cut.at().size(), asked[0] + " looks at the blocks of " + cut.at().size() + " pieces");
    }
}
