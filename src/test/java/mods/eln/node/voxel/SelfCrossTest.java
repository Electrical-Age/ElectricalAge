package mods.eln.node.voxel;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Cable routes that cross themselves, searched again (OwnLegs, #687): most find a way over or round, one the server's
 * gate passes and the lay takes; and one that has none stays as it was.
 */
public class SelfCrossTest {
    /** A RestPreviewTest.World in bitmaps (quick to ask), as OwnLegs reads one (CablePlacer.own is the game's). */
    static final class Dense implements CableRouter.Space, OwnLegs.World {
        static final int X0 = -8, Y0 = -8, Z0 = -8, NX = 24, NY = 20, NZ = 24;
        final RestPreviewTest.World w;
        final BitSet[] m = new BitSet[5];   // (used, bare, ground, support, solid)

        Dense(RestPreviewTest.World w) {
            this.w = w;
            for (int i = 0; i < 5; i++) m[i] = new BitSet(NX * NY * NZ * 4096);
            for (List<Long> k : w.solid) {
                int b = block(k.get(0), k.get(1), k.get(2));
                for (int i : new int[]{0, 1, 2, 4}) m[i].set(b * 4096, b * 4096 + 4096);
            }
            for (List<Long> k : w.blocks.keySet()) put(k, w.maps(k));
        }

        Dense(Dense d) {
            w = d.w;
            for (int i = 0; i < 5; i++) m[i] = (BitSet) d.m[i].clone();
        }

        void put(List<Long> k, BitSet[] maps) {
            int b = block(k.get(0), k.get(1), k.get(2));
            for (int i = 0; i < 4; i++) {
                m[i].clear(b * 4096, b * 4096 + 4096);
                for (int v = maps[i].nextSetBit(0); v >= 0; v = maps[i].nextSetBit(v + 1)) m[i].set(b * 4096 + v);
            }
        }

        static int block(long x, long y, long z) {
            x -= X0;
            y -= Y0;
            z -= Z0;
            return x < 0 || y < 0 || z < 0 || x >= NX || y >= NY || z >= NZ ? -1 : (int) ((x * NY + y) * NZ + z);
        }

        boolean has(int i, long x, long y, long z) {
            int b = block(x >> 4, y >> 4, z >> 4);
            return b < 0 ? i < 2 : m[i].get(b * 4096 + ((int) (x & 15) << 8 | (int) (y & 15) << 4 | (int) (z & 15)));
        }

        boolean any(int i, long x0, long y0, long z0, long x1, long y1, long z1) {
            for (long x = x0; x < x1; x++) for (long y = y0; y < y1; y++) for (long z = z0; z < z1; z++) if (has(i, x, y, z)) return true;
            return false;
        }

        boolean all(int i, long x0, long y0, long z0, long x1, long y1, long z1) {
            for (long x = x0; x < x1; x++) for (long y = y0; y < y1; y++) for (long z = z0; z < z1; z++) if (!has(i, x, y, z)) return false;
            return true;
        }

        @Override
        public boolean blocked(long x0, long y0, long z0, long x1, long y1, long z1) {
            return any(0, x0, y0, z0, x1, y1, z1);
        }

        @Override
        public boolean bare(long x0, long y0, long z0, long x1, long y1, long z1) {
            return any(1, x0, y0, z0, x1, y1, z1);
        }

        @Override
        public boolean solid(long x0, long y0, long z0, long x1, long y1, long z1) {
            return all(4, x0, y0, z0, x1, y1, z1);
        }

        @Override
        public boolean hard(long x0, long y0, long z0, long x1, long y1, long z1) {
            return any(4, x0, y0, z0, x1, y1, z1);
        }

        @Override
        public boolean ground(long x0, long y0, long z0, long x1, long y1, long z1) {
            return all(Rests.enabled ? 2 : 4, x0, y0, z0, x1, y1, z1);
        }

        @Override
        public boolean support(long x0, long y0, long z0, long x1, long y1, long z1) {
            return Rests.enabled && any(3, x0, y0, z0, x1, y1, z1);
        }

        @Override
        public boolean filled(long x0, long y0, long z0, long x1, long y1, long z1) {
            return all(4, x0, y0, z0, x1, y1, z1);
        }

        @Override
        public Laying.Existing at(BlockPos p) {
            List<Long> k = RestPreviewTest.World.key(p.getX(), p.getY(), p.getZ());
            return w.blocks.containsKey(k) ? new Laying.Existing(w.maps(k)[2], w.blocks.get(k), List.of()) : null;
        }

        @Override
        public CableRouter.Space with(Map<BlockPos, OwnLegs.Own> own) {
            if (own.isEmpty()) return this;
            Dense d = new Dense(this);
            for (var e : own.entrySet()) {
                List<Long> k = RestPreviewTest.World.key(e.getKey().getX(), e.getKey().getY(), e.getKey().getZ());
                BitSet used = w.blocks.containsKey(k) ? (BitSet) w.maps(k)[0].clone() : new BitSet(4096), bare = w.blocks.containsKey(k) ? w.maps(k)[1] : new BitSet(4096);
                used.or(e.getValue().taken());
                List<VoxelPart> ps = new ArrayList<>(w.blocks.getOrDefault(k, List.of()));
                ps.addAll(e.getValue().holds());
                d.put(k, new BitSet[]{used, bare, Rests.ground(ps, used, List.of()), Rests.supportVoxels(ps, List.of())});
            }
            return d;
        }
    }

    /** A route as CablePlacer.route finds it (no joins): the first search's, the one to lay (null: none), did the first cross
     *  itself, and the searches after it. */
    record Out(CableRouter.Result first, CableRouter.Result last, boolean crossed, int again) {
    }

    static Out route(CableRouter.Space s, OwnLegs.World w, int tier, CableRouter.End a, List<CableRouter.End> wps, CableRouter.End b, long budget) {
        CablePart.Tier t = CablePlacer.tierOf(tier, null);
        RouteKind kind = RouteKind.cable("cable", t.width(), t.height());
        OwnLegs own = new OwnLegs(tier, null, a, wps, b).in(w);
        CableRouter.Result first = null;
        for (int n = 0; ; n++) {
            CableRouter.Result r = SurfaceRouter.route(s, s, null, kind, a, wps, b, budget, null, null, true, own.on() ? own : null);
            if (first == null) first = r;
            JoinLoop.Next next = r.error != null ? n == 0 ? JoinLoop.Next.FINE : own.none(r.error) : own.next(new RoutePlacer.Routed<>(null, r.length(), r.steps));
            if (next == JoinLoop.Next.AGAIN) continue;
            return new Out(first, next == JoinLoop.Next.FINE && r.error == null ? r : null, n > 0 || next == JoinLoop.Next.NONE, n);
        }
    }

    /** A little world: blocks here and there on a floor, a few old cables and pipes on it. */
    static RestPreviewTest.World world(Random r) {
        RestPreviewTest.World w = new RestPreviewTest.World();
        RestPreviewTest.floor(w, -7, 14, -7, 14);
        for (int x = 0; x < 7; x++)
            for (int z = 0; z < 7; z++)
                for (int y = 0; y < 3; y++) if (r.nextInt(5) == 0) w.solid.add(RestPreviewTest.World.key(x, y, z));
        for (int k = 0, n = r.nextInt(4); k < n; k++) {
            boolean alongX = r.nextBoolean();
            int row = r.nextInt(7), c = 2 + 2 * r.nextInt(7), tier = r.nextInt(CablePart.TIERS.length);
            for (int i = 0; i < 7; i++) {
                int x = alongX ? i : row, z = alongX ? row : i;
                if (w.solid.contains(RestPreviewTest.World.key(x, 0, z)) || w.blocks.containsKey(RestPreviewTest.World.key(x, 0, z))) continue;
                CablePart p = new CablePart(tier, null, 0, alongX ? new int[]{0, 0, c, 16, 0, c} : new int[]{c, 0, 0, c, 0, 16});
                if (p.valid()) w.at(x, 0, z).add(p);
            }
        }
        return w;
    }

    /** A point clicked in the world: the top of a column, or the floor's. */
    static CableRouter.End click(RestPreviewTest.World w, Random r) {
        int x = r.nextInt(7), z = r.nextInt(7);
        long y = 0;
        for (int k = 2; k >= 0; k--)
            if (w.solid.contains(RestPreviewTest.World.key(x, k, z))) {
                y = 16 * (k + 1);
                break;
            }
        return new CableRouter.End(16L * x + 2 + 2 * r.nextInt(7), y, 16L * z + 2 + 2 * r.nextInt(7), 0, -1);
    }

    /** Does the lay's own check pass the route's pieces (none crosses another)? null, or why not. */
    static String alone(int tier, CableRouter.Result r) {
        List<BlockPos> at = new ArrayList<>();
        List<CablePart> cps = new ArrayList<>();
        CablePlacer.parts(tier, null, r.steps, at, cps);
        return Laying.checkAlone(at, new ArrayList<>(cps));
    }

    private static void with(boolean rests, Runnable test) {
        boolean was = Rests.enabled;
        Rests.enabled = rests;
        try {
            test.run();
        } finally {
            Rests.enabled = was;
        }
    }

    /** Random routes through waypoints in small crowded worlds: of those that cross themselves (about a third there; far
     *  fewer in play), most find a way (9 of 10 in a sample of 2400), which passes the lay's check and the gate's replay. */
    @Test
    void mostFindAWay() {
        for (boolean rests : new boolean[]{false, true}) with(rests, () -> {
            int crossed = 0, solved = 0, over = 0;
            for (int seed = 0; seed < 90; seed++) {
                Random r = new Random(seed);
                RestPreviewTest.World sw = world(r);
                Dense w = new Dense(sw);
                int tier = r.nextInt(CablePart.TIERS.length);
                CableRouter.End a = click(sw, r), b = click(sw, r);
                List<CableRouter.End> wps = new ArrayList<>();
                for (int i = 0, n = 1 + r.nextInt(3); i < n; i++) wps.add(click(sw, r));
                Out o = route(w, w, tier, a, wps, b, 5000);
                if (o.first.error != null) continue;
                String at = "rests " + rests + ", seed " + seed;
                assertEquals(alone(tier, o.first) != null, o.crossed, at + ": searched again only if it crosses itself");
                if (!o.crossed) continue;
                crossed++;
                if (o.last == null) continue;
                solved++;
                assertNull(alone(tier, o.last), at);
                OwnLegs gate = new OwnLegs(tier, null, a, wps, b).in(w);
                assertTrue(gate.replay(o.last.steps).ok(), at + ": the gate passes it");
                if (gate.over()) over++;
            }
            System.out.println("rests " + rests + ": " + crossed + " cross themselves, " + solved + " find a way, " + over + " over their own cable");
            assertTrue(crossed >= 15, "few cross themselves: " + crossed);
            assertTrue(solved >= 0.75 * crossed, solved + " of " + crossed);
            assertTrue(rests == over > 0, "over their own cable only with cables resting on supports: " + over);
        });
    }

    /** A wide cable along the top of a signal cable, off it on the far side (the client's case in #687): it has no hold
     *  there, so it hangs in the air, where it can't turn, and curled over its own line. */
    @Test
    void wideCableAlongASignalCable() {
        with(true, () -> {
            RestPreviewTest.World sw = new RestPreviewTest.World();
            RestPreviewTest.floor(sw, -8, 14, -8, 14);
            int sig = CablePart.tierOf("Signal Cable");
            for (int z = 0; z <= 6; z++) sw.at(4, 0, z).add(new CablePart(sig, null, 0, new int[]{8, 0, 0, 8, 0, 16}));
            Dense w = new Dense(sw);
            for (String n : new String[]{"Signal Cable", "Low Voltage Cable", "Medium Voltage Cable", "High Voltage Cable", "Very High Voltage Cable"})
                for (int z : new int[]{20, 22}) {
                    int tier = CablePart.tierOf(n);
                    Out o = route(w, w, tier, new CableRouter.End(48, 0, z, 0, -1), List.of(new CableRouter.End(72, 2, z, 0, -1), new CableRouter.End(72, 2, 50, 0, -1)),
                        new CableRouter.End(96, 0, 50, 0, -1), 5000);
                    if (n.startsWith("High")) assertTrue(o.crossed, "the scene: its first route crosses itself");
                    assertTrue(o.last != null, n + " finds a way");
                    assertNull(alone(tier, o.last), n);
                }
        });
    }

    /** A route whose end is on its own first leg has no way round: none is given (the player reads "crosses itself"). */
    @Test
    void endOnItsOwnLine() {
        for (boolean rests : new boolean[]{false, true}) with(rests, () -> {
            RestPreviewTest.World sw = new RestPreviewTest.World();
            RestPreviewTest.floor(sw, -7, 14, -7, 14);
            Dense w = new Dense(sw);
            Out o = route(w, w, CablePart.tierOf("Low Voltage Cable"), new CableRouter.End(8, 0, 40, 0, -1),
                List.of(new CableRouter.End(104, 0, 40, 0, -1), new CableRouter.End(104, 0, 88, 0, -1)), new CableRouter.End(56, 0, 40, 0, -1), 5000);
            assertTrue(o.first.error == null && o.crossed && o.last == null, "a route is found, it crosses itself, and there is no other");
        });
    }

    /** The gate goes over a route a few times at most, however many waypoints it has: a client's route is checked on the
     *  server's thread (OwnLegs.replay tried every leg before the one that fails). */
    @Test
    void aRefusedRouteIsSoonRefused() {
        with(true, () -> {
            RestPreviewTest.World sw = new RestPreviewTest.World();
            RestPreviewTest.floor(sw, -8, 14, -8, 14);
            sw.solid.add(RestPreviewTest.World.key(9, 0, 0));   // (in the way of the last leg)
            Dense w = new Dense(sw);
            int[] made = {0};
            OwnLegs.World counted = new OwnLegs.World() {
                @Override
                public Laying.Existing at(BlockPos p) {
                    return w.at(p);
                }

                @Override
                public CableRouter.Space with(Map<BlockPos, OwnLegs.Own> own) {
                    if (!own.isEmpty()) made[0]++;
                    return w.with(own);
                }
            };
            List<CableRouter.End> wps = new ArrayList<>();
            for (int i = 1; i <= 60; i++) wps.add(new CableRouter.End(4 * i - 100, 0, 8, 0, -1));
            CableRouter.End a = new CableRouter.End(-100, 0, 8, 0, -1), b = new CableRouter.End(172, 0, 8, 0, -1);
            OwnLegs gate = new OwnLegs(CablePart.tierOf("Low Voltage Cable"), null, a, wps, b).in(counted);
            SurfaceRouter.Replay r = gate.replay(List.of(new CableRouter.Step(-100, 0, 8, 0, false), new CableRouter.Step(172, 0, 8, 0, false)));
            assertTrue(!r.ok(), "refused");
            assertTrue(made[0] <= 3, "worlds with the route's own legs made: " + made[0]);
        });
    }

    /** A route that turns round inside a block and leaves it by the very point it came in by meets itself there: a device on
     *  that loop would be bypassed. */
    @Test
    void aLoopBackToItsOwnPointCrosses() {
        List<CableRouter.Step> steps = new ArrayList<>();
        for (long[] p : new long[][]{{4, 24}, {4, 8}, {10, 8}, {10, 12}, {4, 12}, {4, 24}}) steps.add(new CableRouter.Step(p[0], 0, p[1], 0, false));
        assertTrue(Laying.checkAlone(CablePart.tierOf("1kV Cable"), null, steps) != null, "crosses itself");
    }

    /** A route's end on its own first run is refused for every cable, whichever way the end comes to it (along its face, or
     *  over it and down, where a one-voxel cable lies flat against the run and takes none of its voxels), however near a
     *  block's edge (where the run's pieces end), on the edge (from the next block), and on every face; so is its start. */
    @Test
    void anEndOnTheRoutesOwnRunCrosses() {
        for (int tier = 0; tier < CablePart.TIERS.length; tier++) {
            int h = CablePart.TIERS[tier].height();
            for (int face = 0; face < 6; face++)
                for (int x : new int[]{64, 66, 72, 78, 80}) {
                    // (run along u at v 40, back at v 72 and to it at u x: u, v along the face, w off it)
                    int up = h + (h & 1), z = 40;
                    long[][] flat = {{36, z, 0, 0}, {104, z, 0, 0}, {104, z + 32, 0, 0}, {x, z + 32, 0, 0}, {x, z, 0, 0}};
                    // (over it and down its far side; on a block's edge the run down the face u 0 of the next block)
                    long[][] down = {{36, z, 0, 0}, {104, z, 0, 0}, {104, z + 32, 0, 0}, {x, z + 32, 0, 0}, {x, z + 8, 0, 0}, {x, z + 8, 0, 1}, {x, z + 8, up, 1}, {x, z + 8, up, 0}, {x, z, up, 0},
                        {x, z, up, 2}, {x, z, 0, 2}};
                    long[][] edge = {{36, z, 0, 0}, {104, z, 0, 0}, {104, z + 32, 0, 0}, {x, z + 32, 0, 0}, {x, z + 32, 0, 3}, {x, z + 32, up, 3}, {x, z, up, 3}, {x, z, 0, 3}};
                    boolean onEdge = x % 16 == 0;
                    for (long[][] way : onEdge ? new long[][][]{edge} : new long[][][]{flat, down}) {
                        List<CableRouter.Step> steps = new ArrayList<>();
                        for (long[] q : way) steps.add(turned(q, face));
                        String what = CablePart.TIERS[tier].name() + ", face " + face + ", at " + x + (way == flat ? ", along the face" : way == down ? ", from above" : ", down the edge");
                        String why = Laying.checkAlone(tier, null, steps);
                        assertTrue(why != null && why.startsWith("the route crosses itself"), what + ": " + why);
                        java.util.Collections.reverse(steps);
                        why = Laying.checkAlone(tier, null, steps);
                        assertTrue(why != null && why.startsWith("the route crosses itself"), what + ", backwards: " + why);
                        // (the same without its last stretch is no crossing)
                        java.util.Collections.reverse(steps);
                        assertNull(Laying.checkAlone(tier, null, steps.subList(0, 4)), what + ", stopped short");
                    }
                }
        }
    }

    /** u, v, w (off the face) and which way the cable lies there (0 on the face, 1 toward -v, 2 toward +v, 3 toward -u) as
     *  a step on a face of the block. */
    private static CableRouter.Step turned(long[] q, int face) {
        int n = CableRouter.axis(face), u = (n + 1) % 3, v = (n + 2) % 3;
        long[] p = new long[3];
        p[u] = q[0];
        p[v] = q[1];
        p[n] = face % 2 == 0 ? q[2] : 16 - q[2];
        int[] minus = {4, 0, 2};   // (the face toward - of x, y, z)
        int attach = q[3] == 0 ? face : q[3] == 1 ? minus[v] : q[3] == 2 ? minus[v] + 1 : minus[u];
        return new CableRouter.Step(p[0], p[1], p[2], attach, false);
    }

    /** What a route's pieces give back when broken is what it cost, corners and climbs included. */
    @Test
    void piecesGiveBackWhatTheRouteCost() {
        with(true, () -> {
            int routes = 0, corners = 0;
            for (int seed = 0; seed < 200; seed++) {
                Random r = new Random(seed);
                RestPreviewTest.World sw = world(r);
                Dense w = new Dense(sw);
                int tier = r.nextInt(CablePart.TIERS.length);
                CableRouter.Result o = SurfaceRouter.route(w, RouteKind.cable(tier, null), click(sw, r), List.of(click(sw, r)), click(sw, r), 5000, null, null);
                if (o.error != null) continue;
                List<CablePart> cps = new ArrayList<>();
                CablePlacer.parts(tier, null, o.steps, new ArrayList<>(), cps);
                routes++;
                if (cps.stream().anyMatch(c -> c.paid >= 0)) corners++;
                assertEquals(o.lengthLong(), cps.stream().mapToInt(CablePart::dropLength).sum(), "seed " + seed + ": " + o.steps);
            }
            assertTrue(routes > 100 && corners > 20, routes + " routes, " + corners + " with a piece over a corner");
        });
    }
}
