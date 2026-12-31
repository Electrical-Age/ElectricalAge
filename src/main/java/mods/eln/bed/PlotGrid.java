package mods.eln.bed;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;

/**
 * Where the blocks on beds really are: plots far out in the bed's own level (as Sable keeps its). Nothing here looks at
 * the world, so asking whether a place is in a plot costs two comparisons.
 */
public final class PlotGrid {
    /** The grid's first chunk, x and z; chunks between plots; plots in a row. */
    private static final int ORIGIN = 1_280_000, SPACING = 8, ROW = 1024;
    /** The deck's height: over any land. */
    public static final int DECK_Y = 256;
    /** The deck reaches this far from its middle block, and what stands on it this high. */
    public static final int HALF_X = 1, HALF_Z = 2, HEIGHT = 3;

    private PlotGrid() {
    }

    public static boolean containsChunk(int cx, int cz) {
        return cx >= ORIGIN && cz >= ORIGIN && cx < ORIGIN + ROW * SPACING && cz < ORIGIN + ROW * SPACING;
    }

    public static boolean contains(double x, double z) {
        return x >= ORIGIN * 16.0 && z >= ORIGIN * 16.0 && x < (ORIGIN + ROW * SPACING) * 16.0 && z < (ORIGIN + ROW * SPACING) * 16.0;
    }

    public static boolean contains(BlockPos p) {
        return containsChunk(p.getX() >> 4, p.getZ() >> 4);
    }

    /** The plot this chunk belongs to. */
    public static int plotOf(int cx, int cz) {
        return (cz - ORIGIN) / SPACING * ROW + (cx - ORIGIN) / SPACING;
    }

    public static ChunkPos chunk(int plot) {
        return new ChunkPos(ORIGIN + plot % ROW * SPACING, ORIGIN + plot / ROW * SPACING);
    }

    /** The deck's middle block. */
    public static BlockPos anchor(int plot) {
        ChunkPos c = chunk(plot);
        return new BlockPos((c.x() << 4) + 8, DECK_Y, (c.z() << 4) + 8);
    }

    /** The deck and the room over it. */
    public static Iterable<BlockPos> blocks(int plot) {
        BlockPos a = anchor(plot);
        return BlockPos.betweenClosed(a.offset(-HALF_X, 0, -HALF_Z), a.offset(HALF_X, HEIGHT, HALF_Z));
    }
}
