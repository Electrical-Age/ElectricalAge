package mods.eln.node.voxel;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * SurfaceRouter.replay: the router's one move rule applied to a given route. Every route the search finds replays clean
 * at the cost the search paid; routes broken by hand are refused, saying why.
 */
public class SurfaceReplayTest {
    static final RouteKind LV = RouteKind.cable("cable", 2, 1);

    /** On CableRoutePropertyTest's random little worlds (blocks and slabs), a route between two tops replays clean. */
    @Property(tries = 300, seed = "687300")
    void everyRouteFoundReplaysClean(@ForAll long seed, @ForAll @IntRange(min = 0, max = 6) int ax, @ForAll @IntRange(min = 0, max = 6) int az,
                                     @ForAll @IntRange(min = 0, max = 6) int bx, @ForAll @IntRange(min = 0, max = 6) int bz,
                                     @ForAll @IntRange(min = -1, max = 6) int wx, @ForAll @IntRange(min = 0, max = 6) int wz) {
        int[][][] w = CableRoutePropertyTest.world(seed);
        CableRouter.Space space = CableRoutePropertyTest.space(w);
        CableRouter.End a = CableRoutePropertyTest.top(w, ax, az), b = CableRoutePropertyTest.top(w, bx, bz);
        if (a == null || b == null || Router.sameSpot(a.x(), a.y(), a.z(), b.x(), b.y(), b.z())) return;
        List<CableRouter.End> wps = new ArrayList<>();
        CableRouter.End wp = wx < 0 ? null : CableRoutePropertyTest.top(w, wx, wz);
        if (wp != null && !Router.sameSpot(wp.x(), wp.y(), wp.z(), a.x(), a.y(), a.z()) && !Router.sameSpot(wp.x(), wp.y(), wp.z(), b.x(), b.y(), b.z()))
            wps.add(wp);
        CableRouter.Result r = CableRouter.route(space, LV, a, wps, b, 5000);
        if (r.error != null) return;
        long cost = SurfaceRouter.LAST_COST.get();
        SurfaceRouter.Replay rp = SurfaceRouter.replay(space, LV, a, wps, b, r.steps);
        assertTrue(rp.ok(), "replay refused a found route: " + rp + " " + r.steps);
        assertEquals(cost, rp.cost(), "replay's cost");
        // (the lay takes a found route as it is, unless its runs truly cross: the router's legs and search keep no memory
        // of where the route has been, so now and then one crosses an earlier run of itself, which the lay refuses)
        if (!RouteGeometry.selfIntersects(r.steps))
            assertNull(Laying.checkAlone(CableRouterTest.LV, null, r.steps), "the lay takes a found route as it is: " + r.steps);
    }

    /** A floor at y -1 over x, z in [-6, 6], and a wall of two blocks at x 2, z -1..1. */
    static CableRouter.Space scene() {
        Set<List<Long>> s = new HashSet<>(CableRouterTest.floor(-6, 6, -6, 6));
        for (long z = -1; z <= 1; z++) for (long y = 0; y < 2; y++) s.add(List.of(2L, y, z));
        return CableRouterTest.world(s);
    }

    static CableRouter.Step st(long x, long y, long z, int attach) {
        return new CableRouter.Step(x, y, z, attach, false);
    }

    static final CableRouter.End A = new CableRouter.End(8, 0, 8, 0, -1), B = new CableRouter.End(8, 0, 4 * 16 + 8, 0, -1);

    static String why(List<CableRouter.Step> steps) {
        return why(scene(), A, B, steps);
    }

    static String why(CableRouter.Space s, CableRouter.End a, CableRouter.End b, List<CableRouter.Step> steps) {
        return SurfaceRouter.replay(s, LV, a, List.of(), b, steps).violation();
    }

    @Test
    void aStraightRunOnTheFloorIsLegal() {
        var rp = SurfaceRouter.replay(scene(), LV, A, List.of(), B, List.of(st(8, 0, 8, 0), st(8, 0, 72, 0)));
        assertTrue(rp.ok(), rp.toString());
        // (64 voxels; no block-entered charge: CableRouter.cell puts a point on a block boundary in the block the step
        // goes toward, so a straight run's steps never change block by that count)
        assertEquals(64 * SurfaceRouter.UNIT, rp.cost(), "64 voxels");
    }

