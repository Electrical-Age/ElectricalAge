package mods.eln.node.voxel;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** The pipe router on synthetic spaces (whole solid blocks as obstacles). */
public class PipeRouterTest {
    /** Solid blocks (block coordinates); everything else free. */
    static PipeRouter.Space solid(Set<List<Long>> blocks) {
        return (x0, y0, z0, x1, y1, z1) -> {
            for (long bx = Math.floorDiv(x0, 16); bx <= Math.floorDiv(x1 - 1, 16); bx++)
                for (long by = Math.floorDiv(y0, 16); by <= Math.floorDiv(y1 - 1, 16); by++)
                    for (long bz = Math.floorDiv(z0, 16); bz <= Math.floorDiv(z1 - 1, 16); bz++)
                        if (blocks.contains(List.of(bx, by, bz))) return true;
            return false;
        };
    }

    /** A port on block (bx, by, bz)'s face, dir in -x +x -y +y -z +z order (this test's own), as a pipe end. */
    static PipeRouter.End face(long bx, long by, long bz, int dir) {
        long x = bx * 16 + 8, y = by * 16 + 8, z = bz * 16 + 8;
        switch (dir) {
            case 0 -> x -= 8;
            case 1 -> x += 8;
            case 2 -> y -= 8;
            case 3 -> y += 8;
            case 4 -> z -= 8;
            default -> z += 8;
        }
        return new PipeRouter.End(x, y, z, new int[]{4, 5, 0, 1, 2, 3}[dir]);   // (the face: pipes use the faces' order)
    }

    @Test
    void straightAcrossOpenGround() {
        // from the east face of block (0,0,0) to the west face of block (4,0,0): 3 blocks of pipe
        var r = PipeRouter.route(solid(Set.of()), 4, face(0, 0, 0, 1), List.of(), face(4, 0, 0, 0));
        assertNull(r.error);
        assertEquals(48, r.length());
        assertEquals(2, r.points.size(), "a straight line: two points");
        var blocks = PipeRouter.perBlock(r.points);
        assertEquals(3, blocks.size());
        for (var e : blocks.entrySet()) assertArrayEquals(new int[]{0, 8, 8, 16, 8, 8}, e.getValue().get(0), "block " + e.getKey());
    }

    /** A route that ends where it starts: its last piece and first are one there; back along itself it stays two. */
    @Test
    void aRingGoesOnWhereItCloses() {
        var corner = PipeRouter.perBlock(List.of(new long[]{8, 4, 8}, new long[]{40, 4, 8}, new long[]{40, 4, 40}, new long[]{8, 4, 40}, new long[]{8, 4, 8}));
        assertEquals(8, corner.size());
        assertEquals(1, corner.get(List.of(0L, 0L, 0L)).size());
        assertArrayEquals(new int[]{8, 4, 16, 8, 4, 8, 16, 4, 8}, corner.get(List.of(0L, 0L, 0L)).get(0));
        var side = PipeRouter.perBlock(List.of(new long[]{24, 4, 8}, new long[]{40, 4, 8}, new long[]{40, 4, 40}, new long[]{8, 4, 40}, new long[]{8, 4, 8}, new long[]{24, 4, 8}));
        assertEquals(1, side.get(List.of(1L, 0L, 0L)).size());
        assertArrayEquals(new int[]{0, 4, 8, 16, 4, 8}, side.get(List.of(1L, 0L, 0L)).get(0));
        var back = PipeRouter.perBlock(List.of(new long[]{8, 4, 8}, new long[]{40, 4, 8}, new long[]{40, 4, 12}, new long[]{40, 4, 8}, new long[]{8, 4, 8}));
        assertEquals(2, back.get(List.of(0L, 0L, 0L)).size());
        // (from the face between two blocks, passing through the first again on the way)
        var face = PipeRouter.perBlock(List.of(new long[]{16, 4, 4}, new long[]{40, 4, 4}, new long[]{40, 4, 40}, new long[]{24, 4, 40}, new long[]{24, 4, 12}, new long[]{8, 4, 12},
            new long[]{8, 4, 4}, new long[]{16, 4, 4}));
        assertEquals(2, face.get(List.of(1L, 0L, 0L)).size());
        assertArrayEquals(new int[]{0, 4, 4, 16, 4, 4}, face.get(List.of(1L, 0L, 0L)).get(0));
    }

    @Test
    void goesAroundAnObstacle() {
        var r = PipeRouter.route(solid(Set.of(List.of(2L, 0L, 0L))), 4, face(0, 0, 0, 1), List.of(), face(4, 0, 0, 0));
        assertNull(r.error);
        assertTrue(r.length() > 48, "detour " + r.length());
        for (var blk : PipeRouter.perBlock(r.points).keySet()) assertNotEquals(List.of(2L, 0L, 0L), blk);
        // every piece is a valid pipe inside its block
        for (var pieces : PipeRouter.perBlock(r.points).values())
            for (int[] p : pieces) assertTrue(new PipePart(0, p).valid(), java.util.Arrays.toString(p));
    }

