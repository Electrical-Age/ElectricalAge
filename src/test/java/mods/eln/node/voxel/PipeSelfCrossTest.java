package mods.eln.node.voxel;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
                continue;
            }
            crossed++;
            assertTrue(t.searches.size() <= 2, what);
            if (t.searches.size() == 2) {
                first += t.ns.get(0);
                second += t.ns.get(1);
                most = Math.max(most, t.ns.get(1));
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
            assertNull(PipeRouter.replay(s.sp(), s.bore(), s.start(), s.waypoints(), s.end(), t.answer.path()), what);
            // (the first leg is as it was)
            PipeRouter.End w = s.waypoints().getFirst();
            assertEquals(upTo(a.path(), w), upTo(t.answer.path(), w), what);
        }
        String found = routes + " routes, " + crossed + " crossed themselves, " + round + " of them went round; the others: " + not;
        System.out.printf("pipe self-crossing: %s; first search %.1f ms, second %.1f ms, %.1f at most%n", found, first / 1e6 / crossed, second / 1e6 / crossed, most / 1e6);
        // (a change meant to alter pipe routes records the new line here)
        assertEquals("5691 routes, 839 crossed themselves, 634 of them went round; the others: {crosses again=23, no path on leg N=182}", found);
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

    /** A search whose route was left for a fault at a join (JoinLoop) counts no more: the legs that give way are the next's. */
    @Test
    void theLegsOfASearchBeforeAFaultAreForgotten() {
        PipeRouter.Space open = (x0, y0, z0, x1, y1, z1) -> y0 < 0;
        List<long[]> one = List.of(new long[]{8, 4, 40}, new long[]{104, 4, 40});
        List<long[]> two = List.of(one.get(0), one.get(1), new long[]{104, 4, 88});
        List<long[]> back = List.of(one.get(0), one.get(1), two.get(2), new long[]{56, 4, 88}, new long[]{56, 4, 8});
        PipeLegs own = new PipeLegs(PipeSpec.IRON);
        own.of(open, one);
        own.of(open, back);
        own.afresh();
        assertSame(open, own.of(open, one));
        assertSame(open, own.of(open, two));
        assertEquals(JoinLoop.Next.AGAIN, own.next(new RoutePlacer.Routed<>(null, 0, back)));
        assertSame(open, own.of(open, one));   // (the leg after it crossed nothing)
        assertNotSame(open, own.of(open, two));
    }

    /** A port's jog onto the lattice is part of the route's first leg, in the way as the rest of it. */
    @Test
    void theJogFromAPortIsInTheWay() {
        PipeRouter.Space open = (x0, y0, z0, x1, y1, z1) -> x0 < 0;
        List<List<long[]>> befores = new ArrayList<>();
        PipeRouter.route(open, 4, new PipeRouter.End(16, 22, 24, 5), List.of(at(56, 24, 24)), at(56, 24, 88), PipeRoutePropertyTest.NO_BUDGET, (s, before) -> {
            befores.add(before);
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
}
