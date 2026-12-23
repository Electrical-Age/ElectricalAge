package mods.eln.node.voxel;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pictures of resting cables for Baughn: small worlds (solid blocks, voxel blocks holding cables and pipes), a cable
 * routed from one end to the other by the router with cables resting on supports off (before) and on (after), laid as
 * the kit lays it (pieces, rests and pads, hung spans), drawn by VoxelGeometry. -PcadPreviews=DIR writes rest-*.png.
 */
public class RestPreviewTest {
    /** A small world: solid blocks and voxel blocks' parts. */
    static final class World implements CableRouter.Space {
        final Set<List<Long>> solid = new HashSet<>();
        final Map<List<Long>, List<VoxelPart>> blocks = new HashMap<>();

        static List<Long> key(long bx, long by, long bz) {
            return List.of(bx, by, bz);
        }

        List<VoxelPart> at(long bx, long by, long bz) {
            return blocks.computeIfAbsent(key(bx, by, bz), k -> new ArrayList<>());
        }

        BitSet used(List<VoxelPart> ps, boolean bare) {
            BitSet u = new BitSet(4096);
            for (VoxelPart p : ps) if (!bare || !(p instanceof CablePart)) for (int[] b : p.taken()) VoxelNode.fill(u, b);
            return u;
        }

        final Map<List<Long>, BitSet[]> cache = new HashMap<>();

        BitSet[] maps(List<Long> k) {
            return cache.computeIfAbsent(k, q -> {
                List<VoxelPart> ps = blocks.get(q);
                BitSet u = used(ps, false);
                return new BitSet[]{u, used(ps, true), Rests.ground(ps, u, List.of()), Rests.supportVoxels(ps, List.of())};
            });
        }

        /** Per voxel: 0 used, 1 bare, 2 ground; solid blocks count as used and bare. */
        boolean any(int m, long x0, long y0, long z0, long x1, long y1, long z1) {
            // (block by block: a box of voxels mostly lies in one)
            for (long bx = Math.floorDiv(x0, 16); bx <= Math.floorDiv(x1 - 1, 16); bx++)
                for (long by = Math.floorDiv(y0, 16); by <= Math.floorDiv(y1 - 1, 16); by++)
                    for (long bz = Math.floorDiv(z0, 16); bz <= Math.floorDiv(z1 - 1, 16); bz++) {
                        List<Long> k = key(bx, by, bz);
                        if (solid.contains(k)) return true;
                        if (!blocks.containsKey(k)) continue;
                        BitSet map = maps(k)[m];
                        for (long x = Math.max(x0, bx * 16); x < Math.min(x1, bx * 16 + 16); x++)
                            for (long y = Math.max(y0, by * 16); y < Math.min(y1, by * 16 + 16); y++)
                                for (long z = Math.max(z0, bz * 16); z < Math.min(z1, bz * 16 + 16); z++)
                                    if (map.get(VoxelNode.voxel((int) (x - bx * 16), (int) (y - by * 16), (int) (z - bz * 16)))) return true;
                    }
            return false;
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
        public boolean support(long x0, long y0, long z0, long x1, long y1, long z1) {
            if (!Rests.enabled) return false;
            for (long x = x0; x < x1; x++)
                for (long y = y0; y < y1; y++)
                    for (long z = z0; z < z1; z++) {
                        List<Long> k = key(Math.floorDiv(x, 16), Math.floorDiv(y, 16), Math.floorDiv(z, 16));
                        if (blocks.containsKey(k) && maps(k)[3].get(VoxelNode.voxel((int) Math.floorMod(x, 16), (int) Math.floorMod(y, 16), (int) Math.floorMod(z, 16))))
                            return true;
                    }
            return false;
        }

        @Override
        public boolean hard(long x0, long y0, long z0, long x1, long y1, long z1) {
            for (long x = Math.floorDiv(x0, 16); x <= Math.floorDiv(x1 - 1, 16); x++)
                for (long y = Math.floorDiv(y0, 16); y <= Math.floorDiv(y1 - 1, 16); y++)
                    for (long z = Math.floorDiv(z0, 16); z <= Math.floorDiv(z1 - 1, 16); z++) if (solid.contains(key(x, y, z))) return true;
            return false;
        }

        @Override
        public boolean solid(long x0, long y0, long z0, long x1, long y1, long z1) {
            for (long x = Math.floorDiv(x0, 16); x <= Math.floorDiv(x1 - 1, 16); x++)
                for (long y = Math.floorDiv(y0, 16); y <= Math.floorDiv(y1 - 1, 16); y++)
                    for (long z = Math.floorDiv(z0, 16); z <= Math.floorDiv(z1 - 1, 16); z++) if (!solid.contains(key(x, y, z))) return false;
            return true;
        }

        @Override
        public boolean ground(long x0, long y0, long z0, long x1, long y1, long z1) {
            if (solid(x0, y0, z0, x1, y1, z1)) return true;
            if (!Rests.enabled) return false;
            for (long x = x0; x < x1; x++)
                for (long y = y0; y < y1; y++)
                    for (long z = z0; z < z1; z++) {
                        List<Long> k = key(Math.floorDiv(x, 16), Math.floorDiv(y, 16), Math.floorDiv(z, 16));
                        if (solid.contains(k)) continue;
                        if (!blocks.containsKey(k) || !maps(k)[2].get(VoxelNode.voxel((int) Math.floorMod(x, 16), (int) Math.floorMod(y, 16), (int) Math.floorMod(z, 16))))
                            return false;
                    }
            return true;
        }

        World copy() {
            World w = new World();
            w.solid.addAll(solid);
            for (var e : blocks.entrySet()) w.blocks.put(e.getKey(), new ArrayList<>(e.getValue()));
            return w;
        }
    }

