package mods.eln.node.voxel;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * No piece of a route reaches into something the router was never asked about: what CableRouter.pieces adds to the steps
 * at corners (the run before one reaching on and the run after it reaching back along its edge, a bend's outer square, a
 * one-voxel cable's stubs at block boundaries). In CableRoutePropertyTest's little worlds, strewn with small parts (old
 * cables and the like: in the way, but no clearance kept from them) at any voxel, every route found is laid clear of all.
 */
class RouteCornerSweepTest {
    static final int SCENES = 1500;

    /** The world of seed with small parts strewn in it. */
    static final class Strewn {
        final int[][][] w;
        final java.util.BitSet part = new java.util.BitSet();

        Strewn(long seed) {
            w = CableRoutePropertyTest.world(seed);
            Random r = new Random(seed * 31 + 7);
            for (int i = 0; i < 260; i++) {
                int x = r.nextInt(CableRoutePropertyTest.SX * 16 - 6), y = r.nextInt(CableRoutePropertyTest.SY * 16 - 6), z = r.nextInt(CableRoutePropertyTest.SZ * 16 - 6);
                int long_ = r.nextInt(3), a = 1 + r.nextInt(2), b = 1 + r.nextInt(2);
                // (on a surface as often as not: where cables run)
                if (r.nextInt(4) > 0) while (y > 0 && !CableRoutePropertyTest.voxel(w, x, y - 1, z)) y--;
                int dx = long_ == 0 ? 6 : a, dy = long_ == 1 ? 6 : a, dz = long_ == 2 ? 6 : b;
                for (int i0 = 0; i0 < dx; i0++) for (int j = 0; j < dy; j++) for (int k = 0; k < dz; k++) part.set(index(x + i0, y + j, z + k));
            }
        }

        static int index(long x, long y, long z) {
            return (int) ((x * CableRoutePropertyTest.SY * 16 + y) * CableRoutePropertyTest.SZ * 16 + z);
        }

        boolean part(long x, long y, long z) {
            return x >= 0 && y >= 0 && z >= 0 && x < CableRoutePropertyTest.SX * 16 && y < CableRoutePropertyTest.SY * 16 && z < CableRoutePropertyTest.SZ * 16
                && part.get(index(x, y, z));
        }

        CableRouter.Space space() {
            CableRouter.Space s = CableRoutePropertyTest.space(w);
            return new CableRouter.Space() {
                @Override
                public boolean blocked(long x0, long y0, long z0, long x1, long y1, long z1) {
                    if (s.blocked(x0, y0, z0, x1, y1, z1)) return true;
                    for (long x = x0; x < x1; x++) for (long y = y0; y < y1; y++) for (long z = z0; z < z1; z++) if (part(x, y, z)) return true;
                    return false;
                }

                @Override
                public boolean solid(long x0, long y0, long z0, long x1, long y1, long z1) {
                    return s.solid(x0, y0, z0, x1, y1, z1);
                }

                @Override
                public boolean bare(long x0, long y0, long z0, long x1, long y1, long z1) {
                    return s.blocked(x0, y0, z0, x1, y1, z1);
                }

                @Override
                public boolean hard(long x0, long y0, long z0, long x1, long y1, long z1) {
                    return s.blocked(x0, y0, z0, x1, y1, z1);
                }
            };
        }
    }

    @Test
    void piecesStayWhereTheRouterLooked() {
        Map<String, Integer> found = new TreeMap<>();
        List<String> bad = new ArrayList<>();
        int hits = 0;
        for (int seed = 0; seed < SCENES; seed++) {
            int tier = new int[]{0, 0, 1, 2, 3, 5}[seed % 6];
            CablePart.Tier t = CablePlacer.tierOf(tier, null);
            Strewn sc = new Strewn(seed);
            Random r = new Random(seed);
            CableRouter.End a = CableRoutePropertyTest.top(sc.w, r.nextInt(CableRoutePropertyTest.SX), r.nextInt(CableRoutePropertyTest.SZ)),
                b = CableRoutePropertyTest.top(sc.w, r.nextInt(CableRoutePropertyTest.SX), r.nextInt(CableRoutePropertyTest.SZ));
            if (a == null || b == null || a.equals(b)) continue;
            CableRouter.Space s = sc.space();
            // (every other one through a waypoint: its run goes on from the last leg's, a corner there too)
            CableRouter.End m = seed % 2 == 0 ? null : CableRoutePropertyTest.top(sc.w, r.nextInt(CableRoutePropertyTest.SX), r.nextInt(CableRoutePropertyTest.SZ));
            if (m != null && (m.equals(a) || m.equals(b))) m = null;
            List<CableRouter.End> wps = m == null ? List.of() : List.of(m);
            CableRouter.Result res = CableRouter.route(s, t.width(), t.height(), a, wps, b, 2000);
            if (res.error != null) continue;
            SurfaceRouter.Replay replay = SurfaceRouter.replay(s, RouteKind.cable("cable", t.width(), t.height()), a, wps, b, res.steps);
            if (!replay.ok()) bad.add("seed " + seed + " width " + t.width() + ": the replay refuses the router's own route: " + replay + "; " + res.steps);
            found.merge("width " + t.width(), 1, Integer::sum);
            boolean hit = false;
            for (CableRouter.Piece p : CableRouter.pieces(res.steps, t.width(), t.height()))
                for (long[] q : CableRoutePropertyTest.boxes(tier, p))
                    if (s.blocked(q[0], q[1], q[2], q[3], q[4], q[5]) && !hit) {
                        hit = true;
                        bad.add("seed " + seed + " width " + t.width() + ": " + p + " " + java.util.Arrays.toString(p.points()) + " " + java.util.Arrays.toString(q) + "; " + res.steps);
                    }
            if (hit) hits++;
        }
        System.out.println("routes " + found + ", into something: " + hits);
        assertTrue(found.values().stream().mapToInt(Integer::intValue).sum() > SCENES / 4, "too few routes: " + found);
        assertTrue(bad.isEmpty(), hits + " routes of " + found + ":\n" + String.join("\n", bad.subList(0, Math.min(12, bad.size()))));
    }
}