    @Test
    void turnsUpIntoAPortAbove() {
        // from a top face up and over into the bottom face of a block 3 east and 2 up
        var r = PipeRouter.route(solid(Set.of()), 6, face(0, 0, 0, 3), List.of(), face(3, 3, 0, 2));
        assertNull(r.error);
        long[] last = r.points.get(r.points.size() - 1), before = r.points.get(r.points.size() - 2);
        assertEquals(before[0], last[0]);
        assertTrue(before[1] < last[1], "arrives going up into the port");
    }

    @Test
    void runsAlongTheFloorRatherThanInTheAir() {
        // a floor of solid blocks at y = -1: from a port on the top of block (0,0,0)'s east face... a straight run east
        // at the block's middle height floats 8 voxels above the floor; the router drops to the lane next to it
        java.util.Set<List<Long>> floor = new java.util.HashSet<>();
        for (long x = -2; x <= 8; x++) for (long z = -2; z <= 2; z++) floor.add(List.of(x, -1L, z));
        for (int bore : new int[]{2, 4, 6}) {
            var r = PipeRouter.route(solid(floor), bore, face(0, 0, 0, 1), List.of(), face(6, 0, 0, 0));
            assertNull(r.error);
            long low = Long.MAX_VALUE;
            for (long[] p : r.points) low = Math.min(low, p[1]);
            assertEquals(4, low, "bore " + bore + ": the run drops to y 4 voxels (resting on the floor): " + PipeRouter.perBlock(r.points).keySet());
        }
    }

    /** A waypoint in a gap too narrow for the pipe (one set for a thinner one) is told at once, not after a search of the open
     *  round it to its limits. */
    @Test
    void aStopWithNoRoomIsToldAtOnce() {
        PipeRouter.Space slot = (x0, y0, z0, x1, y1, z1) -> y0 < 0 || x0 < 80 && x1 > 64 && y0 < 16 && (z0 < 10 && z1 > 0 || z0 < 32 && z1 > 14);   // (4 voxels wide, at z 10 to 14)
        for (int bore : new int[]{2, 6}) {
            var r = PipeRouter.route(slot, bore, new PipeRouter.End(4, 4, 12, -1), List.of(new PipeRouter.End(72, 4, 12, -1)), new PipeRouter.End(132, 4, 12, -1), 60_000);
            assertEquals(bore == 2 ? null : "no path on leg 1", r.error);
            assertTrue(Router.LAST_EXPANSIONS.get() < 1000, "bore " + bore + ": " + Router.LAST_EXPANSIONS.get());
        }
    }

    /** The same where a step leads out of the waypoint, but no further: a slot 5 voxels wide between stone and a cobblestone
     *  wall, open at the top, where the pipe can move toward the stone's block but not into it (a client's: 0.7 to 0.9 s). */
    @Test
    void aStopWithRoomForAStepOnlyIsToldAtOnce() {
        PipeRouter.Space slot = (x0, y0, z0, x1, y1, z1) -> y0 < 0 || x0 < 96 && x1 > 48 && (y0 < 16 && z0 < 16 && z1 > 0 || y0 < 14 && z0 < 27 && z1 > 21);
        for (int x : new int[]{68, 72, 76})
            for (int y : new int[]{4, 8, 12})
                for (int bore : new int[]{2, 6}) {
                    var r = PipeRouter.route(slot, bore, new PipeRouter.End(4, 4, 24, -1), List.of(new PipeRouter.End(x, y, 20, -1)), new PipeRouter.End(140, 4, 24, -1), 60_000);
                    assertEquals(bore == 2 ? null : "no path on leg 1", r.error);
                    assertTrue(Router.LAST_EXPANSIONS.get() < 1000, "bore " + bore + ": " + Router.LAST_EXPANSIONS.get());
                }
    }

