package mods.eln.misc;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Comparator;
import java.util.HashSet;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * The blocks of one tree, from where it is cut: logs that touch (corners too) up to RANGE steps on, and leaves up to
 * LEAF_RANGE steps, which carry it into no other tree joined by its crown alone; farther out only the leaves held by those
 * (the game's own distance from a log rises from one to the next), which would decay (placed ones never do). The nearest come first. The Electrical
 * Axe and a robot's Saw both fell by it (the rule is Botania's Terra Truncator's, used with its licence's permission).
 */
public final class TreeWalk {
    public static final int RANGE = 32, LEAF_RANGE = 3;

    private record Step(BlockPos at, int range) {
    }

    private final PriorityQueue<Step> todo = new PriorityQueue<>(Comparator.comparingInt((Step s) -> -s.range));
    private final Set<BlockPos> done = new HashSet<>();
    /** Nothing below this is the tree's. */
    private final int floor;
    private boolean cutShort;

    private TreeWalk(int floor) {
        this.floor = floor;
    }

    public static TreeWalk from(BlockPos cut, int floor) {
        TreeWalk w = new TreeWalk(floor);
        w.todo.add(new Step(cut, RANGE));
        return w;
    }

    /** It came to where nothing is loaded, and went no further there. */
    public boolean cutShort() {
        return cutShort;
    }

    public static boolean isTree(BlockState s) {
        return s.is(BlockTags.LOGS) || s.is(BlockTags.LEAVES);
    }

    /** The next block (the first: where it is cut, whatever is there now); null: that was all. It loads no chunk (cutShort). */
    public @org.jspecify.annotations.Nullable BlockPos next(Level level) {
        for (Step s; (s = todo.poll()) != null; ) {
            if (s.range <= 0 || !done.add(s.at)) continue;
            int far = s.range == 1 && level.isLoaded(s.at) ? level.getBlockState(s.at).getValueOrElse(LeavesBlock.DISTANCE, 0) : 0;
            for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                BlockPos p = s.at.offset(dx, dy, dz);
                if (p.getY() < floor || level.isOutsideBuildHeight(p) || done.contains(p)) continue;
                if (!level.isLoaded(p)) {
                    cutShort = true;
                    continue;
                }
                BlockState b = level.getBlockState(p);
                if (!isTree(b)) continue;
                int range = b.is(BlockTags.LOGS) ? s.range - 1 : Math.min(LEAF_RANGE, s.range - 1);
                if (range == 0 && far > 0 && Math.abs(dx) + Math.abs(dy) + Math.abs(dz) == 1
                    && b.getValueOrElse(LeavesBlock.DISTANCE, 0) == far + 1 && !b.getValueOrElse(LeavesBlock.PERSISTENT, false)) range = 1;
                todo.add(new Step(p, range));
            }
            return s.at;
        }
        return null;
    }
}
