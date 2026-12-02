package mods.eln.node.voxel;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The constrained end's flood (SurfaceRouter.refuted) proves what it says: when it runs out of states the leg's search,
 * run to its end, finds no route either. On random little worlds (blocks and slabs, cables up walls, off edges, through
 * the air) both ways round, and on an island out of reach, which it still refutes.
 */
public class FloodProofTest {
    static final RouteKind LV = RouteKind.cable("cable", 2, 1);

    @Property(tries = 120, seed = "687120")
    void aRefutedLegHasNoRoute(@ForAll long seed, @ForAll @IntRange(min = 0, max = 6) int ax, @ForAll @IntRange(min = 0, max = 6) int az,
                               @ForAll @IntRange(min = 0, max = 6) int bx, @ForAll @IntRange(min = 0, max = 6) int bz) {
        int[][][] w = CableRoutePropertyTest.world(seed);
        CableRouter.Space space = CableRoutePropertyTest.space(w);
        CableRouter.End a = CableRoutePropertyTest.top(w, ax, az), b = CableRoutePropertyTest.top(w, bx, bz);
        if (a == null || b == null || Router.sameSpot(a.x(), a.y(), a.z(), b.x(), b.y(), b.z())) return;
        for (CableRouter.End[] e : new CableRouter.End[][]{{a, b}, {b, a}})
            if (SurfaceRouter.refutedForTests(space, LV, e[0], e[1]))
                assertNotEquals("route", SurfaceRouter.uncappedForTests(space, LV, e[0], e[1]), "refuted, yet the search finds a route " + e[0] + " -> " + e[1]);
    }

    /** A floor, and an island (a block) three blocks off its edge (past the two-block air allowance). */
    @Test
    void anIslandOutOfReachIsRefuted() {
        Set<List<Long>> s = new HashSet<>(CableRouterTest.floor(0, 4, -2, 2));
        s.addAll(CableRouterTest.floor(8, 8, 0, 0));
        CableRouter.Space space = CableRouterTest.world(s);
        CableRouter.End a = CableRouterTest.onFloor(1, 0), b = CableRouterTest.onFloor(8, 0);
        boolean ref = SurfaceRouter.refutedForTests(space, LV, a, b);
        assertTrue(ref, () -> "the island is refuted at once (flood " + SurfaceRouter.lastFloodForTests() + ")");
        assertNull(SurfaceRouter.uncappedForTests(space, LV, a, b), "and has no route");
        assertNotNull(CableRouter.route(space, LV, a, List.of(), b, 5000).error, "the route says so");
    }

    /** Two blocks off the edge (within the allowance): not refuted, routed. */
    @Test
    void anIslandWithinReachIsNot() {
        Set<List<Long>> s = new HashSet<>(CableRouterTest.floor(0, 4, -2, 2));
        s.addAll(CableRouterTest.floor(7, 9, -1, 1));
        CableRouter.Space space = CableRouterTest.world(s);
        CableRouter.End a = CableRouterTest.onFloor(1, 0), b = CableRouterTest.onFloor(9, 0);
        assertFalse(SurfaceRouter.refutedForTests(space, LV, a, b));
        assertNull(CableRouter.route(space, LV, a, List.of(), b, 5000).error);
    }
}