    /** A pocket closed all round, few points in it: from outside there is no way in, told without a search, also to a port in
     *  its wall; from a start inside it the way is found, and so it is into the pocket opened at the top. */
    @Test
    void aClosedPocketIsShutFromOutsideOnly() {
        // (12 voxels inside walls of 4)
        PipeRouter.Space open = (x0, y0, z0, x1, y1, z1) -> x0 < 16 && x1 > -4 && y0 < 16 && y1 > -4 && z0 < 16 && z1 > -4
            && (x0 < 0 || y0 < 0 || z0 < 0 || x1 > 12 || z1 > 12);
        PipeRouter.Space closed = (x0, y0, z0, x1, y1, z1) -> open.blocked(x0, y0, z0, x1, y1, z1)
            || x0 < 16 && x1 > -4 && y0 < 16 && y1 > 12 && z0 < 16 && z1 > -4;
        PipeRouter.End in = new PipeRouter.End(4, 4, 4, -1), out = new PipeRouter.End(8, 40, 8, -1);
        for (PipeRouter.End to : new PipeRouter.End[]{new PipeRouter.End(8, 8, 8, -1), new PipeRouter.End(12, 4, 8, 4)}) {
            assertNull(PipeRouter.route(closed, 2, in, List.of(), to, 60_000).error, "from inside to " + to);
            assertTrue(Router.LAST_EXPANSIONS.get() > 0, "searched");
            assertEquals("no path", PipeRouter.route(closed, 2, out, List.of(), to, 60_000).error, "from outside to " + to);
            assertEquals(0, Router.LAST_EXPANSIONS.get(), "told without a search, to " + to);
            assertNull(PipeRouter.route(open, 2, out, List.of(), to, 60_000).error, "in at the top to " + to);
        }
    }

    /** A leg along an open floor is found at once, however long and whatever the pipe's size: the steps along it cost no more
     *  than the least there can be, so the search goes straight on (a thin pipe's didn't count as resting on the floor: a
     *  straight leg of 24 blocks took a quarter of a million steps, and one 8 blocks to the side of that was given up). */
    @Test
    void aLongLegAlongTheFloorIsFoundAtOnce() {
        for (int bore : new int[]{2, 6})
            for (long[] to : new long[][]{{388, 4, 8}, {388, 4, 12}, {388, 4, 136}, {388, 36, 8}}) {
                var r = PipeRouter.route((x0, y0, z0, x1, y1, z1) -> y0 < 0, bore, new PipeRouter.End(4, 4, 8, -1), List.of(), new PipeRouter.End(to[0], to[1], to[2], -1), 60_000);
                assertNull(r.error);
                assertEquals(384 + to[1] - 4 + to[2] - 8, r.length());
                assertTrue(Router.LAST_EXPANSIONS.get() < 20_000, "bore " + bore + " to " + java.util.Arrays.toString(to) + ": " + Router.LAST_EXPANSIONS.get());
            }
    }

    @Test
    void boxedInHasNoPath() {
        java.util.Set<List<Long>> walls = new java.util.HashSet<>();
        for (long x = -1; x <= 1; x++) for (long y = -1; y <= 1; y++) for (long z = -1; z <= 1; z++)
            if (!(x == 0 && y == 0 && z == 0) && !(x == 1 && y == 0 && z == 0)) walls.add(List.of(x, y, z));
        walls.add(List.of(2L, 0L, 0L));
        var r = PipeRouter.route(solid(walls), 4, face(0, 0, 0, 1), List.of(), face(6, 0, 0, 0));
        assertNotNull(r.error);
    }

    /** A sealed hollow cube: solid walls 1 block thick around a 3x3x3 hollow at the origin. */
    static java.util.Set<List<Long>> sealedCube() {
        java.util.Set<List<Long>> walls = new java.util.HashSet<>();
        for (long x = -2; x <= 2; x++) for (long y = -2; y <= 2; y++) for (long z = -2; z <= 2; z++)
            if (Math.max(Math.abs(x), Math.max(Math.abs(y), Math.abs(z))) == 2) walls.add(List.of(x, y, z));
        return walls;
    }

    @Test
    void insideASealedCubeToOutsideGivesUpInTime() {
        // Baughn: an infeasible route must give up, within a time budget
        long t0 = System.nanoTime();
        var r = PipeRouter.route(solid(sealedCube()), 4, face(0, 0, 0, 1), List.of(), face(12, 0, 0, 0));
        long ms = (System.nanoTime() - t0) / 1_000_000;
        assertNotNull(r.error);
        assertTrue(ms < PipeRouter.TIME_BUDGET_MS + 150, "took " + ms + " ms: " + r.error);
    }

    @Test
    void outsideASealedCubeToInsideGivesUpInTime() {
        long t0 = System.nanoTime();
        var r = PipeRouter.route(solid(sealedCube()), 4, face(12, 0, 0, 0), List.of(), face(0, 0, 0, 1));
        long ms = (System.nanoTime() - t0) / 1_000_000;
        assertNotNull(r.error);
        assertTrue(ms < PipeRouter.TIME_BUDGET_MS + 150, "took " + ms + " ms: " + r.error);
    }

    private static PipeRouter.Space slow() {
        return (x0, y0, z0, x1, y1, z1) -> {
            long until = System.nanoTime() + 50_000;
            while (System.nanoTime() < until) Thread.onSpinWait();
            return false;
        };
    }

