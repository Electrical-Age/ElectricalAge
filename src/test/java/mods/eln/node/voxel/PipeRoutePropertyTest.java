package mods.eln.node.voxel;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The pipe router on thousands of random little worlds of blocks and slabs (CableRoutePropertyTest's), every pipe tier,
 * random ends (ports on top of a column, which need a jog out, and free points in the air) and waypoints: every route
 * runs from its start to its end, axis-aligned, through each waypoint, in pieces that are valid pipes whose bore is
 * clear of every solid voxel. With no time
 * budget, so a deadline never decides. Enough of the cases must find a route (it finds about 2200 of 3000), from and to ports and through waypoints,
 * or the test proves little. (The cable router's own: CableRoutePropertyTest. This was the pipe half of the comparison
 * with the routers before their merge, retired 2026-11-29 once a router change passed it unchanged; Baughn.)
 */
public class PipeRoutePropertyTest {
    static final int CASES = 3000;
    static final long NO_BUDGET = 60_000;

    /** The little world as the router's Space: its blocks and slabs, walled in. */
    static PipeRouter.Space space(int[][][] w) {
        return (x0, y0, z0, x1, y1, z1) -> {
            if (x0 < 0 || y0 < 0 || z0 < 0 || x1 > CableRoutePropertyTest.SX * 16L || y1 > CableRoutePropertyTest.SY * 16L + 32
                || z1 > CableRoutePropertyTest.SZ * 16L) return true;
            for (long x = x0; x < x1; x++)
                for (long y = y0; y < y1; y++)
                    for (long z = z0; z < z1; z++) if (CableRoutePropertyTest.voxel(w, x, y, z)) return true;
            return false;
        };
    }

    /** A point on the top surface of a column, off-centre on the cable lattice (in 2..14), or null. */
    static long[] top(int[][][] w, Random r, int bx, int bz) {
        long vx = bx * 16L + 2 + 2 * r.nextInt(7), vz = bz * 16L + 2 + 2 * r.nextInt(7);
        for (long vy = CableRoutePropertyTest.SY * 16L - 1; vy >= 0; vy--)
            if (CableRoutePropertyTest.voxel(w, vx, vy, vz)) return new long[]{vx, vy + 1, vz};
        return null;
    }

    static boolean at(long[] p, PipeRouter.End e) {
        return p[0] == e.x() && p[1] == e.y() && p[2] == e.z();
    }

    /** Is the voxel in the block a port (up, on a top face) stands on, within the bore's half-width of it: the end cap of
     *  the bore box reaches past the flange into it. */
    static boolean underPort(long x, long y, long z, int h, PipeRouter.End... ends) {
        for (PipeRouter.End e : ends)
            if (e.dir() == 1 && Math.abs(x + 0.5 - e.x()) < h && Math.abs(z + 0.5 - e.z()) < h && y < e.y() && y >= e.y() - h) return true;
        return false;
    }

    @Test
    void pipeRoutesAreWhole() {
        Random r = new Random(1111);
        int found = 0, jogs = 0, withWaypoints = 0, toPort = 0;
        for (int c = 0; c < CASES; c++) {
            int[][][] w = CableRoutePropertyTest.world(r.nextLong());
            PipeRouter.Space sp = space(w);
            int tier = r.nextInt(PipePart.TIER_NAME.length);
            int bore = PipeSpec.ofTier(tier).grid();
            // start: a port on top of a column (on the face plane: it needs a jog out), or a free point in the air
            long[] a = top(w, r, r.nextInt(CableRoutePropertyTest.SX), r.nextInt(CableRoutePropertyTest.SZ));
            long[] b = top(w, r, r.nextInt(CableRoutePropertyTest.SX), r.nextInt(CableRoutePropertyTest.SZ));
            if (a == null || b == null) continue;
            boolean portA = r.nextBoolean(), portB = r.nextInt(3) == 0;
            long ay = portA ? a[1] : a[1] + 4 + 4 * r.nextInt(2), by = portB ? b[1] : b[1] + 4 + 4 * r.nextInt(2);
            long ax = Math.floorDiv(a[0], 4) * 4, az = Math.floorDiv(a[2], 4) * 4, bx = Math.floorDiv(b[0], 4) * 4, bz = Math.floorDiv(b[2], 4) * 4;
            if (!portA) {
                ax = ax - Math.floorMod(ax, 16) + 8;
                az = az - Math.floorMod(az, 16) + 8;
            }
            if (!portB) {
                bx = bx - Math.floorMod(bx, 16) + 8;
                bz = bz - Math.floorMod(bz, 16) + 8;
            }
            PipeRouter.End na = new PipeRouter.End(ax, ay, az, portA ? 1 : -1), nb = new PipeRouter.End(bx, by, bz, portB ? 1 : -1);
            List<PipeRouter.End> nw = new ArrayList<>();
            if (r.nextInt(3) == 0) {
                long[] p = top(w, r, r.nextInt(CableRoutePropertyTest.SX), r.nextInt(CableRoutePropertyTest.SZ));
                if (p != null) {
                    long px = p[0] - Math.floorMod(p[0], 16) + 8, py = p[1] - Math.floorMod(p[1], 16) + 8, pz = p[2] - Math.floorMod(p[2], 16) + 8;
                    nw.add(new PipeRouter.End(px, py, pz, -1));
                }
            }
            PipeRouter.Result n = PipeRouter.route(sp, bore, na, nw, nb, NO_BUDGET);
            if (n.error != null) continue;
            final String what = "case " + c + " tier " + tier;
            List<long[]> pts = n.points;
            if (na.x() == nb.x() && na.y() == nb.y() && na.z() == nb.z() && nw.isEmpty()) {
                assertEquals(1, pts.size(), what + ": from a point to itself, the point");
                continue;
            }
            assertTrue(pts.size() >= 2, what + ": a route has two points or more: " + pts.size() + " from " + na + " to " + nb + " via " + nw);
            assertTrue(at(pts.get(0), na), what + ": starts at its start");
            assertTrue(at(pts.get(pts.size() - 1), nb), what + ": ends at its end");
            for (int i = 1; i < pts.size(); i++) {
                int axes = 0;
                for (int k = 0; k < 3; k++) if (pts.get(i)[k] != pts.get(i - 1)[k]) axes++;
                assertEquals(1, axes, what + ": axis-aligned, point " + i);
            }
            for (PipeRouter.End wp : nw) {
                boolean seen = false;
                for (int i = 1; i < pts.size() && !seen; i++) seen = PipeRouterTest.between(pts.get(i - 1), pts.get(i), wp);
                assertTrue(seen, what + ": passes its waypoint");
            }
            for (var e : PipeRouter.perBlock(pts).entrySet())
                for (int[] p : e.getValue()) {
                    PipePart part = new PipePart(tier, p);
                    assertTrue(part.valid(), what + ": a valid pipe in block " + e.getKey() + ": " + java.util.Arrays.toString(p));
                    long ox = e.getKey().get(0) * 16, oy = e.getKey().get(1) * 16, oz = e.getKey().get(2) * 16;
                    for (int[] q : part.boxes())   // (its bore clear of every solid voxel)
                        for (long x = ox + q[0]; x < ox + q[3]; x++)
                            for (long y = oy + q[1]; y < oy + q[4]; y++)
                                for (long z = oz + q[2]; z < oz + q[5]; z++)
                                    if (CableRoutePropertyTest.voxel(w, x, y, z) && !underPort(x, y, z, bore / 2, na, nb))
                                        fail(what + ": a pipe's bore in a solid voxel at " + x + "," + y + "," + z + ", piece " + java.util.Arrays.toString(p) + " in block " + e.getKey() + "; route " + na + " via " + nw + " to " + nb + ": " + pts.stream().map(java.util.Arrays::toString).toList());
                }
            found++;
            if (portA) jogs++;
            if (!nw.isEmpty()) withWaypoints++;
            if (portB) toPort++;
        }
        String cov = "found " + found + ", from ports (jogs) " + jogs + ", with waypoints " + withWaypoints + ", to ports " + toPort;
        System.out.println("pipe routes: " + cov);
        assertTrue(found >= 2000 && jogs > 100 && withWaypoints > 50 && toPort > 50, cov);
    }
}
