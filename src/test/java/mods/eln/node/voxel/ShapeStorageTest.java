package mods.eln.node.voxel;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How a piece keeps its slice of the route's shape (CablePart.shape, CableShape.encode): through saves and the stream,
 *  read by an older reader, and drawn. */
public class ShapeStorageTest {
    /** A straight piece along x across block (2, 0, 3) at y 0: two rings 16 voxels apart, a 2 x 1 section. */
    static CableShape.Slice straight() {
        List<CableShape.Ring> c = new ArrayList<>();
        c.add(new CableShape.Ring(0, new double[]{32, 0.5, 56}, new double[]{0, 1, 0}, new double[]{0, 0, -1}, CableShape.SEAM));
        c.add(new CableShape.Ring(16, new double[]{48, 0.5, 56}, new double[]{0, 1, 0}, new double[]{0, 0, -1}, CableShape.SEAM));
        return new CableShape.Slice(List.of(c), List.of());
    }

    @Test
    void aSliceRoundTrips() throws Exception {
        int[] a = CableShape.encode(straight(), 2, 0, 3);
        assertNotNull(a);
        CableShape.Slice d = CableShape.decode(a);
        assertNotNull(d);
        assertEquals(1, d.chains().size());
        assertArrayEquals(new double[]{0, 0.5, 8}, d.chains().get(0).get(0).c(), 1e-12, "block-local");
        assertArrayEquals(new double[]{16, 0.5, 8}, d.chains().get(0).get(1).c(), 1e-12);
        CablePart c = new CablePart(1, 0, new int[]{0, 0, 8, 16, 0, 8});
        c.shape = a;
        var tag = new net.minecraft.nbt.CompoundTag();
        c.write(tag);
        assertArrayEquals(a, CablePart.read(tag).shape);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        c.serialize(new DataOutputStream(bo));
        byte[] bytes = bo.toByteArray();
        assertArrayEquals(a, CablePart.deserialize(new DataInputStream(new ByteArrayInputStream(bytes))).shape);
        // (a stream from an older server ends after the rests: read as before, no shape; an older client reading this
        // stream stops after the rests itself, the slot being last)
        int slot = 2 + 2 * a.length;
        byte[] old = java.util.Arrays.copyOf(bytes, bytes.length - slot);
        CablePart o = CablePart.deserialize(new DataInputStream(new ByteArrayInputStream(old)));
        assertNull(o.shape);
        assertArrayEquals(c.points, o.points);
    }

    @Test
    void aCutPieceKeepsItsShareOfTheShape() {
        // (a device taking voxels 6..10 out of the straight piece: each half keeps its rings and is capped at the cut)
        CablePart c = new CablePart(1, 0, new int[]{0, 0, 8, 16, 0, 8});
        c.shape = CableShape.encode(straight(), 2, 0, 3);
        CableShape.Slice a = CableShape.decode(c.shapeUnder(new CablePart(1, 0, new int[]{0, 0, 8, 6, 0, 8})));
        CableShape.Slice b = CableShape.decode(c.shapeUnder(new CablePart(1, 0, new int[]{10, 0, 8, 16, 0, 8})));
        assertEquals(1, a.chains().size());
        assertEquals(1, b.chains().size());
        List<CableShape.Ring> ra = a.chains().get(0), rb = b.chains().get(0);
        assertArrayEquals(new double[]{0, 0.5, 8}, ra.get(0).c(), 1e-12);
        assertEquals(CableShape.SEAM, ra.get(0).kind(), "the end it keeps stays a seam");
        assertArrayEquals(new double[]{6, 0.5, 8}, ra.get(1).c(), 1e-12);
        assertEquals(CableShape.END, ra.get(1).kind(), "capped at the cut");
        assertArrayEquals(new double[]{10, 0.5, 8}, rb.get(0).c(), 1e-12);
        assertEquals(CableShape.END, rb.get(0).kind());
        assertArrayEquals(new double[]{16, 0.5, 8}, rb.get(1).c(), 1e-12);
        // (trims drawing the far end back to 12, the near end on to 3)
        List<CableShape.Ring> rt = CableShape.decode(c.shapeUnder(new CablePart(1, 0, new int[]{0, 0, 8, 12, 0, 8}))).chains().get(0);
        assertEquals(2, rt.size());
        assertArrayEquals(new double[]{12, 0.5, 8}, rt.get(1).c(), 1e-12);
        assertEquals(CableShape.END, rt.get(1).kind());
        List<CableShape.Ring> rn = CableShape.decode(c.shapeUnder(new CablePart(1, 0, new int[]{3, 0, 8, 16, 0, 8}))).chains().get(0);
        assertArrayEquals(new double[]{3, 0.5, 8}, rn.get(0).c(), 1e-12);
        assertEquals(CableShape.END, rn.get(0).kind());
        assertEquals(CableShape.SEAM, rn.get(1).kind());
        // (a piece with no shape keeps none)
        c.shape = null;
        assertNull(c.shapeUnder(new CablePart(1, 0, new int[]{0, 0, 8, 6, 0, 8})));
    }

