package mods.eln.bed;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;

/**
 * Where the blocks on beds really are: plots far out in the bed's own level (as Sable keeps its). Nothing here looks at
 * the world, so asking whether a place is in a plot costs two comparisons.
 */
public final class PlotGrid {
    /** The grid's first chunk, x and z (Sable's own plots start at +1,280,000: ours keep out of them, or it would hide them from a converter); chunks between plots; plots in a row. */
    private static final int ORIGIN = -1_280_000, SPACING = 8, ROW = 1024;
    /** The deck's height: there is room for a load at it in the Nether and the End too. (Plots have no land.) */
    public static final int DECK_Y = 128;
    /** The deck: 3 wide and 4 long (the front at MAX_Z), from its anchor block; what stands on it is up to HEIGHT high. */
    public static final int HALF_X = 1, MIN_Z = -2, MAX_Z = 1, HEIGHT = 3;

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

    /** Is one of these places on a deck and the other in the world, or on another? Then there is no way between them, near as they look. */
    public static boolean apart(int cx, int cz, int cx2, int cz2) {
        boolean a = containsChunk(cx, cz), b = containsChunk(cx2, cz2);
        return a != b || a && plotOf(cx, cz) != plotOf(cx2, cz2);
    }

    public static ChunkPos chunk(int plot) {
        return new ChunkPos(ORIGIN + plot % ROW * SPACING, ORIGIN + plot / ROW * SPACING);
    }

    /** How many plots there are. */
    public static final int COUNT = ROW * ROW;

    /** The floor's block just behind and under the deck's middle. */
    public static BlockPos anchor(int plot) {
        ChunkPos c = chunk(plot);
        return new BlockPos((c.x() << 4) + 8, DECK_Y, (c.z() << 4) + 8);
    }

    /** The deck's middle, on top of its floor, from the anchor. */
    public static final net.minecraft.world.phys.Vec3 MIDDLE = new net.minecraft.world.phys.Vec3(0.5, 1, (MIN_Z + MAX_Z + 1) / 2.0);

    /** ... in the level. */
    public static net.minecraft.world.phys.Vec3 middle(int plot) {
        return net.minecraft.world.phys.Vec3.atLowerCornerOf(anchor(plot)).add(MIDDLE);
    }

    /** The room on the deck: what a trailer carries is here. */
    public static Iterable<BlockPos> room(int plot) {
        BlockPos a = anchor(plot);
        return BlockPos.betweenClosed(a.offset(-HALF_X, 1, MIN_Z), a.offset(HALF_X, HEIGHT, MAX_Z));
    }

    /** The room, the floor under it and the edges round it. */
    public static Iterable<BlockPos> shell(int plot) {
        BlockPos a = anchor(plot);
        return BlockPos.betweenClosed(a.offset(-HALF_X - 1, 0, MIN_Z - 1), a.offset(HALF_X + 1, HEIGHT + 1, MAX_Z + 1));
    }

    public static boolean inRoom(BlockPos p) {
        BlockPos o = p.subtract(anchor(plotOf(p.getX() >> 4, p.getZ() >> 4)));
        return o.getY() > 0 && inFloor(o) && o.getY() <= HEIGHT;
    }

    /** Is this place, from the anchor, over (or in) the floor? */
    public static boolean inFloor(BlockPos o) {
        return Math.abs(o.getX()) <= HALF_X && o.getZ() >= MIN_Z && o.getZ() <= MAX_Z;
    }
}
