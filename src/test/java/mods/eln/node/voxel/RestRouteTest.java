package mods.eln.node.voxel;

import org.junit.jupiter.api.Test;

import java.util.BitSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The router on supports' ground (Rests): over a floor cable it may not go round, along a pipe. */
public class RestRouteTest {
    /** One block at the origin holding parts on a solid floor (y < 0), everything else open. */
    static CableRouter.Space block(List<VoxelPart> parts) {
        BitSet used = new BitSet(4096), bare = new BitSet(4096);
        for (VoxelPart p : parts) for (int[] b : p.taken()) VoxelNode.fill(used, b);
        for (VoxelPart p : parts) if (!(p instanceof CablePart)) for (int[] b : p.taken()) VoxelNode.fill(bare, b);
        BitSet ground = Rests.ground(parts, used, List.of()), support = Rests.supportVoxels(parts, List.of());
        return new CableRouter.Space() {
            boolean any(BitSet s, long x0, long y0, long z0, long x1, long y1, long z1) {
                for (long x = x0; x < x1; x++)
                    for (long y = y0; y < y1; y++)
                        for (long z = z0; z < z1; z++)
                            if (x >= 0 && y >= 0 && z >= 0 && x < 16 && y < 16 && z < 16 && s.get(VoxelNode.voxel((int) x, (int) y, (int) z))) return true;
                return false;
            }

            @Override
            public boolean blocked(long x0, long y0, long z0, long x1, long y1, long z1) {
                return y0 < 0 || any(used, x0, y0, z0, x1, y1, z1);
            }

            @Override
            public boolean bare(long x0, long y0, long z0, long x1, long y1, long z1) {
                return y0 < 0 || any(bare, x0, y0, z0, x1, y1, z1);
            }

            @Override
            public boolean hard(long x0, long y0, long z0, long x1, long y1, long z1) {
                return y0 < 0;
            }

            @Override
            public boolean solid(long x0, long y0, long z0, long x1, long y1, long z1) {
                return y1 <= 0;
            }

            @Override
            public boolean support(long x0, long y0, long z0, long x1, long y1, long z1) {
                return any(support, x0, y0, z0, x1, y1, z1);
            }

            @Override
            public boolean ground(long x0, long y0, long z0, long x1, long y1, long z1) {
                if (solid(x0, y0, z0, x1, y1, z1)) return true;
                for (long x = x0; x < x1; x++)
                    for (long y = y0; y < y1; y++)
                        for (long z = z0; z < z1; z++) {
                            boolean in = x >= 0 && y >= 0 && z >= 0 && x < 16 && y < 16 && z < 16 && ground.get(VoxelNode.voxel((int) x, (int) y, (int) z));
                            if (!in && y >= 0) return false;
                        }
                return true;
            }
        };
    }

    static final RouteKind LV = RouteKind.cable("cable/lv", 2, 1);

    /** A signal cable crosses a signal cable: over it on pads (1-wide, 1-high: odd on both counts). */
    @Test
    void signalOverSignal() {
        int sig = CablePart.tierOf("Signal Cable");
        RestPreviewTest.World w = new RestPreviewTest.World();
        RestPreviewTest.floor(w, -2, 2, -2, 2);
        for (int x = -2; x <= 2; x++) w.at(x, 0, 0).add(new CablePart(sig, null, 0, new int[]{0, 0, 8, 16, 0, 8}));
        Object[] laid = RestPreviewTest.laid(w, sig, new long[]{8, 0, 2}, new long[]{8, 0, 14}, true);
        assertFalse(((String) laid[1]).startsWith("no route"), (String) laid[1]);
        int pads = 0;
        for (VoxelPart p : ((RestPreviewTest.World) laid[0]).at(0, 0, 0)) if (p instanceof CablePart c && c.points[2] != 8) pads += c.pads().size();
        assertTrue(pads > 0, "pads: " + laid[1]);
    }

    /** From a point at a resting support's edge down its end, the turn is an outer corner, as on a block's edge (the
     *  k0 lift-off rule), not a lift-off. */
    @Test
    void offAPipesEdgeByAnOuterCorner() {
        boolean was = Rests.enabled;
        Rests.enabled = true;
        try {
            CableRouter.Space s = block(List.of(new PipePart(0, new int[]{0, 8, 8, 8, 8, 8})));
            var a = new CableRouter.End(10, 10, 8, 0, -1);   // (the grown top's end: the pipe's box reaches 9)
            var b = new CableRouter.End(10, 6, 8, 4, -1);
            CableRouter.Result r = SurfaceRouter.route(s, LV, a, List.of(), b, 2000, null, null);
            assertNull(r.error, r.error);
            assertTrue(r.steps.size() > 1 && r.steps.get(1).outer(), "an outer corner first: " + r.steps);
        } finally {
            Rests.enabled = was;
        }
    }

    @Test
    void overAFloorCableByHand() {
        CableRouter.Space s = block(List.of(new CablePart(CablePart.tierOf("Low Voltage Cable"), null, 0, new int[]{0, 0, 8, 16, 0, 8})));
        List<CableRouter.Step> steps = List.of(new CableRouter.Step(8, 0, 2, 0, false), new CableRouter.Step(8, 0, 6, 0, false),
            new CableRouter.Step(8, 0, 6, 3, false), new CableRouter.Step(8, 2, 6, 3, false), new CableRouter.Step(8, 2, 6, 0, true),
            new CableRouter.Step(8, 2, 10, 0, false), new CableRouter.Step(8, 2, 10, 2, true), new CableRouter.Step(8, 0, 10, 2, false),
            new CableRouter.Step(8, 0, 10, 0, false), new CableRouter.Step(8, 0, 14, 0, false));
        var a = new CableRouter.End(8, 0, 2, 0, -1);
        var b = new CableRouter.End(8, 0, 14, 0, -1);
        SurfaceRouter.Replay rp = SurfaceRouter.replay(s, LV, a, List.of(), b, steps);
        assertTrue(rp.ok(), rp.toString());
        CableRouter.Result r = SurfaceRouter.route(s, LV, a, List.of(), b, 2000, null, null);
        assertNull(r.error, r.error);
    }
}
