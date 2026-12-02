package mods.eln.node.voxel;

import org.erisia.cad.tex.Sheet;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** The rimmed jacket sprites (tools/cable_rim_sprites.py) are their base scaled to 128x64, darkened on the rim of their
 *  width as the script's rule says, for every tier's sprite (Baughn 2026-12-02). */
public class CableRimSpriteTest {
    static final double RIM = 0.25, DARK = 0.45;

    static boolean rim(double u, double half) {
        double d = Math.abs(u - 0.25) * 32;
        return u < 0.5 && half - RIM < d && d < half + 2 * RIM;
    }

    @Test
    void everyTierAndWidthHasItsRim() throws Exception {
        Path tex = Path.of(System.getProperty("eln.resources"), "assets/eln/textures");
        for (int tier = 0; tier < CablePart.TIERS.length; tier++)
            for (int w = 1; w <= 4; w++) {
                String id = VoxelGeometry.jacketSprite(tier, w).getPath(), base = VoxelGeometry.cableSprite(tier).getPath();
                int[] rs = new int[2], bs = new int[2];
                int[] r = Sheet.readPng(tex.resolve(id + ".png"), rs), b = Sheet.readPng(tex.resolve(base + ".png"), bs);
                assertEquals(128, rs[0], id);
                assertEquals(64, rs[1], id);
                for (int y = 0; y < 64; y++)
                    for (int x = 0; x < 128; x++) {
                        int src = b[(y * bs[1] / 64) * bs[0] + x * bs[0] / 128], got = r[y * 128 + x];
                        boolean dark = rim((x + 0.5) / 128, w / 2.0);
                        for (int sh = 0; sh < 24; sh += 8) {
                            int want = (src >> sh) & 255;
                            if (dark) want = (int) (want * DARK + 0.5);
                            assertEquals(want, (got >> sh) & 255, 1, id + " at " + x + "," + y);
                        }
                    }
            }
    }
}