    @Test
    void refusedWithTheRightReason() {
        // through the wall at x 2: a run along the floor through it
        CableRouter.End east = new CableRouter.End(4 * 16 + 8, 0, 8, 0, -1);
        assertEquals("something is in the way", why(scene(), A, east, List.of(st(8, 0, 8, 0), st(72, 0, 8, 0))));
        // off the floor's edge at x 6: 2 blocks of air past it
        Set<List<Long>> strip = new HashSet<>();
        for (long x = 0; x <= 2; x++) strip.add(List.of(x, -1L, 0L));
        for (long x = 6; x <= 8; x++) strip.add(List.of(x, -1L, 0L));
        CableRouter.End far = new CableRouter.End(7 * 16 + 8, 0, 8, 0, -1);
        assertEquals("too long in the air", why(CableRouterTest.world(strip), A, far, List.of(st(8, 0, 8, 0), st(7 * 16 + 8, 0, 8, 0))));
        // bent in the air: off the edge of a one-block strip, then a turn before landing
        Set<List<Long>> one = new HashSet<>();
        for (long x = 0; x <= 1; x++) one.add(List.of(x, -1L, 0L));
        one.add(List.of(2L, -1L, 1L));
        CableRouter.End bend = new CableRouter.End(2 * 16 + 8, 0, 16 + 8, 0, -1);
        assertEquals("bends in the air", why(CableRouterTest.world(one), A, bend,
            List.of(st(8, 0, 8, 0), st(36, 0, 8, 0), st(36, 0, 24, 0), st(40, 0, 24, 0))));
        // the wrong end: a route that stops short
        assertEquals("doesn't reach the end", why(List.of(st(8, 0, 8, 0), st(8, 0, 40, 0))));
        // a route that runs on past it
        assertEquals("runs on past the end", why(List.of(st(8, 0, 8, 0), st(8, 0, 88, 0))));
        // a gap: a diagonal jump
        assertEquals("a gap between steps", why(List.of(st(8, 0, 8, 0), st(24, 0, 40, 0), st(8, 0, 72, 0))));
        // off the lattice
        assertEquals("off the lattice", why(List.of(st(8, 0, 8, 0), st(8, 0, 41, 0), st(8, 0, 72, 0))));
        // along a block edge: a run on the line x = 16 (between two blocks)
        CableRouter.End onEdge = new CableRouter.End(16, 0, 8, 0, -1), farEdge = new CableRouter.End(16, 0, 72, 0, -1);
        assertEquals("runs along a block edge", why(scene(), onEdge, farEdge, List.of(st(16, 0, 8, 0), st(16, 0, 72, 0))));
        // not starting at the start
        assertEquals("doesn't begin at the start", why(List.of(st(10, 0, 8, 0), st(10, 0, 72, 0))));
    }

    /** Ends too far apart for a leg's box (its point index is an int): refused, not wrapped round. */
    @Test
    void endsTooFarApartAreRefused() {
        long far = 1L << 20;
        CableRouter.End a = new CableRouter.End(8, 0, 8, 0, -1), b = new CableRouter.End(far + 8, far, far + 8, 0, -1);
        var rp = SurfaceRouter.replay(scene(), LV, a, List.of(), b, List.of(st(8, 0, 8, 0), st(far + 8, 0, 8, 0), st(far + 8, 0, far + 8, 0)));
        assertFalse(rp.ok(), rp.toString());
        assertNotNull(SurfaceRouter.route(scene(), LV, a, List.of(), b, 1000, null, null).error);
    }

    /** A step on no face, an outer corner flag on a run: refused. */
    @Test
    void malformedStepsAreRefused() {
        assertEquals("a step on no face", why(List.of(st(8, 0, 8, 0), st(8, 0, 72, -1))));
        assertEquals("an outer corner on a run", why(List.of(st(8, 0, 8, 0), new CableRouter.Step(8, 0, 72, 0, true))));
    }

    /** Thick cables (HV 4 x 2, a 16 mm² power cable, the thermal cable 4 x 4) over the random little worlds' corners: the
     *  lay takes every route found as it is (its knuckles overlap the runs they join only near their ends), unless its
     *  runs truly cross. */
    @Property(tries = 400, seed = "687150")
    void thickCablesRoutesAreLaid(@ForAll long seed, @ForAll @IntRange(min = 0, max = 6) int ax, @ForAll @IntRange(min = 0, max = 6) int az,
                                  @ForAll @IntRange(min = 0, max = 6) int bx, @ForAll @IntRange(min = 0, max = 6) int bz, @ForAll @IntRange(min = 0, max = 2) int which) {
        int[][][] w = CableRoutePropertyTest.world(seed);
        CableRouter.Space space = CableRoutePropertyTest.space(w);
        CableRouter.End a = CableRoutePropertyTest.top(w, ax, az), b = CableRoutePropertyTest.top(w, bx, bz);
        if (a == null || b == null || Router.sameSpot(a.x(), a.y(), a.z(), b.x(), b.y(), b.z())) return;
        int tier = which == 0 ? CablePart.tierOf("High Voltage Cable") : which == 1 ? CablePart.tierOf("Low Voltage Cable") : CablePart.tierOf("Copper Thermal Cable");
        CableSpec spec = which == 1 ? new CableSpec(8, 0) : null;   // (16 mm²)
        CablePart.Tier t = CablePlacer.tierOf(tier, spec);
        RouteKind kind = RouteKind.cable("cable", t.width(), t.height());
        CableRouter.Result r = SurfaceRouter.route(space, kind, a, List.of(), b, 5000, null, null);
        if (r.error != null) return;
        // (the documented exception, #687: the router keeps no memory of where a route has been, so now and then one runs
        // over an earlier run of itself, a thick cable's short jog included; the lay refuses exactly those, and the
        // preview with it: Laying.checkAlone)
        String why = Laying.checkAlone(tier, spec, r.steps);
        // (a route whose runs cross is refused; one refused has its cable over itself somewhere, between runs not next to
        // each other: never a route that isn't; between the two, a tight bend whose cable overlaps at its joints, either
        // may be right, and the lay takes those it can lay, as the voxel block would)
        if (RouteGeometry.selfIntersects(r.steps)) assertNotNull(why, "a route whose runs cross is refused: " + t + " " + r.steps);
        if (why != null) assertTrue(RouteGeometry.sweptOverlaps(r.steps, t.width(), t.height()), "refused (" + why + "), yet not over itself: " + t + " " + r.steps);
    }
}