    /** A 1-wide hairpin on the floor: in 9 2 to 9 14, over to 8 14, back to 8 2. Its centre lies half a voxel to the
     *  high side, so the return leg's rings are as near the first leg as their own. */
    static CablePart hairpin() {
        CablePart c = new CablePart(1, 0, new int[]{9, 0, 2, 9, 0, 14, 8, 0, 14, 8, 0, 2});
        double[] up = {0, 1, 0};
        List<CableShape.Ring> r = new ArrayList<>();
        r.add(new CableShape.Ring(0, new double[]{9.5, 0.5, 2}, up, new double[]{-1, 0, 0}, CableShape.END));
        r.add(new CableShape.Ring(0, new double[]{9.5, 0.5, 8}, up, new double[]{-1, 0, 0}, CableShape.SMOOTH));
        r.add(new CableShape.Ring(0, new double[]{9.5, 0.5, 14.5}, up, new double[]{-1, 0, 1}, CableShape.MITRE));
        r.add(new CableShape.Ring(0, new double[]{8.5, 0.5, 14.5}, up, new double[]{1, 0, 1}, CableShape.MITRE));
        r.add(new CableShape.Ring(0, new double[]{8.5, 0.5, 8}, up, new double[]{1, 0, 0}, CableShape.SMOOTH));
        r.add(new CableShape.Ring(0, new double[]{8.5, 0.5, 2}, up, new double[]{1, 0, 0}, CableShape.END));
        c.shape = CableShape.encode(new CableShape.Slice(List.of(r), List.of()), 0, 0, 0);
        return c;
    }

    @Test
    void aCutHairpinKeepsEachLegToItsHalf() {
        CablePart c = hairpin();
        // (a device on the return leg over z 4..6: arcs 0..21 and 23..25)
        CableShape.Slice a = CableShape.decode(c.shapeUnder(new CablePart(1, 0, new int[]{9, 0, 2, 9, 0, 14, 8, 0, 14, 8, 0, 6})));
        CableShape.Slice b = CableShape.decode(c.shapeUnder(new CablePart(1, 0, new int[]{8, 0, 4, 8, 0, 2})));
        assertNotNull(a);
        assertNotNull(b, "the short half keeps its stretch");
        List<CableShape.Ring> ra = a.chains().get(0), rb = b.chains().get(0);
        assertEquals(6, ra.size(), "the first half: up, over, and back to the cut: " + ra.stream().map(x -> java.util.Arrays.toString(x.c())).toList());
        assertEquals(6, ra.get(5).c()[2], 1e-9, "capped on the cut's plane");
        assertEquals(CableShape.END, ra.get(5).kind());
        assertEquals(2, rb.size());
        assertEquals(4, rb.get(0).c()[2], 1e-9);
        assertEquals(CableShape.END, rb.get(0).kind());
        assertArrayEquals(new double[]{8.5, 0.5, 2}, rb.get(1).c(), 1e-9);
    }

