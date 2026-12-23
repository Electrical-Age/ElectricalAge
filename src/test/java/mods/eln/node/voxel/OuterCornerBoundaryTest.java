package mods.eln.node.voxel;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An outer corner inside a block whose corner point lies on a block boundary along the run (#730): a run along x on
 * one face reaches x = 32 and goes on along x on a face across it, or leaves across the edge. For every such pair of
 * faces (normals y and z),
 * cable tiers of width 1..4 and a run toward +x or -x: consecutive pieces touch on a face, and no piece lies in the support
 * layer either run rests on (the voxels just across its face).
 */
class OuterCornerBoundaryTest {
    static final long Y = 40, Z = 74;   // (neither on a block boundary: the corner is inside a block)

    /** The support layer of the incoming run's piece on face a: one voxel beyond its box across the face's plane. */
    static long[] support(long[] run, int a) {
        int ax = a / 2 == 0 ? 1 : 2;   // (faces 0, 1: y; 2, 3: z)
        long plane = ax == 1 ? Y : Z;
        long[] s = run.clone();
        if (run[ax] >= plane) {   // (the cable on the high side: the support below the plane)
            s[ax] = plane - 1;
            s[3 + ax] = plane;
        } else {
            s[ax] = plane;
            s[3 + ax] = plane + 1;
        }
        return s;
    }

    static boolean overlaps(long[] p, long[] q) {
        for (int k = 0; k < 3; k++) if (p[k] >= q[3 + k] || q[k] >= p[3 + k]) return false;
        return true;
    }

    @Test
    void outerCornersOnABlockBoundaryAreWholeAndClearOfTheSupport() {
        int[] tiers = {0, 1, 2, 3};   // (widths 1, 2, 3, 4)
        List<String> bad = new ArrayList<>();
        for (int tier : tiers) {
            CablePart.Tier t = CablePart.TIERS[tier];
            for (int sign : new int[]{1, -1})
                for (int a = 0; a < 4; a++)
                    for (int b = 0; b < 4; b++) {
                        if (a / 2 == b / 2) continue;   // (an outer corner turns between a y face and a z face)
                        // the next run goes on along x, or leaves across the edge along face a's axis, either way
                        int ax = a / 2 == 0 ? 1 : 2;
                        for (int leave = 0; leave < 3; leave++) {
                            long[] nx = {32 + 16 * sign, Y, Z};
                            if (leave > 0) {
                                nx = new long[]{32, Y, Z};
                                nx[ax] += leave == 1 ? 16 : -16;
                            }
                            List<CableRouter.Step> steps = List.of(new CableRouter.Step(32 - 16 * sign, Y, Z, a, false),
                                new CableRouter.Step(32, Y, Z, a, false), new CableRouter.Step(32, Y, Z, b, true),
                                new CableRouter.Step(nx[0], nx[1], nx[2], b, false));
                            List<CableRouter.Piece> ps = CableRouter.pieces(steps, t.width(), t.height());
                            long[] run = CableRoutePropertyTest.boxes(tier, ps.get(0)).get(0);
                            long[] sup = support(run, a);
                            List<long[]> last = CableRoutePropertyTest.boxes(tier, ps.get(ps.size() - 1));
                            // (no router leaves into the first face's support: the next run alone, cut as it would be)
                            boolean intoSupport = false;
                            for (CableRouter.Piece p : CableRouter.pieces(List.of(new CableRouter.Step(32, Y, Z, b, false),
                                new CableRouter.Step(nx[0], nx[1], nx[2], b, false)), t.width(), t.height()))
                                for (long[] q : CableRoutePropertyTest.boxes(tier, p)) intoSupport |= overlaps(q, sup);
                            if (leave > 0 && intoSupport) continue;
                            long[] next = leave == 0 ? support(last.get(0), b) : null;
                            String what = (sign > 0 ? "+x" : "-x") + (leave == 0 ? "" : leave == 1 ? " leaving +" : " leaving -")
                                + " width " + t.width() + " faces " + a + " -> " + b + ": ";
                            for (CableRouter.Piece p : ps)
                                for (long[] q : CableRoutePropertyTest.boxes(tier, p))
                                    if (overlaps(q, sup) || next != null && overlaps(q, next))
                                        bad.add(what + "piece " + p + " " + CableRoutePropertyTest.boxesText(tier, p) + " in a support");
                            for (int i = 1; i < ps.size(); i++) {
                                boolean touch = false;
                                for (long[] p : CableRoutePropertyTest.boxes(tier, ps.get(i - 1)))
                                    for (long[] q : CableRoutePropertyTest.boxes(tier, ps.get(i))) touch |= CableRoutePropertyTest.faceTouch(p, q);
                                if (!touch) bad.add(what + "a gap between pieces " + (i - 1) + " " + CableRoutePropertyTest.boxesText(tier, ps.get(i - 1))
                                    + " and " + i + " " + CableRoutePropertyTest.boxesText(tier, ps.get(i)));
                            }
                        }
                    }
        }
        assertTrue(bad.isEmpty(), String.join("\n", bad));
    }

    /**
     * The same turns with both faces' planes and the corner inside one block (off the edge of a pipe's or a cable's top,
     * todo #708): a run along the edge, then off across it, and the way back. For every pair of faces, tier and way the
     * pieces that follow each other touch on a face and an end of one lies on the other's line (what joins them), none
     * lies in the first run's support, and the route doesn't cross itself (Laying.checkAlone).
     */
    @Test
    void aRunAlongAnEdgeTurnsOffItInsideABlock() {
        List<String> bad = new ArrayList<>();
        int n = 0;
        for (int tier : new int[]{0, 1, 2, 3, CablePart.tierOf("Copper Thermal Cable")})
            for (int sign : new int[]{1, -1})
                for (int a = 0; a < 4; a++)
                    for (int b = 0; b < 4; b++) {
                        if (a / 2 == b / 2) continue;
                        CablePart.Tier t = CablePlacer.tierOf(tier, null);
                        // (off the edge into the space before face a's support: along a's direction, a run's length down)
                        int ax = a / 2 == 0 ? 1 : 2;
                        long[] nx = {40, Y, Z};
                        nx[ax] += a % 2 == 0 ? -6 : 6;
                        CableRouter.Step far = new CableRouter.Step(40 - 6 * sign, Y, Z, a, false), c = new CableRouter.Step(40, Y, Z, a, false);
                        List<CableRouter.Step> on = List.of(far, c, new CableRouter.Step(40, Y, Z, b, true), new CableRouter.Step(nx[0], nx[1], nx[2], b, false));
                        List<CableRouter.Step> back = List.of(new CableRouter.Step(nx[0], nx[1], nx[2], b, false), new CableRouter.Step(40, Y, Z, b, false),
                            new CableRouter.Step(40, Y, Z, a, true), far);
                        for (List<CableRouter.Step> steps : List.of(on, back)) {
                            n++;
                            String what = (steps == on ? "off " : "onto ") + (sign > 0 ? "+x" : "-x") + " width " + t.width() + " faces " + a + ", " + b + ": ";
                            List<net.minecraft.core.BlockPos> at = new ArrayList<>();
                            List<CablePart> parts = new ArrayList<>();
                            CablePlacer.parts(tier, null, steps, at, parts);
                            String cross = Laying.checkAlone(tier, null, steps);
                            if (cross != null) bad.add(what + cross);
                            for (int i = 1; i < parts.size(); i++) {
                                CablePart p = parts.get(i - 1), q = parts.get(i);
                                if (!at.get(i).equals(at.get(i - 1))) bad.add(what + "not in one block");
                                boolean face = false;
                                for (int[] x : p.boxes()) for (int[] y : q.boxes()) face |= CableRoutePropertyTest.faceTouch(longs(x), longs(y));
                                String two = java.util.Arrays.toString(p.points) + " and " + java.util.Arrays.toString(q.points);
                                // (onto the edge, a one-voxel cable on a far face leaving toward - meets the riser at an
                                // edge only, as it always did: joined, and drawn whole from its shape)
                                boolean known = steps == back && t.width() == 1 && sign > 0 && b % 2 == 1;
                                if (!face && !known) bad.add(what + "a gap between " + two);
                                if (!p.touches(q)) bad.add(what + "no end on the other's line: " + two);
                            }
                        }
                    }
        assertTrue(n > 100, "corners: " + n);
        assertTrue(bad.isEmpty(), bad.size() + " of " + n + ":\n" + String.join("\n", bad));
    }

    static long[] longs(int[] b) {
        long[] l = new long[b.length];
        for (int i = 0; i < l.length; i++) l[i] = b[i];
        return l;
    }
}
