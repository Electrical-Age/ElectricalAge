package mods.eln.node.voxel;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The three pipes before sizes (Baughn 2026-12-05: one size list, no implicit multiplier) keep their exact numbers. */
class PipeSpecTest {
    private static void same(double want, double got, String what) {
        assertEquals(want, got, what);   // (bit for bit)
    }

    @Test
    void oldPipesKeepTheirNumbers() {
        // (the literal tables PipePart had before PipeSpec)
        double[] grid = {2, 2, 6}, drawn = {1.0, 1.5, 6.0}, vol = {0.00003, 0.00003 * 2.25, 0.00003 * 2.25 * 16},
            k = {3e-11, 3e-11 * 2.25, 3e-11 * 2.25 * Math.pow(4, 2.5)}, wallC = {180, 270, 1080}, wallIn = {2, 3, 12}, wallUa = {0.25, 0.375, 1.5},
            work = {20e5, 100e5, 40e5}, burst = {25e5, 300e5, 120e5}, soft = {573.15, 873.15, 873.15}, relief = {10e5, 100e5, 40e5};
        for (int t = 0; t < 3; t++) {
            PipeSpec s = PipeSpec.ofTier(t);
            assertEquals(t, s.legacyTier());
            same(grid[t], s.grid(), "grid " + t);
            same(drawn[t], s.drawn(), "drawn " + t);
            same(vol[t], s.volumePerBlock(), "volume " + t);
            same(k[t], s.kPerBlock(), "conductance " + t);
            same(wallC[t], s.wallCPerBlock(), "wall C " + t);
            same(wallIn[t], s.wallInUaPerBlock(), "wall in " + t);
            same(wallUa[t], s.wallUaPerBlock(), "wall out " + t);
            same(work[t], s.workingPa(), "working " + t);
            same(burst[t], s.burstPa(), "burst " + t);
            same(soft[t], s.softK(), "soft " + t);
            same(relief[t], s.reliefPa(), "relief " + t);
        }
    }

    @Test
    void sizesAreSmoothAndFitTheGrid() {
        double lastK = 0;
        for (double size : PipeSpec.SIZES) {
            PipeSpec s = new PipeSpec(size, false, false);
            assertTrue(s.kPerBlock() > lastK, "conductance grows with size");
            lastK = s.kPerBlock();
            assertTrue(s.grid() % 2 == 0 && s.grid() >= s.drawn(), "grid even and at least the drawn width: " + size);
        }
        PipeSpec light = new PipeSpec(1, false, true);
        same(8e5, light.workingPa(), "a light iron wall: 0.4 of 20 bar");
        same(8e5, light.reliefPa(), "its relief under the iron's 10 bar default");
        assertEquals("XL light alloy", new PipeSpec(6, true, true).name());
        assertEquals("1.25 alloy", new PipeSpec(1.25, true, false).name());
        assertEquals("XL Light Iron", new PipeSpec(6, false, true).title());
    }

    @Test
    void wireRoundTripKeepsTheSpec() throws java.io.IOException {
        PipePart p = new PipePart(new PipeSpec(1.25, true, true), new int[]{8, 0, 8, 8, 16, 8});
        p.burst = true;
        var bytes = new java.io.ByteArrayOutputStream();
        p.serialize(new java.io.DataOutputStream(bytes));
        PipePart q = PipePart.deserialize(new java.io.DataInputStream(new java.io.ByteArrayInputStream(bytes.toByteArray())));
        assertEquals(p.spec, q.spec);
        assertTrue(q.burst);
        assertEquals(java.util.Arrays.toString(p.points), java.util.Arrays.toString(q.points));
    }

    @Test
    void savesWriteSizeOnlyForNewSpecs() {
        var legacy = new net.minecraft.nbt.CompoundTag();
        new PipePart(1, new int[]{0, 8, 8, 16, 8, 8}).write(legacy);
        assertTrue(!legacy.contains("size") && legacy.getIntOr("tier", -1) == 1, "the alloy pipe saves as before: " + legacy);
        var custom = new net.minecraft.nbt.CompoundTag();
        new PipePart(new PipeSpec(2, false, false), new int[]{0, 8, 8, 16, 8, 8}).write(custom);
        assertEquals(2.0, custom.getDoubleOr("size", 0));
        assertEquals(0, custom.getIntOr("tier", -1), "an older jar loads a size-2 iron pipe as iron");
    }

    @Test
    void corruptSizesAreMadeSafe() {
        assertEquals(1.0, PipeSpec.saneSize(Double.NaN));
        assertEquals(0.5, PipeSpec.saneSize(-3));
        assertEquals(PipeSpec.XL, PipeSpec.saneSize(1e9));
    }

    @Test
    void junctionsTakeTheWiderSizeAndTheWeakerRating() {
        for (int a = 0; a < 3; a++)
            for (int b = 0; b < 3; b++) {
                PipeSpec j = PipeSpec.junctionOf(PipeSpec.ofTier(a), PipeSpec.ofTier(b));
                assertEquals(Math.max(PipeSpec.ofTier(a).size(), PipeSpec.ofTier(b).size()), j.size(), a + " with " + b + ": the wider's size");
                assertEquals(Math.min(PipeSpec.ofTier(a).workingPa(), PipeSpec.ofTier(b).workingPa()), j.workingPa(), a + " with " + b + ": the weaker pipe's rating");
            }
        assertEquals(new PipeSpec(PipeSpec.XL, false, false), PipeSpec.junctionOf(new PipeSpec(PipeSpec.XL, false, false), new PipeSpec(0.75, true, false)),
            "XL iron and 0.75 alloy: an XL tee of iron");
        assertEquals(new PipeSpec(1, false, true), PipeSpec.junctionOf(new PipeSpec(1, true, false), new PipeSpec(1, false, true)), "same size: the weaker");
    }

    @Test
    void junctionWireRoundTrip() throws java.io.IOException {
        JunctionPart j = new JunctionPart(8, 8, 8, new PipeSpec(2, true, true));
        var bytes = new java.io.ByteArrayOutputStream();
        j.serialize(new java.io.DataOutputStream(bytes));
        JunctionPart k = JunctionPart.deserialize(new java.io.DataInputStream(new java.io.ByteArrayInputStream(bytes.toByteArray())));
        assertEquals(j.spec, k.spec);
        assertEquals(8, k.x);
    }
}
