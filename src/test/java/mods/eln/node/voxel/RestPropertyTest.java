package mods.eln.node.voxel;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Random scenes (a block of pipes and floor cables on a floor): every route the router finds with cables resting on
 * supports has, for every stretch it rests on a support (held by ground, not solid), a rest recorded by the lay
 * (Rests.of through Laying.restsFor) under that stretch, so taking the support away breaks it; none overlaps, nor is
 * any laid as if its support were gone already (it would break at once), nor
 * does a piece cross another of its route (searched again if it does, as CablePlacer.route does: SelfCrossTest.route).
 */
public class RestPropertyTest {
    static final int[] TIERS = {CablePart.tierOf("Low Voltage Cable"), CablePart.tierOf("Signal Cable"), CablePart.tierOf("Very High Voltage Cable")};

    @Test
    void everyRestStretchIsRecorded() {
        int routes = 0, stretches = 0, again = 0;
        List<String> bad = new ArrayList<>();
        for (int seed = 0; seed < 300 && bad.size() < 5; seed++) {
            Random r = new Random(seed);
            RestPreviewTest.World w = new RestPreviewTest.World();
            RestPreviewTest.floor(w, -2, 2, -2, 2);
            List<VoxelPart> ps = w.at(0, 0, 0);
            List<long[]> tops = new ArrayList<>();
            for (int k = 0, n = 1 + r.nextInt(3); k < n; k++) {
                VoxelPart p;
                boolean alongX = r.nextBoolean();
                int c = 4 + 4 * r.nextInt(3);
                if (r.nextInt(3) == 0) {
                    int t = TIERS[r.nextInt(TIERS.length)];
                    int[] pts = alongX ? new int[]{0, 0, c, 16, 0, c} : new int[]{c, 0, 0, c, 0, 16};
                    p = new CablePart(t, null, 0, pts);
                } else {
                    int y = 2 + 4 * r.nextInt(3);
                    int[] pts = alongX ? new int[]{0, y, c, 16, y, c} : new int[]{c, y, 0, c, y, 16};
                    p = new PipePart(r.nextInt(3), pts);
                }
                boolean free = true;
                for (VoxelPart q : ps) for (int[] a : q.taken()) for (int[] b : p.taken()) free &= !VoxelNode.overlaps(a, b);
                if (!free) continue;
                ps.add(p);
                for (int[] b : p.boxes()) {
                    int[] g = Rests.grown(b);
                    int top = g[4];
                    if (top >= 16) continue;
                    int mid = alongX ? (g[2] + g[5]) / 2 : (g[0] + g[3]) / 2;
                    mid -= Math.floorMod(mid, 2);
                    for (int s = 2; s <= 14; s += 4) tops.add(alongX ? new long[]{s, top, mid} : new long[]{mid, top, s});
                }
            }
            w.cache.clear();
            if (tops.isEmpty()) continue;
            int tier = TIERS[r.nextInt(TIERS.length)];
            long[] a = tops.get(r.nextInt(tops.size()));
            long[] b = r.nextBoolean() ? tops.get(r.nextInt(tops.size())) : new long[]{2 * r.nextInt(8), 0, -16 + 2 * r.nextInt(8)};
            if (java.util.Arrays.equals(a, b)) continue;
            boolean was = Rests.enabled;
            Rests.enabled = true;
            try {
                CablePart.Tier ti = CablePlacer.tierOf(tier, null);
                RouteKind kind = RouteKind.cable("cable/" + ti.name(), ti.width(), ti.height());
                SelfCrossTest.Out found = SelfCrossTest.route(w, new SelfCrossTest.Dense(w), tier, new CableRouter.End(a[0], a[1], a[2], 0, -1), List.of(),
                    new CableRouter.End(b[0], b[1], b[2], 0, -1), 2000);
                if (found.first().error != null) continue;
                if (found.crossed()) again++;
                CableRouter.Result res = found.last();
                if (res == null) {
                    bad.add("seed " + seed + ": it crosses itself, and no way round is found after " + found.again() + " searches: " + found.first().steps);
                    continue;
                }
                // (no piece crosses another; consecutive ones are joined: a corner is no crossing)
                List<net.minecraft.core.BlockPos> at = new ArrayList<>();
                List<CablePart> cps = new ArrayList<>();
                CablePlacer.parts(tier, null, res.steps, at, cps);
                String cross = Laying.checkAlone(at, new ArrayList<>(cps));
                if (cross != null) bad.add("seed " + seed + ": " + cross + ": " + res.steps);
                for (int i = 1; i < cps.size(); i++)
                    if (at.get(i).equals(at.get(i - 1)) && !cps.get(i).touches(cps.get(i - 1)))
                        bad.add("seed " + seed + ": " + java.util.Arrays.toString(cps.get(i - 1).points) + " and " + java.util.Arrays.toString(cps.get(i).points) + ": not joined");
                Object[] laid = RestPreviewTest.laid(w, tier, null, res);
                RestPreviewTest.World out = (RestPreviewTest.World) laid[0];
                // the laid rests, world voxels
                List<int[]> rests = new ArrayList<>();
                for (var e : out.blocks.entrySet())
                    for (VoxelPart q : e.getValue())
                        if (q instanceof CablePart cp && !w.blocks.getOrDefault(e.getKey(), List.of()).contains(cp))
                            for (int i = 0; i + CablePart.REST <= cp.rests.length; i += CablePart.REST) {
                                int[] x = new int[6];
                                for (int k = 0; k < 6; k++) x[k] = cp.rests[i + k] + 16 * e.getKey().get(k % 3).intValue();
                                rests.add(x);
                            }
                // (and none is laid as if its support were gone already)
                for (var e : out.blocks.entrySet())
                    for (VoxelPart q : e.getValue())
                        if (q instanceof CablePart cp && Rests.lost(cp, e.getValue()))
                            bad.add("seed " + seed + ": " + java.util.Arrays.toString(cp.points) + " is laid as if its support were gone: " + java.util.Arrays.toString(cp.rests));
                routes++;
                // the stretches the route rests on, step by step as the router held them
                List<List<long[]>> runs = new ArrayList<>();
                List<long[]> run = null;
                List<CableRouter.Step> st = res.steps;
                for (int i = 1; i < st.size(); i++) {
                    CableRouter.Step s0 = st.get(i - 1), s1 = st.get(i);
                    int d = CableRouter.dirOf(s0, s1);
                    if (d < 0) continue;   // (a corner: no length, no break)
                    long[] p = {s0.x(), s0.y(), s0.z()};
                    long len = Math.abs(s1.x() - s0.x()) + Math.abs(s1.y() - s0.y()) + Math.abs(s1.z() - s0.z());
                    for (long t = 0; t < len; t += kind.lattice()) {
                        boolean rest = Router.surfaceSupported(w, kind, p, s1.attach(), d) && !Router.surfaceOnSolid(w, kind, p, s1.attach(), d);
                        if (rest) {
                            if (run == null) runs.add(run = new ArrayList<>());
                            run.add(Router.under(kind, p, s1.attach(), d));
                        } else run = null;
                        for (int k = 0; k < 3; k++) p[k] += (long) CableRouter.DV[d][k] * kind.lattice();
                    }
                }
                for (List<long[]> rn : runs) {
                    stretches++;
                    boolean rec = false;
                    for (long[] l : rn) for (int[] x : rests) rec |= l[0] < x[3] && x[0] < l[3] && l[1] < x[4] && x[1] < l[4] && l[2] < x[5] && x[2] < l[5];
                    if (!rec) bad.add("seed " + seed + ": a stretch of " + rn.size() + " steps from " + java.util.Arrays.toString(rn.get(0)) + " has no rest; route "
                        + st + "; parts " + ps.stream().map(q -> q.kind() + java.util.Arrays.toString(q instanceof CablePart cp ? cp.points : ((PipePart) q).points)).toList());
                }
            } finally {
                Rests.enabled = was;
            }
        }
        System.out.println(routes + " routes, " + stretches + " rest stretches, " + again + " searched again");
        assertTrue(again > 0, "none crossed itself at first (seed 42 did: a 2-high cable down a 2-voxel gap and up its other side)");
        assertTrue(routes > 20, "too few routes: " + routes);
        assertTrue(bad.isEmpty(), String.join("\n", bad));
    }

}
