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
        // (a trim drawing the far end back to 12; a piece with no shape keeps none)
        List<CableShape.Ring> rt = CableShape.decode(c.shapeUnder(new CablePart(1, 0, new int[]{0, 0, 8, 12, 0, 8}))).chains().get(0);
        assertEquals(2, rt.size());
        assertArrayEquals(new double[]{12, 0.5, 8}, rt.get(1).c(), 1e-12);
        c.shape = null;
        assertNull(c.shapeUnder(new CablePart(1, 0, new int[]{0, 0, 8, 6, 0, 8})));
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
