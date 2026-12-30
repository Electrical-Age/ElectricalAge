package mods.eln.quadbike;

import org.erisia.cad.tex.Sheet;

/**
 * The quad bike's entity texture (textures/entity/quad_bike.png), painted from QuadBikeShape's regions as QuadTexture
 * paints the quadcopter's. PAINT, FENDER, SEAT and TRUNK are neutral greys that QuadBikeRenderer tints per dye group.
 * <p>
 * Regenerate after changing QuadBikeShape: ./gradlew quadBikeTexture (QuadBikeShapeTest fails until the PNG matches).
 */
public final class QuadBikeTexture {
    private QuadBikeTexture() {
    }

    static final long SEED = 20261230;
    static final int NEUTRAL = 0xE2E2E2, LAMP = 0xFFF4D0, TIRE = 0x26262A, METAL = 0x8E949A, ENGINE = 0x4A4C50, BLACK = 0x2A2C30, WOOD = 0xA87C48;

    public static Sheet paint() {
        Sheet s = new Sheet(QuadBikeShape.TEX_W, QuadBikeShape.TEX_H, SEED);
        int[][] r = QuadBikeShape.REGIONS, size = QuadBikeShape.REGION_SIZE;
        s.region(r[0][0], r[0][1], size[0][0], size[0][1], NEUTRAL, 0.05, null);
        s.region(r[1][0], r[1][1], size[1][0], size[1][1], NEUTRAL, 0.05, null);
        // the seats: seams across the padding
        s.region(r[2][0], r[2][1], size[2][0], size[2][1], NEUTRAL, 0.08, (x, y) -> y % 4 == 3 ? 0xBCBCBC : -1);
        s.region(r[3][0], r[3][1], size[3][0], size[3][1], LAMP, 0.04, null);
        s.region(r[4][0], r[4][1], size[4][0], size[4][1], TIRE, 0.1, null);
        // the cargo box: a darker rim where its lid shuts
        s.region(r[5][0], r[5][1], size[5][0], size[5][1], NEUTRAL, 0.05, (x, y) -> y == 6 ? 0xB4B4B4 : -1);
        s.region(r[6][0], r[6][1], size[6][0], size[6][1], METAL, 0.06, (x, y) -> (x + y) % 5 == 0 ? 0x7C8288 : -1);
        // the engine: cooling fins, every other row darker
        s.region(r[7][0], r[7][1], size[7][0], size[7][1], ENGINE, 0.06, (x, y) -> y % 2 == 1 ? 0x2E3034 : -1);
        s.region(r[8][0], r[8][1], size[8][0], size[8][1], BLACK, 0.08, null);
        // the folded table: planks, with a crafting table's grid
        s.region(r[9][0], r[9][1], size[9][0], size[9][1], WOOD, 0.07, (x, y) -> x % 4 == 1 || y % 3 == 1 ? 0x6E4C28 : -1);
        return s;
    }

    /** Usage: QuadBikeTexture PNG. */
    public static void main(String[] args) throws java.io.IOException {
        paint().writePng(java.nio.file.Path.of(args[0]));
    }
}