    /** A preview's searches share its one budget (SurfaceRouter.within): the two a pipe joining an old one may take don't
     *  have their own time each. */
    @Test
    void theSearchesOfOneJobShareItsBudget() {
        long t0 = System.nanoTime();
        List<String> errors = SurfaceRouter.within(150, null, () -> {
            List<String> e = new java.util.ArrayList<>();
            for (int i = 0; i < 2; i++) e.add(PipeRouter.route(slow(), 4, face(0, 0, 0, 1), List.of(), face(60, 20, 40, 0), 1500).error);
            return e;
        });
        long ms = (System.nanoTime() - t0) / 1_000_000;
        assertEquals(List.of(Router.GAVE_UP, Router.GAVE_UP), errors);
        assertTrue(ms < 1500, "took " + ms + " ms");   // (a time of its own for either: 1500 at least)
    }

    /** ... and stop when it is cancelled (the aim moved on), at the next time they ask. */
    @Test
    void aSearchStopsWhenItsJobIsCancelled() {
        int[] asked = {0};
        // (into a sealed cube: the search never ends by itself before its budget)
        String e = SurfaceRouter.within(60_000, () -> ++asked[0] == 3,
            () -> PipeRouter.route(solid(sealedCube()), 4, face(12, 0, 0, 0), List.of(), face(0, 0, 0, 1), 60_000).error);
        assertEquals(Router.GAVE_UP, e);
        assertEquals(3, asked[0]);
        assertEquals(3 * 256, Router.LAST_EXPANSIONS.get());
    }

    @Test
    void aSlowWorldRunsOutOfTime() {
        // every look at the world costs 50 us: a long route can't finish within the budget, and says so
        long t0 = System.nanoTime();
        var r = PipeRouter.route(slow(), 4, face(0, 0, 0, 1), List.of(), face(60, 20, 40, 0), 100);
        long ms = (System.nanoTime() - t0) / 1_000_000;
        assertNotNull(r.error);
        assertEquals(Router.GAVE_UP, r.error);
        assertTrue(ms < 100 + 150, "took " + ms + " ms");
    }

    @Test
    void waypointsAreVisited() {
        var wp = new PipeRouter.End(2 * 16 + 8, 3 * 16 + 8, 8, -1);
        var r = PipeRouter.route(solid(Set.of()), 4, face(0, 0, 0, 1), List.of(wp), face(4, 0, 0, 0));
        assertNull(r.error);
        boolean seen = false;
        for (int i = 1; i < r.points.size(); i++) {
            long[] a = r.points.get(i - 1), b = r.points.get(i);
            if (between(a, b, wp)) seen = true;
        }
        assertTrue(seen);
    }

    static boolean between(long[] a, long[] b, PipeRouter.End p) {
        long[] q = {p.x(), p.y(), p.z()};
        for (int i = 0; i < 3; i++) if (q[i] < Math.min(a[i], b[i]) || q[i] > Math.max(a[i], b[i])) return false;
        return true;
    }

    /**
     * A port off the lattice (the oil pump's discharge flange, 6 px up; the separator's outlet, 6 px across: AdventurAgent
     * 2026-11-03 found no route reached them): the route leaves it straight out one lattice step, steps across onto the
     * lattice, and goes on from there.
     */
    @Test
    void reachesAPortOffTheLattice() {
        var blocks = Set.of(List.of(0L, 0L, 0L), List.of(4L, 0L, 0L));   // (the two devices)
        var from = new PipeRouter.End(16, 6, 8, 5);   // (east face of block 0, 6 px up)
        var r = PipeRouter.route(solid(blocks), 2, from, List.of(), face(4, 0, 0, 0));
        assertNull(r.error, r.error);
        assertArrayEquals(new long[]{16, 6, 8}, r.points.get(0), "starts at the flange");
        assertArrayEquals(new long[]{20, 6, 8}, r.points.get(1), "straight out one step");
        assertEquals(4 * 16 + 0, r.points.get(r.points.size() - 1)[0], "ends at the far port");
        for (int i = 1; i < r.points.size(); i++) {
            int axes = 0;
            for (int a = 0; a < 3; a++) if (r.points.get(i)[a] != r.points.get(i - 1)[a]) axes++;
            assertEquals(1, axes, "axis-aligned");
        }
        // and the same as the end of a route
        var back = PipeRouter.route(solid(blocks), 2, face(4, 0, 0, 0), List.of(), from);
        assertNull(back.error, back.error);
        assertArrayEquals(new long[]{16, 6, 8}, back.points.get(back.points.size() - 1), "ends at the flange");
    }
}