    /** Route tier from a to b (world voxels, lying on -y) in w with rests on or off; lay it into a copy of w: the copy,
     *  and what happened (and, when routed, the route's steps and the laid pieces). */
    static Object[] laid(World w, int tier, long[] a, long[] b, boolean rests) {
        return laid(w, tier, a, b, rests, 5000);
    }

    /** ... with the router's budget in ms. */
    static Object[] laid(World w, int tier, long[] a, long[] b, boolean rests, long budgetMs) {
        return laid(w, tier, null, a, b, rests, budgetMs);
    }

    /** ... of a spec (null: the tier's preset). */
    static Object[] laid(World w, int tier, CableSpec spec, long[] a, long[] b, boolean rests, long budgetMs) {
        boolean was = Rests.enabled;
        Rests.enabled = rests;
        try {
            RouteKind kind = RouteKind.cable(tier, spec);
            // (an end's attach face: a 4th entry, else lying on -y)
            CableRouter.Result r = SurfaceRouter.route(w, kind, new CableRouter.End(a[0], a[1], a[2], a.length > 3 ? (int) a[3] : 0, -1), List.of(),
                new CableRouter.End(b[0], b[1], b[2], b.length > 3 ? (int) b[3] : 0, -1), budgetMs, null, null);
            return laid(w, tier, spec, r);
        } finally {
            Rests.enabled = was;
        }
    }

    /** ... this route laid (Rests.enabled as it is). */
    static Object[] laid(World w, int tier, CableSpec spec, CableRouter.Result r) {
        World out = w.copy();
        if (r.error != null) return new Object[]{out, "no route: " + r.error};
        RouteKind kind = RouteKind.cable(tier, spec);
        List<BlockPos> at = new ArrayList<>();
        List<CablePart> cps = new ArrayList<>();
        List<CableRouter.Piece> pieces = CablePlacer.parts(tier, spec, r.steps, at, cps);
        CablePlacer.shapeParts(cps, pieces, r.steps, w, kind);
        List<VoxelPart> parts = new ArrayList<>(cps);
        Laying.restsFor(at, parts, p -> {
            List<Long> k = World.key(p.getX(), p.getY(), p.getZ());
            if (!w.blocks.containsKey(k)) return null;
            return new Laying.Existing(w.maps(k)[2], w.blocks.get(k), List.of());
        });
        int pads = 0, len = 0;
        for (int i = 0; i < cps.size(); i++) {
            out.at(at.get(i).getX(), at.get(i).getY(), at.get(i).getZ()).add(cps.get(i));
            pads += cps.get(i).pads().size();
            len += cps.get(i).length();
        }
        return new Object[]{out, String.format("%.1f blocks, %d pads", len / 16.0, pads), r.steps, cps};
    }

    static CableLookPreviewTest.Scene scene(World w, double[] fit) {
        CableLookPreviewTest.Scene s = new CableLookPreviewTest.Scene();
        for (var e : w.blocks.entrySet())
            s.blocks.add(new CableLookPreviewTest.Blk(e.getKey().get(0).intValue(), e.getKey().get(1).intValue(), e.getKey().get(2).intValue(), e.getValue()));
        // (solid blocks above the floor drawn as stone-grey boxes)
        for (List<Long> k : w.solid)
            if (k.get(1) >= 0) s.mock.add(new double[]{k.get(0) * 16, k.get(1) * 16, k.get(2) * 16, k.get(0) * 16 + 16, k.get(1) * 16 + 16, k.get(2) * 16 + 16,
                VoxelGeometry.rgb(0.62f, 0.62f, 0.6f) & 0xFFFFFFFFL});
        s.fit = fit;
        return s;
    }

