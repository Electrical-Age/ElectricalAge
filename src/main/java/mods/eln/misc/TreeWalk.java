package mods.eln.misc;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * The blocks of one tree, from where it is cut: logs that touch (corners too) up to RANGE steps on, and leaves up to
 * LEAF_RANGE steps, which carry it into no other tree joined by its crown alone. The nearest come first. The Electrical
 * Axe and a robot's Saw both fell by it (the rule is Botania's Terra Truncator's, used with its licence's permission).
 */
public final class TreeWalk {
    public static final int RANGE = 32, LEAF_RANGE = 3;

    private record Step(BlockPos at, int range) {
        static final Codec<Step> CODEC = RecordCodecBuilder.create(i -> i.group(
            BlockPos.CODEC.fieldOf("at").forGetter(Step::at), Codec.INT.fieldOf("range").forGetter(Step::range)).apply(i, Step::new));
    }

    private final PriorityQueue<Step> todo = new PriorityQueue<>(Comparator.comparingInt((Step s) -> -s.range));
    private final Set<BlockPos> done = new HashSet<>();
    /** Nothing below this is the tree's. */
    private final int floor;
    private boolean cutShort;

    /** Saved, it keeps what is left to do (what was cut is gone by then). */
    public static final Codec<TreeWalk> CODEC = RecordCodecBuilder.create(i -> i.group(
        Step.CODEC.listOf().fieldOf("todo").forGetter(w -> List.copyOf(w.todo)),
        Codec.INT.fieldOf("floor").forGetter(w -> w.floor)).apply(i, (todo, floor) -> {
            TreeWalk w = new TreeWalk(floor);
            w.todo.addAll(todo);
            return w;
        }));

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
            for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                BlockPos p = s.at.offset(dx, dy, dz);
                if (p.getY() < floor || done.contains(p)) continue;
                if (!level.isLoaded(p)) {
                    cutShort = true;
                    continue;
                }
                BlockState b = level.getBlockState(p);
                if (isTree(b)) todo.add(new Step(p, b.is(BlockTags.LOGS) ? s.range - 1 : Math.min(LEAF_RANGE, s.range - 1)));
            }
            return s.at;
        }
        return null;
    }
}
