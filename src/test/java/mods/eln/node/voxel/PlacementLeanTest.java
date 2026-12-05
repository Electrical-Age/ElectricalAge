package mods.eln.node.voxel;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A placement's search grown leaning toward where the player looks (Placement.grow's lean: A* order on Manhattan's
 * heuristic, consistent) still answers every aim at the least cost, toward the lean and away from it.
 */
public class PlacementLeanTest {
    static final RouteKind LV = RouteKind.cable("cable", 2, 1);

    @Test
    void aLeaningTreeAnswersAtTheLeastCost() {
        Set<List<Long>> s = new HashSet<>(CableRouterTest.floor(-8, 8, -8, 8));
        for (long z = -3; z <= 3; z++) for (long y = 0; y < 2; y++) s.add(List.of(2L, y, z));
        CableRouter.Space space = RouteCacheCoverTest.below(CableRouterTest.world(s), 12);   // (no wires: a floor isn't one)
        CableRouter.End a = CableRouterTest.onFloor(0, 0);
        for (CableRouter.End b : List.of(CableRouterTest.onFloor(6, 1), CableRouterTest.onFloor(-6, -5), CableRouterTest.onFloor(1, 7))) {
            CableRouter.Result fresh = SurfaceRouter.route(space, LV, a, List.of(), b, 5000, null, null);
            assertNull(fresh.error);
            long want = SurfaceRouter.LAST_COST.get();
            SurfaceRouter.Placement p = new SurfaceRouter.Placement(space, LV, null, a, a.attach(), -1, 0, true);
            p.begin();
            for (int i = 0; i < 4; i++) p.grow(5000, System.nanoTime() + 2_000_000_000L, new long[]{7 * 16 + 8, 0, 8});
            CableRouter.Result r = p.answer(b, System.nanoTime() + 5_000_000_000L, null);
            if (r == null) r = p.answer(b, System.nanoTime() + 5_000_000_000L, null);
            assertNotNull(r, p.why);
            assertNull(r.error, r.error);
            assertEquals(want, SurfaceRouter.LAST_COST.get(), "the least cost to " + b);
        }
    }

    /** Aims 1-2 blocks from a start on a cable (its join: the world asked uncached near it), among pillars, over a tree
     *  grown to its cap: each is answered at the least cost, as a search of its own finds it (scanAir only re-walks
     *  states that could beat the settled answer; Baughn's slow near aims, 2026-12-05). */
    @Test
    void nearAimsOverAFullTreeAnswerAtTheLeastCost() {
        Set<List<Long>> s = new HashSet<>(CableRouterTest.floor(-20, 20, -20, 20));
        for (long x = -20; x <= 20; x += 3)
            for (long z = -20; z <= 20; z += 3) if (Math.abs(x) + Math.abs(z) > 2) for (long y = 0; y < 3; y++) s.add(List.of(x, y, z));
        CableRouter.Space space = RouteCacheCoverTest.below(CableRouterTest.world(s), 5);
        CableRouter.End a = CableRouterTest.onFloor(0, 0);
        SurfaceRouter.Placement p = new SurfaceRouter.Placement(space, LV, new RouteCache(), a, a.attach(), -1, 0, true);
        p.setSpace(space, space, List.of(new long[]{a.x(), a.y(), a.z()}));
        p.begin();
        while (p.grow(20_000, System.nanoTime() + 5_000_000_000L, new long[]{15 * 16, 0, 15 * 16})) ;
        int answered = 0;
        for (long bx = -2; bx <= 2; bx++)
            for (long bz = -2; bz <= 2; bz++) {
                if (bx == 0 && bz == 0) continue;
                CableRouter.End b = CableRouterTest.onFloor(bx, bz);
                CableRouter.Result fresh = SurfaceRouter.route(space, LV, a, List.of(), b, 5000, null, null);
                long want = fresh.error == null ? SurfaceRouter.LAST_COST.get() : -1;
                CableRouter.Result r = p.answer(b, System.nanoTime() + 5_000_000_000L, null);
                if (r == null) continue;   // (the caller's own search answers it)
                if (fresh.error != null) {
                    assertNotNull(r.error, "no route to " + b + " by a search of its own, but the tree gave one");
                    continue;
                }
                assertNull(r.error, b + ": " + r.error);
                assertEquals(want, SurfaceRouter.LAST_COST.get(), "the least cost to " + b);
                answered++;
            }
        assertTrue(answered >= 12, "most aims answered from the tree: " + answered);
    }