    static final int LV = CablePart.tierOf("Low Voltage Cable"), VHV = CablePart.tierOf("Very High Voltage Cable");

    /** A floor at y -1 over blocks x0..x1, z0..z1. */
    static void floor(World w, int x0, int x1, int z0, int z1) {
        for (int x = x0; x <= x1; x++) for (int z = z0; z <= z1; z++) w.solid.add(World.key(x, -1, z));
    }

    @Test
    void pictures() throws Exception {
        String dir = System.getProperty("cad.previews");
        Assumptions.assumeTrue(dir != null, "-PcadPreviews=DIR");
        List<String> rows = new ArrayList<>();
        List<List<org.erisia.cad.preview.Raster>> pics = new ArrayList<>();
        StringBuilder notes = new StringBuilder();

        // 1. across a floor cable that runs on through the room
        World a = new World();
        floor(a, -1, 3, -1, 2);
        for (int x = -1; x <= 3; x++) a.at(x, 0, 0).add(new CablePart(LV, null, 0, new int[]{0, 0, 8, 16, 0, 8}));
        add(rows, pics, notes, "LV across a floor LV cable", a, LV, new long[]{1 * 16 + 8, 0, -16 + 8}, new long[]{1 * 16 + 8, 0, 16 + 8},
            new double[]{8, 0, -12, 40, 6, 28}, 35, 35);

        // 2. a gap of three blocks with an iron pipe across it: too far to jump, across on the pipe
        // (ledges a block high either side; the pipe a block above them; the cable from over one ledge to over the other)
        World b = new World();
        for (int x : new int[]{-2, -1, 3, 4}) for (int z = -1; z <= 1; z++) b.solid.add(World.key(x, 0, z));
        for (int x = -2; x <= 4; x++) b.at(x, 1, 0).add(new PipePart(0, new int[]{0, 8, 8, 16, 8, 8}));
        add(rows, pics, notes, "LV along a pipe across a 3-block gap", b, LV, new long[]{-2 * 16 + 4, 16 + 10, 8}, new long[]{4 * 16 + 12, 16 + 10, 8},
            new double[]{-30, 0, -10, 78, 30, 26}, 30, 25);

        // 3. over a large pipe lying low on the floor
        World c = new World();
        floor(c, -1, 4, -1, 1);
        for (int x = -1; x <= 4; x++) c.at(x, 0, 0).add(new PipePart(2, new int[]{0, 4, 8, 16, 4, 8}));   // (low: no way under it)
        add(rows, pics, notes, "LV over a large alloy pipe on the floor", c, LV, new long[]{1 * 16 + 8, 0, -16 + 4}, new long[]{1 * 16 + 8, 0, 16 + 12},
            new double[]{8, 0, -14, 40, 14, 30}, 40, 35);

        // 4. flush: VHV over VHV
        World d = new World();
        floor(d, -1, 3, -1, 2);
        for (int x = -1; x <= 3; x++) d.at(x, 0, 0).add(new CablePart(VHV, null, 0, new int[]{0, 0, 8, 16, 0, 8}));
        add(rows, pics, notes, "VHV across a VHV cable (flush)", d, VHV, new long[]{1 * 16 + 8, 0, -16 + 8}, new long[]{1 * 16 + 8, 0, 16 + 8},
            new double[]{8, 0, -12, 40, 6, 28}, 35, 35);

        // (the VHV crossing alone, close, from two sides: Baughn spotted garbled stripes there)
        World dd = (World) laid(d, VHV, new long[]{1 * 16 + 8, 0, -16 + 8}, new long[]{1 * 16 + 8, 0, 16 + 8}, true)[0];
        CableLookPreviewTest.sheet(Path.of(dir, "rest-vhv-crossing.png"), "VHV crossing, close", new String[]{"from the south-west", "from the north-east"},
            List.of("VHV over VHV"), List.of(List.of(CableLookPreviewTest.pic(scene(dd, new double[]{20, 0, 2, 36, 6, 14}), 35, 30, 600),
                CableLookPreviewTest.pic(scene(dd, new double[]{20, 0, 2, 36, 6, 14}), 215, 30, 600))));
        CableLookPreviewTest.sheet(Path.of(dir, "rest-before-after.png"), "Cables resting on cables and pipes: before | after ([cables] cableRests)",
            new String[]{"before (rests off)", "after (rests on)", "after, close"}, rows, pics);
        java.nio.file.Files.writeString(Path.of(dir, "rest-before-after.txt"), notes.toString());
    }

