package mods.eln.transparentnode.teleporter;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BubbleColumnBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Where a jump to coordinates lands (Baughn 2026-12-06: a 10 % Gaussian error; the error on x, y and z, then the
 * nearest safe spot): x and z are off by a Gaussian with sigma = 10 % of the trip, y by one with sigma = the smaller
 * of a third of the climb and 1 % of the trip (Baughn: else long jumps mostly ended in caves near bedrock), then the
 * column is searched up and down from that height for the nearest place to stand. A column with none takes a fresh error: the teleporter
 * makes one try a tick (each may load or generate a chunk), up to ATTEMPTS.
 */
public final class TeleportLanding {
    /** Sigma of the error on x and z, as a share of the trip's length. */
    public static final double ERROR = 0.1;
    /** Sigma of the error on y: the smaller of this share of the climb and Y_TRIP of the trip. */
    public static final double Y_CLIMB = 1.0 / 3, Y_TRIP = 0.01;
    public static final int ATTEMPTS = 8;

    private TeleportLanding() {
    }

    /** Sigma of the error on y for a jump of that length starting at height fromY. */
    public static double sigmaY(BlockPos aim, int fromY, double distance) {
        return Math.min(Math.abs(aim.getY() - fromY) * Y_CLIMB, distance * Y_TRIP);
    }

    /** The aim with its error (see the class), not yet clamped; fromY is the height the jump starts at. */
    public static BlockPos aimed(BlockPos aim, int fromY, double distance, RandomSource random) {
        double sigma = ERROR * distance, sy = sigmaY(aim, fromY, distance);
        return BlockPos.containing(aim.getX() + 0.5 + random.nextGaussian() * sigma, aim.getY() + 0.5 + random.nextGaussian() * sy,
            aim.getZ() + 0.5 + random.nextGaussian() * sigma);
    }

    /** The lowest feet height a search looks at. */
    public static int lowestFeet(Level level) {
        return level.getMinY() + 1;
    }

    /** The highest feet height a search looks at: the head stays in the world, and under a roof (the Nether's) below it. */
    public static int highestFeet(Level level) {
        var type = level.dimensionType();
        return type.hasCeiling() ? level.getMinY() + type.logicalHeight() - 2 : level.getMaxY() - 1;
    }

    /**
     * One try: the aim with its error, kept inside the world border, its chunk loaded (or generated), and the nearest
     * safe spot in that column; null when the column has none.
     */
    public static BlockPos attempt(ServerLevel level, BlockPos aim, int fromY, double distance, RandomSource random) {
        BlockPos p = aimed(aim, fromY, distance, random);
        var border = level.getWorldBorder();
        int x = (int) Math.max(Math.ceil(border.getMinX()) + 1, Math.min(Math.floor(border.getMaxX()) - 2, p.getX()));
        int z = (int) Math.max(Math.ceil(border.getMinZ()) + 1, Math.min(Math.floor(border.getMaxZ()) - 2, p.getZ()));
        level.getChunk(x >> 4, z >> 4);
        BlockPos found = nearestSafe(level, x, p.getY(), z, lowestFeet(level), highestFeet(level));
        return found != null && border.isWithinBounds(found) ? found : null;
    }

    /** The safe feet position in column (x, z) nearest to height y within [minY, maxY], the higher one on a tie; or null. */
    public static BlockPos nearestSafe(BlockGetter level, int x, int y, int z, int minY, int maxY) {
        y = Math.max(minY, Math.min(maxY, y));
        var p = new BlockPos.MutableBlockPos();
        for (int d = 0; y + d <= maxY || y - d >= minY; d++) {
            if (y + d <= maxY && safe(level, p.set(x, y + d, z))) return p.immutable();
            if (d > 0 && y - d >= minY && safe(level, p.set(x, y - d, z))) return p.immutable();
        }
        return null;
    }

    /**
     * A player can stand with their feet at feet: feet and head pass through and burn nothing, the head is out of any
     * liquid, nothing drags them down (a bubble column over magma), and the floor holds them (a sturdy top that doesn't
     * burn) or is water to float on.
     */
    public static boolean safe(BlockGetter level, BlockPos feet) {
        BlockPos head = feet.above(), floor = feet.below();
        BlockState f = level.getBlockState(feet), h = level.getBlockState(head), b = level.getBlockState(floor);
        if (!passable(level, feet, f) || !passable(level, head, h)) return false;
        if (!h.getFluidState().isEmpty()) return false;
        if (!f.getFluidState().isEmpty() && !f.getFluidState().is(FluidTags.WATER)) return false;
        if (dragsDown(f) || dragsDown(b)) return false;
        if (b.getFluidState().is(FluidTags.WATER)) return true;
        if (b.getFluidState().is(FluidTags.LAVA) || b.is(Blocks.MAGMA_BLOCK) || b.is(BlockTags.CAMPFIRES)) return false;
        return b.isFaceSturdy(level, floor, Direction.UP);
    }

    private static boolean dragsDown(BlockState s) {
        return s.is(Blocks.BUBBLE_COLUMN) && s.getValue(BubbleColumnBlock.DRAG_DOWN);
    }

    private static boolean passable(BlockGetter level, BlockPos pos, BlockState s) {
        if (!s.getCollisionShape(level, pos).isEmpty()) return false;
        if (s.getFluidState().is(FluidTags.LAVA) || s.is(BlockTags.FIRE)) return false;
        return !s.is(Blocks.SWEET_BERRY_BUSH) && !s.is(Blocks.WITHER_ROSE) && !s.is(Blocks.POWDER_SNOW)
            && !s.is(Blocks.COBWEB) && !s.is(Blocks.END_PORTAL) && !s.is(Blocks.NETHER_PORTAL);
    }
}
