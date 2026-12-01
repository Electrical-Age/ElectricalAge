package mods.eln.node.voxel;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A placement's world cache across snapshots of different boxes (RouteCache.cov): what a snapshot doesn't cover reads
 * as not loaded (in the way, not solid), and no answer from there may outlive a snapshot that does cover it. Here a
 * wall across the floor, its top at the first snapshot's ceiling: the first snapshot gives no way over it (a phantom
 * ceiling); a second covering above it must.
 */
public class RouteCacheCoverTest {
    static final RouteKind LV = RouteKind.cable("cable", 2, 1);

    /** A floor at y -1 over x -2..12, z -14..14, and a wall two blocks high at x 5 across all of it. */
    static Set<List<Long>> scene() {
        Set<List<Long>> s = new HashSet<>(CableRouterTest.floor(-2, 12, -14, 14));
        for (long z = -14; z <= 14; z++) for (long y = 0; y < 2; y++) s.add(List.of(5L, y, z));
        return s;
    }

    /** The world as a snapshot from the floor (block y -1) to block y top (exclusive) reads it: beyond, not loaded (no
     *  way under the floor either); no wires. */
    static CableRouter.Space below(CableRouter.Space s, long top) {
        long t = top * 16;
        return new CableRouter.Space() {
            public boolean blocked(long x0, long y0, long z0, long x1, long y1, long z1) {
                return y1 > t || y0 < -16 || s.blocked(x0, y0, z0, x1, y1, z1);
            }

            public boolean solid(long x0, long y0, long z0, long x1, long y1, long z1) {
                return y1 <= t && y0 >= -16 && s.solid(x0, y0, z0, x1, y1, z1);
            }

            public boolean hard(long x0, long y0, long z0, long x1, long y1, long z1) {
                return y1 > t || y0 < -16 || s.hard(x0, y0, z0, x1, y1, z1);
            }

            public boolean wires(long x0, long y0, long z0, long x1, long y1, long z1) {
                return false;
            }
        };
    }

    /** The cov a snapshot of blocks y -16..top-1 (wide in x and z) gives: its box shrunk by REACH. */
    static long[] cov(long top) {
        return new long[]{-1000 + RouteCache.REACH, -256 + RouteCache.REACH, -1000 + RouteCache.REACH, 1000 - RouteCache.REACH,
            top * 16 - RouteCache.REACH, 1000 - RouteCache.REACH};
    }

    static final CableRouter.End A = CableRouterTest.onFloor(1, 0), B = CableRouterTest.onFloor(9, 0);

    @Test
    void aPhantomCeilingDoesNotOutliveASnapshotCoveringIt() {
        CableRouter.Space world = CableRouterTest.world(scene());
        RouteCache cache = new RouteCache();
        CableRouter.Space low = below(world, 2);
        cache.observe("low", cov(2), new LongOpenHashSet());
        CableRouter.Result r1 = SurfaceRouter.route(low, LV, A, List.of(), B, 5000, cache, null);
        assertNotNull(r1.error, "no way over the wall while its top is the snapshot's ceiling: " + r1.steps);
        // (the whole west side searched under the low snapshot, answers asked up to the wall's top)
        SurfaceRouter.Placement explore = new SurfaceRouter.Placement(low, LV, cache, A, A.attach(), -1, 0, true);
        explore.answer(B, System.nanoTime() + 5_000_000_000L, null);
        explore.answer(B, System.nanoTime() + 5_000_000_000L, null);
        cache.observe("high", cov(12), new LongOpenHashSet());
        CableRouter.Result r2 = SurfaceRouter.route(below(world, 12), LV, A, List.of(), B, 5000, cache, null);
        assertNull(r2.error, "over the wall once a snapshot covers above it: " + r2.error);
        CableRouter.Result fresh = SurfaceRouter.route(below(world, 12), LV, A, List.of(), B, 5000, null, null);
        assertEquals(fresh.steps, r2.steps, "the route a cache-less search finds");
    }

    @Test
    void aPlacementSearchStartsAgainWhenTheSnapshotCoversMore() {
        CableRouter.Space world = CableRouterTest.world(scene());
        RouteCache cache = new RouteCache();
        cache.observe("low", cov(2), new LongOpenHashSet());
        CableRouter.Space low = below(world, 2);
        SurfaceRouter.Placement p = new SurfaceRouter.Placement(low, LV, cache, A, A.attach(), -1, 0, true);
        p.grow(100_000, System.nanoTime() + 5_000_000_000L);
        CableRouter.Result r1 = p.answer(B, System.nanoTime() + 5_000_000_000L, null);
        assertTrue(r1 == null || r1.error != null, "no way over the wall under the low snapshot");
        cache.observe("high", cov(12), new LongOpenHashSet());
        p.setSpace(below(world, 12));
        CableRouter.Result r2 = p.answer(B, System.nanoTime() + 5_000_000_000L, null);
        assertNotNull(r2, "the placement search answers (" + p.why + ", searches " + p.searches + ")");
        assertNull(r2.error, "over the wall once a snapshot covers above it: " + r2.error);
    }

    /** A placement search's first aim refused by the far end's flood (its tree still empty), then an aim it can reach:
     *  the tree starts from its start then (finish seeds it). */
    @Test
    void aPlacementSearchAnswersAfterItsFirstAimWasRefused() {
        CableRouter.Space world = below(CableRouterTest.world(scene()), 12);
        SurfaceRouter.Placement q = new SurfaceRouter.Placement(world, LV, null, A, A.attach(), -1, 0, true);
        CableRouter.End nowhere = new CableRouter.End(9 * 16 + 8, 64, 8, 0, -1);   // (on nothing, in mid-air)
        CableRouter.Result r0 = q.answer(nowhere, System.nanoTime() + 5_000_000_000L, null);
        assertTrue(r0 == null || r0.error != null, "nowhere");
        q.answer(B, System.nanoTime() + 5_000_000_000L, null);
        CableRouter.Result r = q.answer(B, System.nanoTime() + 5_000_000_000L, null);
        assertNotNull(r, "answered (" + q.why + ")");
        assertNull(r.error, r.error);
    }

    /** An answer whose query reaches past the snapshot (a step on a pillar's top, the snapshot's ceiling there) is not
     *  kept: asked again through a snapshot covering above, it is the world's. */
    @Test
    void anAnswerReadPastTheSnapshotIsNotKept() {
        Set<List<Long>> blocks = new HashSet<>(CableRouterTest.floor(-2, 12, -2, 2));
        blocks.add(List.of(3L, 0L, 0L));
        CableRouter.Space world = CableRouterTest.world(blocks);
        RouteCache cache = new RouteCache();
        cache.observe("low", cov(1), new LongOpenHashSet());
        long[] p = {3 * 16 + 8, 16, 8};
        SurfaceRouter.World w = new SurfaceRouter.World(below(world, 1), below(world, 1), null, LV, cache, p.clone());
        assertTrue(w.blocked(p, 0, 4, false), "in the way: above the pillar is past the snapshot");
        cache.observe("high", cov(12), new LongOpenHashSet());
        w.space = below(world, 12);
        w.base = w.space;
        assertFalse(w.blocked(p, 0, 4, false), "free once a snapshot covers above the pillar");
    }
}
