package mods.eln.node.voxel;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The cable router on 3000 seeded random little worlds (CableRoutePropertyTest's), every cable tier, as a kit routes
 * (its air allowance included): ends at off-centre lattice points, now and then a device end (since 2026-11-30 left and
 * reached any way; before, along its direction) at a
 * horizontal direction, and up to two waypoints. Every route starts at its start, ends at its end, passes each waypoint,
 * and is whole and out of the way (CableRoutePropertyTest.assertWhole). With no time budget, so a deadline never
 * decides. Enough of the cases must find a route, round outer and inner corners, through waypoints and arriving along
 * a direction, or the test proves little. (The cases of the comparison with the routers before their merge, retired
 * 2026-11-29; PipeRoutePropertyTest is its pipe half.)
 */
public class CableRouteSeededTest {
    static final int CASES = 3000;
    static final long NO_BUDGET = 60_000;

    static boolean at(CableRouter.Step s, CableRouter.End e) {
        return s.x() == e.x() && s.y() == e.y() && s.z() == e.z();
    }

    /** Does p lie on the straight stretch from a to b (the box they span: steps are axis-aligned)? */
    static boolean between(CableRouter.Step a, CableRouter.Step b, CableRouter.End p) {
        return PipeRouterTest.between(new long[]{a.x(), a.y(), a.z()}, new long[]{b.x(), b.y(), b.z()}, new PipeRouter.End(p.x(), p.y(), p.z(), -1));
    }

    @Test
    void cableRoutesReachTheirEndsAndAreWhole() {
        Random r = new Random(20261111);
        int found = 0, outer = 0, inner = 0, withWaypoints = 0, arrive = 0, side = 0;
        for (int c = 0; c < CASES; c++) {
            int[][][] w = CableRoutePropertyTest.world(r.nextLong());
            int tier = r.nextInt(CablePart.TIERS.length);
            CablePart.Tier t = CablePlacer.tierOf(tier, null);
            long[] a = PipeRoutePropertyTest.top(w, r, r.nextInt(CableRoutePropertyTest.SX), r.nextInt(CableRoutePropertyTest.SZ));
            long[] b = PipeRoutePropertyTest.top(w, r, r.nextInt(CableRoutePropertyTest.SX), r.nextInt(CableRoutePropertyTest.SZ));
            if (a == null || b == null) continue;
            int wpN = r.nextInt(3);
            List<CableRouter.End> wps = new ArrayList<>();
            for (int i = 0; i < wpN; i++) {
                long[] p = PipeRoutePropertyTest.top(w, r, r.nextInt(CableRoutePropertyTest.SX), r.nextInt(CableRoutePropertyTest.SZ));
                if (p != null) wps.add(new CableRouter.End(p[0], p[1], p[2], 0, -1));
            }
            // a device-like end now and then: left or reached along a horizontal direction
            int dirA = r.nextInt(4) == 0 ? 2 + r.nextInt(4) : -1, dirB = r.nextInt(4) == 0 ? 2 + r.nextInt(4) : -1;
            CableRouter.End ea = new CableRouter.End(a[0], a[1], a[2], 0, dirA), eb = new CableRouter.End(b[0], b[1], b[2], 0, dirB);
            CableRouter.Result n = CableRouter.route(CableRoutePropertyTest.space(w), RouteKind.cable(tier, null), ea, wps, eb, NO_BUDGET);
            if (n.error != null) continue;   // (no route is allowed; a wrong one isn't)
            final String what = "case " + c + " tier " + tier + " from " + ea + " via " + wps + " to " + eb + ": ";
            List<CableRouter.Step> st = n.steps;
            assertFalse(st.isEmpty(), what + "a route has steps");
            assertTrue(at(st.get(0), ea), what + "starts at its start, " + st.get(0));
            assertTrue(at(st.get(st.size() - 1), eb), what + "ends at its end, " + st.get(st.size() - 1));
            for (CableRouter.End wp : wps) {   // (on a straight run the router's simplify drops it from the steps)
                boolean seen = false;
                for (int i = 1; i < st.size() && !seen; i++) seen = between(st.get(i - 1), st.get(i), wp);
                assertTrue(seen, what + "passes its waypoint " + wp + ", steps " + st);
            }
            CableRoutePropertyTest.assertWhole(w, tier, t, st);
            found++;
            if (!wps.isEmpty()) withWaypoints++;
            if (dirB >= 0) arrive++;
            // (a device end has no direction since 2026-11-30: reached from the side its pieces are whole too)
            if (dirB >= 0 && st.size() >= 2 && CableRouter.dirOf(st.get(st.size() - 2), st.get(st.size() - 1)) != dirB) side++;
            for (int i = 1; i < st.size(); i++) {
                if (st.get(i).outer()) outer++;
                else if (st.get(i).attach() != st.get(i - 1).attach()) inner++;
            }
        }
        String cov = "found " + found + ", outer corners " + outer + ", inner corners " + inner + ", with waypoints " + withWaypoints + ", arriving " + arrive
            + " (" + side + " not along its direction)";
        System.out.println("cable routes: " + cov);
        assertTrue(found > CASES / 4 && outer > 50 && inner > 50 && withWaypoints > 100 && arrive > 50 && side > 10, cov);
    }
}