    /** The CAD checker over every block of each after-scene (pads, flush crossings, climbs). */
    @Test
    void scenesPassTheChecker() {
        List<String> bad = new ArrayList<>();
        World d = new World();
        floor(d, -1, 3, -1, 2);
        for (int x = -1; x <= 3; x++) d.at(x, 0, 0).add(new CablePart(VHV, null, 0, new int[]{0, 0, 8, 16, 0, 8}));
        World a = new World();
        floor(a, -1, 3, -1, 2);
        for (int x = -1; x <= 3; x++) a.at(x, 0, 0).add(new CablePart(LV, null, 0, new int[]{0, 0, 8, 16, 0, 8}));
        World pp = new World();
        floor(pp, -1, 3, -1, 2);
        for (int x = -1; x <= 3; x++) pp.at(x, 0, 0).add(new PipePart(2, new int[]{0, 4, 8, 16, 4, 8}));
        World ap = new World();   // (along a thin pipe across the block: the glue to its block faces, by its flanges)
        floor(ap, -1, 3, -1, 2);
        for (int x = -1; x <= 3; x++) ap.at(x, 0, 0).add(new PipePart(0, new int[]{0, 4, 8, 16, 4, 8}));
        Object[][] laid = {laid(d, VHV, new long[]{1 * 16 + 8, 0, -16 + 8}, new long[]{1 * 16 + 8, 0, 16 + 8}, true),
            laid(a, LV, new long[]{1 * 16 + 8, 0, -16 + 8}, new long[]{1 * 16 + 8, 0, 16 + 8}, true),
            laid(pp, LV, new long[]{1 * 16 + 8, 0, -16 + 4}, new long[]{1 * 16 + 8, 0, 16 + 12}, true),
            laid(ap, LV, new long[]{-16 + 4, 6, 8}, new long[]{3 * 16 + 12, 6, 8}, true)};
        // (an L-bend resting on a pipe with an odd top: its corner glued once)
        CablePart bend = new CablePart(LV, null, 0, new int[]{4, 6, 8, 12, 6, 8, 12, 6, 14});
        bend.rests = new int[]{11, 5, 7, 13, 6, 9, 1};
        for (org.erisia.cad.Checker.Issue is : org.erisia.cad.Checker.check(VoxelGeometry.model(List.of(new PipePart(1, new int[]{0, 4, 8, 16, 4, 8}), bend), null)))
            bad.add("bend: " + is);
        for (Object[] l : laid)
            for (var e : ((World) l[0]).blocks.entrySet()) {
                for (org.erisia.cad.Checker.Issue is : org.erisia.cad.Checker.check(VoxelGeometry.model(e.getValue(), null)))
                    bad.add(e.getKey() + ": " + is);
            }
        org.junit.jupiter.api.Assertions.assertTrue(bad.isEmpty(), bad.size() + " issues:\n" + String.join("\n", bad.subList(0, Math.min(20, bad.size()))));
    }

    /** A climb over a cable bends (Baughn 2026-12-03: the stripes curve round the knee): the crossing block's five
     *  pieces (floor, up, over, down, floor) are drawn from the route's shape, its two knees over the crossed cable
     *  rounded (a quarter turn of rings each), and no boxes of their own. */
    @Test
    void climbIsOneSweptBend() {
        World d = new World();
        floor(d, -1, 3, -1, 2);
        for (int x = -1; x <= 3; x++) d.at(x, 0, 0).add(new CablePart(VHV, null, 0, new int[]{0, 0, 8, 16, 0, 8}));
        World dd = (World) laid(d, VHV, new long[]{1 * 16 + 8, 0, -16 + 8}, new long[]{1 * 16 + 8, 0, 16 + 8}, true)[0];
        List<VoxelPart> parts = dd.blocks.get(World.key(1, 0, 0));
        int shaped = 0, rings = 0;
        for (VoxelPart p : parts)
            if (p instanceof CablePart c && c.shape != null) {
                shaped++;
                for (List<CableShape.Ring> ch : CableShape.decode(c.shape).chains()) rings += ch.size();
            }
        org.junit.jupiter.api.Assertions.assertEquals(5, shaped, "five pieces with a shape");
        // (2 rings each on the two floor runs and the two risers, the run over with its knees: 2 + 7 + 7, ends shared)
        org.junit.jupiter.api.Assertions.assertTrue(rings >= 4 * 2 + 2 * CableShape.LINKS, "the knees rounded: " + rings + " rings");
        org.erisia.cad.Model m = VoxelGeometry.model(parts, null);
        long sweeps = m.solids.stream().filter(sl -> sl.name != null && sl.name.startsWith("cable shape") && !sl.name.startsWith("cable shape box")).count();
        long boxes = m.solids.stream().filter(sl -> sl.name != null && (sl.name.startsWith("cable box") || sl.name.startsWith("cable shape box"))).count();
        org.junit.jupiter.api.Assertions.assertEquals(5, sweeps);
        org.junit.jupiter.api.Assertions.assertEquals(1, boxes, "only the run underneath");
    }

