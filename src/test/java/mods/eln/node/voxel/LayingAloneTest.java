package mods.eln.node.voxel;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What the lay refuses of a route by itself (Laying.checkAlone): a route over itself (a run crossing another of its
 * runs, one ending on another's middle), not one meeting itself at its pieces' ends (turns, blocks entered, knuckles).
 */
public class LayingAloneTest {
    static CableRouter.Step st(long x, long y, long z) {
        return new CableRouter.Step(x, y, z, 0, false);
    }

    @Test
    void turnsAndBlocksPass() {
        assertNull(Laying.checkAlone(CableRouterTest.LV, null, List.of(st(8, 0, 8), st(56, 0, 8), st(56, 0, 40), st(24, 0, 40))));
    }

    @Test
    void aRunCrossingAnotherIsRefused() {
        String why = Laying.checkAlone(CableRouterTest.LV, null, List.of(st(8, 0, 8), st(56, 0, 8), st(56, 0, 40), st(40, 0, 40), st(40, 0, -24)));
        assertNotNull(why);
        assertTrue(why.startsWith("the route crosses itself"), why);
    }

    @Test
    void aRunEndingOnAnothersMiddleIsRefused() {
        String why = Laying.checkAlone(CableRouterTest.LV, null, List.of(st(8, 0, 8), st(56, 0, 8), st(56, 0, 24), st(40, 0, 24), st(40, 0, 8)));
        assertNotNull(why);
        assertTrue(why.startsWith("the route crosses itself"), why);
    }

    /** Thick cables up a step and over its edge (an inner corner, then an outer corner with its knuckle): HV 4 x 2, a
     *  16 mm² power cable, the thermal cable 4 x 4 are laid as routed. */
    @Test
    void thickCablesOverCornersPass() {
        java.util.Set<List<Long>> s = new java.util.HashSet<>(CableRouterTest.floor(-4, 8, -4, 4));
        s.add(List.of(3L, 0L, 0L));   // (a step: up its side, over its top edge, along its top)
        CableRouter.Space space = RouteCacheCoverTest.below(CableRouterTest.world(s), 12);
        CableRouter.End a = CableRouterTest.onFloor(0, 0), b = new CableRouter.End(3 * 16 + 8, 16, 8, 0, -1);
        int found = 0;
        for (Object[] c : new Object[][]{{CablePart.tierOf("High Voltage Cable"), null}, {CablePart.tierOf("Low Voltage Cable"), new CableSpec(8, 0)},
            {CablePart.tierOf("Copper Thermal Cable"), null}}) {
            int tier = (Integer) c[0];
            CableSpec spec = (CableSpec) c[1];
            CablePart.Tier t = CablePlacer.tierOf(tier, spec);
            CableRouter.Result r = SurfaceRouter.route(space, RouteKind.cable("cable", t.width(), t.height()), a, List.of(), b, 5000, null, null);
            if (r.error != null) continue;
            found++;
            assertNull(Laying.checkAlone(tier, spec, r.steps), t + ": " + r.steps);
        }
        assertTrue(found > 0, "some thick cable routes up the step");
    }
}