    @Test
    void aCutNearAMitreIsCappedSquare() {
        // (a run along x turning onto z at 8: the ring there a mitre, stretched along x; a device over x 3..5 caps the
        // first half on the plane x 3, square across the run, not slanted toward the mitre)
        CablePart c = new CablePart(1, 0, new int[]{0, 0, 4, 8, 0, 4, 8, 0, 12});
        double[] up = {0, 1, 0};
        List<CableShape.Ring> r = new ArrayList<>();
        r.add(new CableShape.Ring(0, new double[]{0, 0.5, 4}, up, new double[]{0, 0, 1}, CableShape.SEAM));
        r.add(new CableShape.Ring(0, new double[]{8, 0.5, 4}, up, new double[]{-1, 0, 1}, CableShape.MITRE));
        r.add(new CableShape.Ring(0, new double[]{8, 0.5, 12}, up, new double[]{-1, 0, 0}, CableShape.SEAM));
        c.shape = CableShape.encode(new CableShape.Slice(List.of(r), List.of()), 0, 0, 0);
        List<CableShape.Ring> a = CableShape.decode(c.shapeUnder(new CablePart(1, 0, new int[]{0, 0, 4, 3, 0, 4}))).chains().get(0);
        CableShape.Ring cap = a.get(a.size() - 1);
        assertEquals(CableShape.END, cap.kind());
        assertArrayEquals(new double[]{3, 0.5, 4}, cap.c(), 1e-9);
        assertArrayEquals(new double[]{0, 0, 1}, cap.b(), 1e-3, "square across the run");
        assertArrayEquals(up, cap.n(), 1e-3);
        List<CableShape.Ring> b = CableShape.decode(c.shapeUnder(new CablePart(1, 0, new int[]{5, 0, 4, 8, 0, 4, 8, 0, 12}))).chains().get(0);
        assertArrayEquals(new double[]{0, 0, 1}, b.get(0).b(), 1e-3);
        assertEquals(CableShape.MITRE, b.get(1).kind(), "the corner it keeps stays a mitre");
    }

    @Test
    void aCutOnACornerOrInAHangFallsBackToBoxes() {
        // (a trim ending the hairpin on its first corner would cap it with the mitre, askew: drawn from boxes instead)
        CablePart c = hairpin();
        assertNull(c.shapeUnder(new CablePart(1, 0, new int[]{9, 0, 2, 9, 0, 14})));
        // (a cut where the piece hangs: the cable sags there, the device stands on its line)
        CablePart s = new CablePart(1, 0, new int[]{0, 0, 8, 16, 0, 8});
        s.shape = CableShape.encode(straight(), 2, 0, 3);
        s.hang2 = new int[]{2 * 8, 14 * 8, 0};
        assertNull(s.shapeUnder(new CablePart(1, 0, new int[]{0, 0, 8, 6, 0, 8})));
        assertNotNull(s.shapeUnder(new CablePart(1, 0, new int[]{0, 0, 8, 1, 0, 8})), "a cut clear of the hang keeps it");
    }

    @Test
    void aShapedPieceGlowsAlongItsShape() {
        // (the straight piece's sweep: four sides and two caps, each a hair proud of the cable, out along its normal)
        CablePart c = new CablePart(1, 0, new int[]{0, 0, 8, 16, 0, 8});
        c.shape = CableShape.encode(straight(), 2, 0, 3);
        List<double[]> g = VoxelGeometry.shapeGlow(c, List.of(c));
        assertNotNull(g);
        assertEquals(6, g.size());
        double w = c.tierInfo().width() / 2.0, h = c.tierInfo().height() / 2.0;
        for (double[] q : g)
            for (int i = 3; i < q.length; i += 3) {
                // (each corner lies GLOW_PROUD outside the box x 0..16, y 0.5 +- h, z 8 +- w along the face's normal)
                double x = q[i] - q[0] * VoxelGeometry.GLOW_PROUD, y = q[i + 1] - q[1] * VoxelGeometry.GLOW_PROUD, z = q[i + 2] - q[2] * VoxelGeometry.GLOW_PROUD;
                assertTrue(x > -1e-6 && x < 16 + 1e-6 && Math.abs(y - 0.5) < h + 1e-6 && Math.abs(z - 8) < w + 1e-6, "on the cable: " + x + " " + y + " " + z);
                // (and the glow itself outside it: the normal points out)
                double[] centre = {8, 0.5, 8}, half = {8, h, w}, at = {q[i], q[i + 1], q[i + 2]};
                for (int a = 0; a < 3; a++)
                    if (Math.abs(q[a]) > 0.5) assertEquals(half[a] + VoxelGeometry.GLOW_PROUD, Math.abs(at[a] - centre[a]), 1e-6, "proud, outward");
            }
        c.shape = null;
        assertNull(VoxelGeometry.shapeGlow(c, List.of(c)), "drawn from its boxes: glows from them");
    }