    /** An odd-width cable's bend lies on its boxes (they reach half a voxel further on the high side): every ring of
     *  the crossing's shape is centred over them. */
    @Test
    void oddWidthBendOnItsBoxes() {
        int mv = CablePart.tierOf("Medium Voltage Cable");
        World d = new World();
        floor(d, -1, 3, -1, 2);
        for (int x = -1; x <= 3; x++) d.at(x, 0, 0).add(new CablePart(mv, null, 0, new int[]{0, 0, 8, 16, 0, 8}));
        World dd = (World) laid(d, mv, new long[]{1 * 16 + 8, 0, -16 + 8}, new long[]{1 * 16 + 8, 0, 16 + 8}, true)[0];
        int n = 0;
        for (VoxelPart p : dd.blocks.get(World.key(1, 0, 0)))
            if (p instanceof CablePart c && c.shape != null) {
                int[] box = c.boxes().get(0);
                for (List<CableShape.Ring> ch : CableShape.decode(c.shape).chains())
                    for (CableShape.Ring r : ch) {
                        org.junit.jupiter.api.Assertions.assertEquals((box[0] + box[3]) / 2.0, r.c()[0], 1e-9);
                        n++;
                    }
            }
        org.junit.jupiter.api.Assertions.assertTrue(n > 0, "rings");
    }

    /** A climb whose descent comes down on a block face beside the run it crossed doesn't sag (AdventurAgent
     *  2026-12-03): the run against the face (VHV), and a voxel short of it (LV). */
    @Test
    void edgeDescentDoesNotSag() {
        for (int tier : new int[]{VHV, LV}) {
            World d = new World();
            floor(d, -1, 3, -1, 3);
            for (int x = -1; x <= 3; x++) d.at(x, 0, 0).add(new CablePart(tier, null, 0, new int[]{0, 0, 14, 16, 0, 14}));
            World dd = (World) laid(d, tier, new long[]{1 * 16 + 8, 0, 4}, new long[]{1 * 16 + 8, 0, 16 + 14}, true)[0];
            String hung = "";
            for (var e : dd.blocks.entrySet())
                for (VoxelPart vp : e.getValue())
                    if (vp instanceof CablePart c && c.hang2 != null) hung += e.getKey() + java.util.Arrays.toString(c.points) + " ";
            org.junit.jupiter.api.Assertions.assertTrue(hung.isEmpty(), CablePart.TIERS[tier].name() + ": hung " + hung);
        }
    }

    /** Rests across a block face (Baughn 2026-12-04): a run flush against a block face, crossed from either side, gets a
     *  riser on that face resting on it across the face, and nothing hangs. From the near side the router climbs there
     *  (it used to climb elsewhere and span the air: #702). */
    @Test
    void climbRestsAcrossTheFace() {
        for (boolean high : new boolean[]{true, false}) {
            World d = new World();
            floor(d, -1, 3, -1, 3);
            int z = high ? 14 : 2, row = high ? 0 : 1;
            for (int x = -1; x <= 3; x++) d.at(x, 0, row).add(new CablePart(VHV, null, 0, new int[]{0, 0, z, 16, 0, z}));
            World dd = (World) laid(d, VHV, new long[]{1 * 16 + 8, 0, 4},
                high ? new long[]{1 * 16 + 8, 0, 16 + 14} : new long[]{1 * 16 + 8, 0, 16 + 12}, true)[0];
            String across = "", hung = "", all = "";
            for (var e : dd.blocks.entrySet())
                for (VoxelPart vp : e.getValue())
                    if (vp instanceof CablePart c && e.getKey().get(0) == 1 && !(c.points[0] == 0 && c.points[3] == 16)) {
                        all += e.getKey() + " " + c.face + java.util.Arrays.toString(c.points) + java.util.Arrays.toString(c.rests) + " ";
                        if (c.hang2 != null) hung += java.util.Arrays.toString(c.points) + " ";
                        for (int i = 0; i + CablePart.REST <= c.rests.length; i += CablePart.REST) if (CablePart.across(c.rests, i)) across += e.getKey() + java.util.Arrays.toString(c.points) + " ";
                    }
            org.junit.jupiter.api.Assertions.assertTrue(hung.isEmpty(), (high ? "high" : "low") + ": hung " + hung + "; " + all);
            org.junit.jupiter.api.Assertions.assertFalse(across.isEmpty(), (high ? "high" : "low") + ": a riser rests across the face; " + all);
        }
    }

