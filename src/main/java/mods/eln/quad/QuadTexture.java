package mods.eln.quad;

import org.erisia.cad.tex.Sheet;

/**
 * The quadcopter's entity texture (textures/entity/quadcopter.png), painted from QuadShape's regions as BikeTexture
 * paints the bike's. FRAME, GUARD and SEAT are neutral greys that QuadRenderer tints per dye group; the tank is red,
 * as a fuel can is, with a filler cap on its top row.
 * <p>
 * Regenerate after changing QuadShape: ./gradlew quadTexture (QuadTextureTest fails until the PNG matches).
 */
public final class QuadTexture {
    private QuadTexture() {
    }

    static final long SEED = 20261220;
    static final int NEUTRAL = 0xE2E2E2, METAL = 0xB0B6BC, TANK = 0xB8302A, ENGINE = 0x3A3C40, BLACK = 0x1C1C1E;

    public static Sheet paint() {
        Sheet s = new Sheet(QuadShape.TEX_W, QuadShape.TEX_H, SEED);
        int[][] r = QuadShape.REGIONS, size = QuadShape.REGION_SIZE;
        // frame: plain, a lighter edge row
        s.region(r[0][0], r[0][1], size[0][0], size[0][1], NEUTRAL, 0.05, (x, y) -> y == 0 ? 0xF4F4F4 : -1);
        s.region(r[1][0], r[1][1], size[1][0], size[1][1], METAL, 0.06, (x, y) -> (x + y) % 4 == 0 ? 0x9AA0A6 : -1);
        s.region(r[2][0], r[2][1], size[2][0], size[2][1], TANK, 0.05, (x, y) -> y == 0 && x % 6 == 2 ? 0xD8D8D0 : -1);
        // the engine: cooling fins, every other row darker
        s.region(r[3][0], r[3][1], size[3][0], size[3][1], ENGINE, 0.06, (x, y) -> y % 2 == 1 ? 0x2A2C30 : -1);
        // the seat: a plank, its grain along x
        s.region(r[4][0], r[4][1], size[4][0], size[4][1], NEUTRAL, 0.08, (x, y) -> (x * 7 + y * 13) % 11 == 0 ? 0xC8C8C8 : -1);
        s.region(r[5][0], r[5][1], size[5][0], size[5][1], BLACK, 0.06, null);
        s.region(r[6][0], r[6][1], size[6][0], size[6][1], NEUTRAL, 0.05, null);
        return s;
    }

    /** Usage: QuadTexture PNG. */
    public static void main(String[] args) throws java.io.IOException {
        paint().writePng(java.nio.file.Path.of(args[0]));
    }
}
