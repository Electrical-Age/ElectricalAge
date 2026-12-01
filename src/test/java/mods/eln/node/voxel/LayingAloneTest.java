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
}