    /** Across the floor's face (y): a floor cable at y 0 of a block rests flush on a cable on the ceiling (y 16) of the
     *  block below, as `restx` one voxel under its block; it is lost when that cable goes or that block does; an odd
     *  stand-off (the support a voxel short of the face) gives no rest (no pads across a face). */
    @Test
    void restAcrossTheFloorFace() {
        CablePart top = new CablePart(LV, null, 0, new int[]{0, 0, 8, 16, 0, 8});
        for (int h : new int[]{16, 15}) {
            // (16: a VHV on the ceiling of the block below, flush; 15: an iron pipe whose top is a voxel short of the face, a
            // support whose layer is ground but holds none of its voxels: in-block that would be a pad)
            List<VoxelPart> under = List.of(h == 16 ? new CablePart(VHV, null, 1, new int[]{0, 16, 8, 16, 16, 8}) : new PipePart(0, new int[]{0, 14, 8, 16, 14, 8}));
            org.junit.jupiter.api.Assertions.assertTrue(Rests.support(under.get(0), List.of()), "a support");
            Laying.Existing there = new Laying.Existing(Rests.ground(under, null, List.of()), under, List.of());
            int[] r = Rests.of(top, new java.util.BitSet(4096), List.of(), List.of(), f -> f == 0 ? there : null);
            if (h == 15) {
                org.junit.jupiter.api.Assertions.assertEquals(0, r.length, "a voxel short: no rest across");
                continue;
            }
            org.junit.jupiter.api.Assertions.assertTrue(r.length > 0 && CablePart.across(r, 0) && r[1] == -1 && r[4] == 0 && r[6] == 0, java.util.Arrays.toString(r));
            top.rests = r;
            org.junit.jupiter.api.Assertions.assertFalse(Rests.lost(top, List.of(), null, f -> f == 0 ? new Laying.Existing(null, under, List.of()) : null), "held while the cable below is there");
            org.junit.jupiter.api.Assertions.assertTrue(Rests.lost(top, List.of(), null, f -> f == 0 ? new Laying.Existing(null, List.of(), List.of()) : null), "lost when it goes");
            org.junit.jupiter.api.Assertions.assertTrue(Rests.lost(top, List.of(), null, f -> null), "lost when its block goes");
        }
    }

    /** Only a short straight drop is drawn as routed: 5 voxels down, or a drop with a step sideways, still hang. */
    @Test
    void shortDropOnlyStraightAndShort() {
        java.util.function.Function<double[][], CableHang.Route> route = pts -> {
            List<double[]> p = new ArrayList<>(), n = new ArrayList<>();
            double[] s = new double[pts.length];
            for (int i = 0; i < pts.length; i++) {
                p.add(pts[i]);
                n.add(new double[]{0, 1, 0});
                if (i > 0) s[i] = s[i - 1] + VoxelGeometry.dist(pts[i - 1], pts[i]);
            }
            return new CableHang.Route(p, n, s, new boolean[pts.length - 1], new boolean[pts.length - 1]);
        };
        CableHang.Route four = route.apply(new double[][]{{0, 4, 0}, {0, 2, 0}, {0, 0, 0}});
        CableHang.Route five = route.apply(new double[][]{{0, 5, 0}, {0, 3, 0}, {0, 0, 0}});
        CableHang.Route step = route.apply(new double[][]{{0, 3, 0}, {0, 3, 1}, {0, 0, 1}});
        org.junit.jupiter.api.Assertions.assertTrue(CableHang.shortDrop(four, new double[]{0, 4}));
        org.junit.jupiter.api.Assertions.assertFalse(CableHang.shortDrop(five, new double[]{0, 5}));
        org.junit.jupiter.api.Assertions.assertFalse(CableHang.shortDrop(step, new double[]{0, 4}));
    }