    /** Random rough ground (holes, steps, pillars): every aim within the air allowance of the start answered from a
     *  full tree at the least cost a search of its own finds. */
    @Test
    void roughGroundAimsAnswerAtTheLeastCost() {
        int answered = 0;
        for (int seed = 1; seed <= 6; seed++) {
            java.util.Random rnd = new java.util.Random(seed);
            Set<List<Long>> s = new HashSet<>();
            for (long x = -10; x <= 10; x++)
                for (long z = -10; z <= 10; z++) {
                    if (Math.abs(x) + Math.abs(z) > 1 && rnd.nextInt(5) == 0) continue;   // (a hole: no floor)
                    s.add(List.of(x, -1L, z));
                    int up = Math.abs(x) + Math.abs(z) <= 1 ? 0 : rnd.nextInt(7) < 2 ? 1 + rnd.nextInt(3) : 0;
                    for (long y = 0; y < up; y++) s.add(List.of(x, y, z));
                }
            CableRouter.Space space = RouteCacheCoverTest.below(CableRouterTest.world(s), 5);
            CableRouter.End a = CableRouterTest.onFloor(0, 0);
            SurfaceRouter.Placement p = new SurfaceRouter.Placement(space, LV, new RouteCache(), a, a.attach(), -1, 0, true);
            p.begin();
            while (p.grow(20_000, System.nanoTime() + 5_000_000_000L, new long[]{8 * 16, 0, 8 * 16})) ;
            for (long bx = -3; bx <= 3; bx++)
                for (long bz = -3; bz <= 3; bz++) {
                    if (s.contains(List.of(bx, 0L, bz)) || !s.contains(List.of(bx, -1L, bz)) || bx == 0 && bz == 0) continue;
                    CableRouter.End b = CableRouterTest.onFloor(bx, bz);
                    CableRouter.Result fresh = SurfaceRouter.route(space, LV, a, List.of(), b, 5000, null, null);
                    if (fresh.error != null) continue;
                    long want = SurfaceRouter.LAST_COST.get();
                    CableRouter.Result r = p.answer(b, System.nanoTime() + 5_000_000_000L, null);
                    if (r == null) continue;
                    assertNull(r.error, "seed " + seed + " " + b + ": " + r.error);
                    assertEquals(want, SurfaceRouter.LAST_COST.get(), "seed " + seed + ": the least cost to " + b);
                    answered++;
                }
        }
        assertTrue(answered >= 40, "aims answered from the tree: " + answered);
    }

    /** A growth slice whose time runs out doesn't end the growth: the next slice goes on (a client's tree grew one
     *  slice and stopped). */
    @Test
    void growthGoesOnPastASliceOutOfTime() {
        Set<List<Long>> s = new HashSet<>(CableRouterTest.floor(-8, 8, -8, 8));
        CableRouter.Space space = RouteCacheCoverTest.below(CableRouterTest.world(s), 12);
        SurfaceRouter.Placement p = new SurfaceRouter.Placement(space, LV, null, CableRouterTest.onFloor(0, 0), 0, -1, 0, true);
        p.begin();
        boolean more = true;
        int calls = 0;
        while (more && calls < 200) {
            more = p.grow(1_000_000, System.nanoTime() + 200_000L);   // (0.2 ms a slice: out of time at once)
            calls++;
        }
        assertTrue(calls > 3, "it went on past the first slice out of time (" + calls + " slices)");
        assertTrue(p.stats().startsWith("") && !p.stats().startsWith("0 "), p.stats());
    }
}