    @Test
    void aShapedEndTouchingACableUnjoinedIsDrawnShort() {
        // (BONDED: a branch whose end lies on a run, not spliced, stops short of it, as the box drawing does; spliced,
        // it reaches it)
        for (boolean joined : new boolean[]{false, true}) {
            var s = CableLookPreviewTest.shaped(CableLookPreviewTest.tee(1, null, joined));
            var parts = s.blocks.get(0).parts();
            CablePart br = (CablePart) parts.get(1);
            List<CableShape.Ring> r = VoxelGeometry.drawnSlice(br, parts).chains().get(0);
            double z = r.get(0).c()[2];
            if (joined) assertEquals(8, z, 1e-9, "spliced: to the run's middle");
            else {
                assertEquals(10, z, 1e-9, "unjoined: a voxel short of the run's side (z 9)");
                assertEquals(CableShape.END, r.get(0).kind());
            }
        }
    }

    @Test
    void shortEndsAtEitherEndAndOnTheFaceOnlyWhereTheRouteEnds() {
        // (a branch the other way round: its far end, end 1, on the run: drawn short of the run's side, z 7)
        CablePart main = CableLookPreviewTest.cable(1, null, 0, 0, 8, 16, 0, 8), br = CableLookPreviewTest.cable(1, null, 8, 0, 0, 8, 0, 8);
        br.endsJoined = 1;
        CableLookPreviewTest.Scene sc = new CableLookPreviewTest.Scene();
        sc.blocks.add(new CableLookPreviewTest.Blk(0, 0, 0, List.of(main, br)));
        CableLookPreviewTest.shaped(sc);
        List<CableShape.Ring> r = VoxelGeometry.drawnSlice(br, List.of(main, br)).chains().get(0);
        assertEquals(6, r.get(r.size() - 1).c()[2], 1e-9, "end 1: a voxel short of z 7");
        // (a route's end on the block face, unjoined: half a voxel short of it)
        CablePart free = CableLookPreviewTest.cable(1, null, 4, 0, 8, 16, 0, 8);
        free.endsJoined = 1;
        sc = new CableLookPreviewTest.Scene();
        sc.blocks.add(new CableLookPreviewTest.Blk(0, 0, 0, List.of(free)));
        CableLookPreviewTest.shaped(sc);
        r = VoxelGeometry.drawnSlice(free, List.of(free)).chains().get(0);
        assertEquals(15.5, r.get(r.size() - 1).c()[0], 1e-9, "on the face: half a voxel short");
        // (the same end where the route goes on into the next block: a seam, drawn whole though no joint is recorded)
        List<CableShape.Ring> c = new ArrayList<>();
        c.add(new CableShape.Ring(0, new double[]{4, 0.5, 8}, new double[]{0, 1, 0}, new double[]{0, 0, -1}, CableShape.END));
        c.add(new CableShape.Ring(0, new double[]{16, 0.5, 8}, new double[]{0, 1, 0}, new double[]{0, 0, -1}, CableShape.SEAM));
        free.shape = CableShape.encode(new CableShape.Slice(List.of(c), List.of()), 0, 0, 0);
        r = VoxelGeometry.drawnSlice(free, List.of(free)).chains().get(0);
        assertEquals(16, r.get(r.size() - 1).c()[0], 1e-9, "a seam isn't a route's end");
    }

    @Test
    void anEmptySliceIsStoredAndDrawsNothing() {
        int[] a = CableShape.encode(new CableShape.Slice(List.of(), List.of()), 0, 0, 0);
        assertArrayEquals(new int[]{1, 0, 0}, a);
        CablePart c = new CablePart(1, 0, new int[]{0, 0, 8, 16, 0, 8});
        c.shape = a;
        long cable = VoxelGeometry.model(List.of(c), null).solids.stream().filter(s -> s.name != null && s.name.startsWith("cable")).count();
        assertEquals(0, cable, "its share of the route is drawn by a neighbour");
    }