    /** A wall cable round a pillar's outer corner (a knuckle; Baughn 2026-12-03: glitches at such corners). */
    @Test
    void wallCornerPictures() throws Exception {
        String dir = System.getProperty("cad.previews");
        int hv = CablePart.tierOf("High Voltage Cable");
        World w = new World();
        floor(w, -1, 3, -1, 3);
        for (int y = 0; y <= 1; y++) w.solid.add(World.key(1, y, 1));
        World dd = (World) laid(w, hv, new long[]{16, 6, 16 + 10, 5}, new long[]{16 + 10, 6, 16, 3}, false)[0];
        Assumptions.assumeTrue(dir != null, "-PcadPreviews=DIR");
        double[] fit = {8, 2, 8, 22, 10, 22};
        CableLookPreviewTest.sheet(Path.of(dir, "wall-corner.png"), "HV round a pillar's outer corner", new String[]{"yaw 35", "yaw 125", "yaw 305"},
            List.of("HV"), List.of(List.of(CableLookPreviewTest.pic(scene(dd, fit), 35, 25, 450),
                CableLookPreviewTest.pic(scene(dd, fit), 125, 25, 450), CableLookPreviewTest.pic(scene(dd, fit), 305, 25, 450))));
    }

    /** Baughn's lantern corners (Incognito 734-737 143 70-72, 2026-12-03), piece for piece; his two lays meet at 6,10,0
     *  in the third block, fused (no mark). */
    @Test
    void baughnCornerPictures() throws Exception {
        String dir = System.getProperty("cad.previews");
        Assumptions.assumeTrue(dir != null, "-PcadPreviews=DIR");
        int hv = CablePart.tierOf("High Voltage Cable");
        CableSpec spec = new CableSpec(4, 1);
        World w = new World();
        floor(w, -1, 4, -1, 3);
        for (int[] b : new int[][]{{2, 0, 0}, {1, 0, -1}, {0, 0, -1}, {3, 0, 1}, {2, 0, -1}, {3, 0, 0}}) w.solid.add(World.key(b[0], b[1], b[2]));
        java.util.function.BiFunction<int[], int[], CablePart> put = (b, pts) -> {
            CablePart c = new CablePart(hv, spec, b[3], pts);
            w.at(b[0], b[1], b[2]).add(c);
            return c;
        };
        put.apply(new int[]{0, 0, 0, 2}, new int[]{16, 10, 0, 8, 10, 0, 8, 16, 0});
        put.apply(new int[]{0, 1, 0, 2}, new int[]{8, 0, 0, 8, 16, 0});
        put.apply(new int[]{1, 0, 0, 5}, new int[]{16, 10, 16, 16, 10, 0});
        put.apply(new int[]{1, 0, 0, 2}, new int[]{16, 10, 0, 0, 10, 0});
        put.apply(new int[]{1, 0, 1, -1}, new int[]{16, 10, 0});
        put.apply(new int[]{2, 0, 1, 5}, new int[]{16, 10, 16, 16, 10, 0});
        put.apply(new int[]{2, 0, 1, 2}, new int[]{16, 10, 0, 6, 10, 0});
        put.apply(new int[]{2, 0, 1, 2}, new int[]{6, 10, 0, 0, 10, 0});
        put.apply(new int[]{2, 0, 2, -1}, new int[]{16, 10, 0});
        put.apply(new int[]{3, 0, 2, 0}, new int[]{8, 0, 16, 8, 0, 0});
        put.apply(new int[]{3, 0, 2, 2}, new int[]{8, 0, 0, 8, 10, 0, 0, 10, 0});
        w.cache.clear();
        double[] a = {12, 0, 10, 60, 16, 40};
        CableLookPreviewTest.sheet(Path.of(dir, "baughn-corners.png"), "Baughn's lantern corners", new String[]{"from the south-west", "from the south", "from the south-east"},
            List.of("HV"), List.of(List.of(CableLookPreviewTest.pic(scene(w, a), 215, 20, 450), CableLookPreviewTest.pic(scene(w, a), 180, 15, 450),
                CableLookPreviewTest.pic(scene(w, a), 145, 20, 450))));
    }

