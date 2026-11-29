package mods.eln.node.voxel;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Routes to a pin in mid-air (plan #653; Baughn 2026-11-29, Q3 (c): a pin counts as a support for the air limit) among
 * many surfaces: a field of pillars round a pin 18 voxels over the floor. A route that can't stay on supports can't
 * end there, so the router doesn't spend its time budget on the supports-only search first (a client test's pressure
 * valve beside a pillar got "too far or tangled": that search had used the whole budget).
 */
public class RouterPinTest {
    static Set<List<Long>> pillars() {
        Set<List<Long>> s = CableRouterTest.floor(-12, 12, -12, 12);
        for (long x = -12; x <= 12; x += 2)
            for (long z = -12; z <= 12; z += 2)
                if (Math.abs(x) + Math.abs(z) > 2) for (long y = 0; y < 4; y++) s.add(List.of(x, y, z));
        return s;
    }

    @Test
    void routesToAMidAirPinAmongPillarsWithinASmallBudget() {
        var space = CableRouterTest.world(pillars());
        var start = new CableRouter.End(1 * 16 + 8, 0, -1 * 16 + 8, 0, -1);   // (on the floor, between pillars)
        var pin = new CableRouter.End(8, 18, 8, -1, 1, true);   // (18 voxels over the floor at block (0, 0, 0), arrived at going up)
        long t0 = System.nanoTime();
        var r = CableRouter.route(space, RouteKind.cable(0, null), start, List.of(), pin, PipeRouter.TIME_BUDGET_MS);
        System.out.println("pin among pillars: " + (r.error == null ? r.length() + " voxels" : r.error) + " in " + (System.nanoTime() - t0) / 1_000_000 + " ms");
        assertNull(r.error);
        assertFalse(Router.LAST_SUPPORT_PASS.get(), "no supports-only search first for an end in mid-air");
        // (an end on the floor still gets it: it is the fast one there)
        CableRouter.route(space, RouteKind.cable(0, null), start, List.of(), CableRouterTest.onFloor(0, 0), PipeRouter.TIME_BUDGET_MS);
        assertTrue(Router.LAST_SUPPORT_PASS.get(), "the supports-only search first for an end on the floor");
    }
}
