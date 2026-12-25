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

    /** The thermal cable (4 x 4) round two outer corners a block apart, as the router found it on a random world (the
     *  flaky seed of thickCablesRoutesAreLaid): its knuckles' ends lie a cable's thickness off the runs they join, past
     *  3 voxels; the lay takes it. */
    @Test
    void aThickCableRoundTwoCloseCornersPasses() {
        List<CableRouter.Step> r = List.of(new CableRouter.Step(8, 32, 88, 0, false), new CableRouter.Step(8, 32, 96, 0, false),
            new CableRouter.Step(8, 32, 96, 3, false), new CableRouter.Step(8, 44, 96, 3, false), new CableRouter.Step(80, 44, 96, 3, false),
            new CableRouter.Step(80, 44, 96, 4, true), new CableRouter.Step(80, 44, 104, 4, false), new CableRouter.Step(80, 56, 104, 4, false),
            new CableRouter.Step(80, 56, 104, 0, true), new CableRouter.Step(96, 56, 104, 0, false), new CableRouter.Step(96, 56, 104, 5, true),
            new CableRouter.Step(96, 64, 104, 5, false), new CableRouter.Step(96, 64, 104, 0, true), new CableRouter.Step(104, 64, 104, 0, false));
        assertFalse(RouteGeometry.selfIntersects(r));
        assertNull(Laying.checkAlone(CablePart.tierOf("Copper Thermal Cable"), null, r));
    }

    static CableRouter.Step s(long x, long y, long z, int a, boolean outer) {
        return new CableRouter.Step(x, y, z, a, outer);
    }

    /** A 16 mm² cable (3 x 2) with a 2-voxel jog before it turns up a wall: its cable overlaps only at the bend's joints;
     *  laid (found on a random world). */
    @Test
    void aTightBendOfAWideCablePasses() {
        List<CableRouter.Step> r = List.of(s(8, 16, 8, 0, false), s(18, 16, 8, 0, false), s(18, 16, 40, 0, false), s(16, 16, 40, 0, false),
            s(16, 16, 40, 4, false), s(16, 24, 40, 4, false), s(16, 24, 40, 0, true), s(8, 24, 40, 0, false));
        assertNull(Laying.checkAlone(CablePart.tierOf("Low Voltage Cable"), new CableSpec(8, 0), r));
    }

    /** The thermal cable (4 wide) down a wall, out 2 voxels and jogging 2 back under itself: its cable runs over itself;
     *  refused (found on a random world: the documented exception, #687). */
    @Test
    void aThickCableJoggingUnderItselfIsRefused() {
        List<CableRouter.Step> r = List.of(s(24, 64, 104, 0, false), s(16, 64, 104, 0, false), s(16, 64, 104, 5, true), s(16, 48, 104, 5, false),
            s(16, 48, 104, 0, false), s(10, 48, 104, 0, false), s(10, 48, 80, 0, false), s(10, 48, 80, 3, true), s(10, 32, 80, 3, false),
            s(10, 32, 80, 0, true), s(10, 32, 82, 0, false), s(8, 32, 82, 0, false), s(8, 32, 24, 0, false));
        assertTrue(RouteGeometry.sweptOverlaps(r, 4, 4));
        String why = Laying.checkAlone(CablePart.tierOf("Copper Thermal Cable"), null, r);
        assertNotNull(why);
        assertTrue(why.startsWith("the route crosses itself"), why);
    }

    private static String pipe(PipeSpec spec, long[]... pts) {
        PipePlacer.Pieces p = PipePlacer.pieces(spec, List.of(pts), List.of());
        assertEquals(1, p.parts().size(), "all in one block");
        return Laying.checkAlone(p.at(), p.parts());
    }

    private static long[] p(long x, long y, long z) {
        return new long[]{x, y, z};
    }

    /** A pipe turning round inside one block is one piece: over itself it is refused like two; its bends lie over none. */
    @Test
    void aPipesLoopInsideABlockIsRefused() {
        String why = pipe(PipeSpec.IRON, p(4, 4, 8), p(12, 4, 8), p(12, 4, 12), p(8, 4, 12), p(8, 4, 4));
        assertEquals("the route crosses itself at 0, 0, 0", why);
        for (PipeSpec spec : List.of(PipeSpec.IRON, PipeSpec.LARGE_ALLOY)) {
            assertNotNull(pipe(spec, p(4, 4, 8), p(12, 4, 8), p(12, 4, 12), p(8, 4, 12), p(8, 4, 8)));   // (ends on itself)
            assertNull(pipe(spec, p(4, 4, 8), p(12, 4, 8), p(12, 4, 12), p(4, 4, 12)));   // (back beside itself)
            assertNull(pipe(spec, p(0, 4, 8), p(4, 4, 8), p(4, 4, 9), p(0, 4, 9)));   // (to a port beside its own)
            assertNull(pipe(spec, p(9, 0, 7), p(9, 4, 7), p(9, 4, 8), p(8, 4, 8), p(12, 4, 8), p(12, 4, 12)));   // (a jog, and back over it)
        }
        assertNull(pipe(PipeSpec.LARGE_ALLOY, p(4, 4, 8), p(8, 4, 8), p(8, 4, 12), p(12, 4, 12)));
        assertNull(pipe(PipeSpec.LARGE_ALLOY, p(4, 4, 4), p(8, 4, 4), p(8, 4, 8), p(12, 4, 8), p(12, 4, 12)));
        assertNull(pipe(PipeSpec.LARGE_ALLOY, p(4, 4, 4), p(8, 4, 4), p(8, 8, 4), p(8, 8, 8), p(12, 8, 8)));
    }
}