    /** Two pieces of an odd-width cable meeting at a corner on a wall (a join between lays, Baughn's HV on Incognito):
     *  the corner filled with no overlap (it z-fought) and no notch. */
    @Test
    void oddWidthCornerBetweenPiecesIsClean() {
        int hv = CablePart.tierOf("High Voltage Cable");
        CableSpec spec = new CableSpec(4, 1);
        List<VoxelPart> parts = new ArrayList<>(List.of(new CablePart(hv, spec, 5, new int[]{16, 12, 16, 16, 12, 12}),
            new CablePart(hv, spec, 5, new int[]{16, 12, 12, 16, 0, 12})));
        List<String> bad = new ArrayList<>();
        for (List<VoxelPart> ps : List.of(parts, List.of(parts.get(1), parts.get(0))))   // (either drawn first)
            for (org.erisia.cad.Checker.Issue is : org.erisia.cad.Checker.check(VoxelGeometry.model(ps, null))) bad.add(String.valueOf(is));
        org.junit.jupiter.api.Assertions.assertTrue(bad.isEmpty(), String.join("\n", bad));
        // (two pieces end to end in a straight line: no reaching on, as before)
        List<VoxelPart> straight = List.of(new CablePart(hv, spec, 5, new int[]{16, 12, 16, 16, 12, 8}), new CablePart(hv, spec, 5, new int[]{16, 12, 8, 16, 12, 0}));
        double[] b = VoxelGeometry.model(straight, null).bounds(sl -> sl.body == straight.get(0));
        org.junit.jupiter.api.Assertions.assertEquals(8, b[2], 1e-9, "the first piece stops at its end");
        // (the corner square y 11-14, z 11-14 covered: its outer voxel by one of the boxes)
        boolean outer = false;
        for (VoxelGeometry.Quad q : VoxelGeometry.of(parts))
            for (int k = 0; k < 4; k++) outer |= Math.abs(q.xyz()[3 * k + 1] - 14 / 16f) < 1e-5 && Math.abs(q.xyz()[3 * k + 2] - 11 / 16f) < 1e-5;
        org.junit.jupiter.api.Assertions.assertTrue(outer, "the corner's outside is filled");
    }

    /** A route from a cable's top to a point far along it runs down beside it, not along its top (Baughn 2026-12-03:
     *  cableRestCost); at cost 1 it rode on top. */
    @Test
    void routeRunsBesideACableNotOnIt() {
        double was = RouteKind.cableRestCost;
        try {
            int[] resting = new int[2];
            for (int k = 0; k < 2; k++) {
                RouteKind.cableRestCost = k == 0 ? 1.0 : 1.3;
                World w = new World();
                floor(w, -2, 10, -1, 1);
                for (int x = 0; x <= 8; x++) w.at(x, 0, 0).add(new CablePart(LV, null, 0, new int[]{0, 0, 8, 16, 0, 8}));
                World dd = (World) laid(w, LV, new long[]{8, 2, 8}, new long[]{8 * 16 + 8, 2, 8}, true)[0];
                for (var e : dd.blocks.entrySet())
                    for (VoxelPart vp : e.getValue())
                        if (vp instanceof CablePart c && c.resting()) resting[k] += c.length();
            }
            org.junit.jupiter.api.Assertions.assertTrue(resting[0] > 32, "at cost 1 it rides on top: " + resting[0]);
            org.junit.jupiter.api.Assertions.assertTrue(resting[1] <= 16, "at 1.3 it runs beside: " + resting[1] + " voxels resting");
        } finally {
            RouteKind.cableRestCost = was;
        }
    }

    static void add(List<String> rows, List<List<org.erisia.cad.preview.Raster>> pics, StringBuilder notes, String name, World w, int tier, long[] a, long[] b,
                    double[] fit, double yaw, double pitch) {
        Object[] off = laid(w, tier, a, b, false), on = laid(w, tier, a, b, true);
        rows.add(name);
        double[] close = {(fit[0] + fit[3]) / 2 - (fit[3] - fit[0]) / 4, fit[1], (fit[2] + fit[5]) / 2 - (fit[5] - fit[2]) / 4,
            (fit[0] + fit[3]) / 2 + (fit[3] - fit[0]) / 4, fit[4], (fit[2] + fit[5]) / 2 + (fit[5] - fit[2]) / 4};
        pics.add(List.of(CableLookPreviewTest.pic(scene((World) off[0], fit), yaw, pitch, 360), CableLookPreviewTest.pic(scene((World) on[0], fit), yaw, pitch, 360),
            CableLookPreviewTest.pic(scene((World) on[0], close), yaw + 10, pitch, 360)));
        notes.append(name).append(": before ").append(off[1]).append("; after ").append(on[1]).append('\n');
    }
}
