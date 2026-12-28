package mods.eln.robotics.module;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import mods.eln.misc.TreeWalk;
import mods.eln.node.OwnerActs;
import mods.eln.robotics.bogie.Protocol.Result;
import mods.eln.robotics.bogie.RobotBogie;
import mods.eln.robotics.bogie.RobotDriver;
import mods.eln.robotics.motion.Drive;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * One use of a saw (Baughn 2026-12-28: the whole tree): it looks over the tree in front of it from the cut up (TreeWalk),
 * then takes it down, each block paid for from the rail before it goes, and asked for in the name of who told it to. The
 * leaves go first, the farthest from a log before the others: cut off from their logs they would be gone by themselves
 * before their turn, their saplings on the ground.
 * What falls goes into the robot's crates, else to the ground.
 */
public final class SawJob {
    /** The saw's motor, W, and what a log and a block of leaves take, J. */
    static final double WATTS = 2000, LOG_J = 500, LEAF_J = 50;
    /** The most blocks looked at in a tick. */
    private static final int LOOK = 64;

    private final BlockPos cut;
    private final UUID who;
    /** While it looks: saved then, it looks again from the start. */
    private @Nullable TreeWalk tree;
    /** What it found so far; `far`: how many leaves from a log, as the game counts it (0: a log). */
    private record Found(BlockPos at, int far) {
    }

    private final List<Found> found = new ArrayList<>();
    /** What is left to take down, in the order it goes; the first is not paid for yet. */
    private final ArrayDeque<BlockPos> todo = new ArrayDeque<>();
    private double joules;
    /** What went wrong on the way, the first of it (OK: nothing). */
    private Result trouble;
    private int waited;

    public static final Codec<SawJob> CODEC = RecordCodecBuilder.create(i -> i.group(
        BlockPos.CODEC.fieldOf("cut").forGetter(j -> j.cut),
        UUIDUtil.CODEC.fieldOf("who").forGetter(j -> j.who),
        BlockPos.CODEC.listOf().optionalFieldOf("todo").forGetter(j -> j.tree != null ? Optional.empty() : Optional.of(List.copyOf(j.todo))),
        Codec.INT.xmap(Result::byId, r -> r.id).optionalFieldOf("trouble", Result.OK).forGetter(j -> j.trouble)
    ).apply(i, (cut, who, todo, trouble) -> {
        SawJob j = new SawJob(cut, who);
        todo.ifPresent(all -> {
            j.tree = null;
            j.todo.addAll(all);
        });
        j.trouble = trouble;
        return j;
    }));

    private SawJob(BlockPos cut, UUID who) {
        this.cut = cut;
        tree = TreeWalk.from(cut, cut.getY());
        this.who = who;
        trouble = Result.OK;
    }

    /** Fell what stands here. */
    public static SawJob at(BlockPos cut, UUID who) {
        return new SawJob(cut, who);
    }

    /** It waits for power. */
    public boolean starved() {
        return waited > 0;
    }

    private void trouble(Result r) {
        if (trouble == Result.OK) trouble = r;
    }

    /** A tick of it; null: there is more to do, else how it came out. */
    public @Nullable Result tick(RobotBogie r) {
        ServerLevel l = (ServerLevel) r.level();
        if (r.supply(r.rail()) < Drive.STALL_SHARE) return ++waited >= RobotDriver.GIVE_UP_TICKS ? Result.LOW_POWER : null;
        waited = 0;
        joules += r.take(r.rail(), WATTS / 20);
        for (int i = 0; i < LOOK; i++) {
            if (tree != null) {
                look(l);
                continue;
            }
            BlockPos at = todo.peek();
            if (at == null) return trouble;
            BlockState s = RobotBogie.ticks(l, at) ? l.getBlockState(at) : null;
            if (s == null) trouble(Result.UNLOADED_EDGE);
            else if (TreeWalk.isTree(s)) {
                if (RobotBogie.timeStops.test(l, at)) trouble(Result.STASIS);
                else {
                    double cost = s.is(BlockTags.LOGS) ? LOG_J : LEAF_J;
                    if (joules < cost) return null;
                    List<ItemStack> drops = OwnerActs.breakBlock(l, who, at, new ItemStack(Items.IRON_AXE));
                    if (drops == null) trouble(Result.CLAIM_DENIED);
                    else {
                        joules -= cost;
                        for (ItemStack d : drops) stow(r, l, at, d);
                    }
                }
            }
            todo.remove();
        }
        return null;
    }

    /** One block further through the tree; at its end, what is found is all there is to do. */
    private void look(ServerLevel l) {
        BlockPos p = tree.next(l);
        if (p != null && !l.isLoaded(p)) trouble(Result.UNLOADED_EDGE);   // (gone since the walk saw it)
        else if (p != null) {
            BlockState s = l.getBlockState(p);
            found.add(new Found(p, s.is(BlockTags.LOGS) ? 0 : s.getValueOrElse(LeavesBlock.DISTANCE, 1)));
        }
        else {
            if (tree.cutShort()) trouble(Result.UNLOADED_EDGE);
            tree = null;
            found.sort(Comparator.comparingInt(Found::far).reversed());   // (stable: the logs stay in the walk's order)
            for (Found f : found) todo.add(f.at);
            found.clear();
        }
    }

    private void stow(RobotBogie r, ServerLevel l, BlockPos from, ItemStack s) {
        var crates = r.crates();
        for (var c : crates) if (!s.isEmpty()) s = c.addItem(s);
        if (s.isEmpty()) return;
        if (!crates.isEmpty()) trouble(Result.FULL);
        Block.popResource(l, from, s);
    }
}
