package mods.eln.node.voxel;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The three pipes before sizes (Baughn 2026-12-05: one size list, no implicit multiplier) keep their exact numbers. */
class PipeSpecTest {
    private static void same(double want, double got, String what) {
        assertEquals(want, got, Math.abs(want) * 1e-12, what);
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
        assertEquals("large alloy", new PipeSpec(6, true, true).name());
        assertEquals("1.25 alloy", new PipeSpec(1.25, true, false).name());
        assertEquals("XL Light Iron", new PipeSpec(6, false, true).title());
    }
}