    @Test
    void whatDoesNotFitIsNotStored() {
        // (a ring 600 voxels from its block: past the published shorts at 1/64 voxel)
        List<CableShape.Ring> c = new ArrayList<>();
        c.add(new CableShape.Ring(0, new double[]{600, 0, 0}, new double[]{0, 1, 0}, new double[]{0, 0, -1}, CableShape.SMOOTH));
        c.add(new CableShape.Ring(1, new double[]{601, 0, 0}, new double[]{0, 1, 0}, new double[]{0, 0, -1}, CableShape.SMOOTH));
        assertNull(CableShape.encode(new CableShape.Slice(List.of(c), List.of()), 0, 0, 0));
        // and what is malformed isn't read
        int[] a = CableShape.encode(straight(), 2, 0, 3);
        assertNull(CableShape.decode(java.util.Arrays.copyOf(a, a.length - 1)), "truncated");
        assertNull(CableShape.decode(java.util.Arrays.copyOf(a, a.length + 1)), "trailing");
        int[] v2 = a.clone();
        v2[0] = 2;
        assertNull(CableShape.decode(v2), "a version this jar doesn't know");
        var tag = new net.minecraft.nbt.CompoundTag();
        CablePart p = new CablePart(1, 0, new int[]{0, 0, 8, 16, 0, 8});
        p.write(tag);
        tag.putIntArray("shape", new int[]{1, 5});
        assertNull(CablePart.read(tag).shape, "a broken key is dropped: drawn as before");
    }

    /** The stripes run along a piece: on a straight one its sides' v covers the sprite once over its 16 voxels (not one
     *  row), and on one 20 voxels long no quad wraps round the sprite's end (v going back along it). */
    @Test
    void aStraightPieceIsStriped() {
        CablePart c = new CablePart(1, 0, new int[]{0, 0, 8, 16, 0, 8});
        c.shape = CableShape.encode(straight(), 2, 0, 3);
        double[] v = {Double.MAX_VALUE, -Double.MAX_VALUE};
        VoxelGeometry.model(List.of(c), null).emit(f -> {
            if (f.uv == null) return;
            for (int i = 1; i < f.uv.length; i += 2) {
                v[0] = Math.min(v[0], f.uv[i]);
                v[1] = Math.max(v[1], f.uv[i]);
            }
        });
        assertTrue(v[0] < 0.01 && v[1] > 0.99, "v from " + v[0] + " to " + v[1]);
        // (20 voxels: cut at 16; each side quad's v runs one way along it, 0..1 then 0..0.25)
        List<CableShape.Ring> l = new ArrayList<>();
        l.add(new CableShape.Ring(0, new double[]{28, 0.5, 56}, new double[]{0, 1, 0}, new double[]{0, 0, -1}, CableShape.SEAM));
        l.add(new CableShape.Ring(20, new double[]{48, 0.5, 56}, new double[]{0, 1, 0}, new double[]{0, 0, -1}, CableShape.SEAM));
        c.shape = CableShape.encode(new CableShape.Slice(List.of(l), List.of()), 2, 0, 3);
        List<String> wrapped = new ArrayList<>();
        VoxelGeometry.model(List.of(c), null).emit(f -> {
            if (f.uv == null || Math.abs(f.nx) > 0.5) return;   // (the caps)
            // (along x, v grows a sprite per 16 voxels: never falls, never runs faster or slower)
            for (int i = 0; i < f.n; i++)
                for (int j = 0; j < f.n; j++) {
                    double dx = f.xyz[3 * j] - f.xyz[3 * i], dv = f.uv[2 * j + 1] - f.uv[2 * i + 1];
                    if (dx > 1e-6 && Math.abs(dv - dx / 16) > 1e-3) {
                        wrapped.add(java.util.Arrays.toString(f.uv));
                        return;
                    }
                }
        });
        assertTrue(wrapped.isEmpty(), "quads wrapping the sprite: " + wrapped);
    }
}
