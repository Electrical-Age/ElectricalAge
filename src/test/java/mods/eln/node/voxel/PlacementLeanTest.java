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
