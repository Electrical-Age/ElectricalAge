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
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * One use of a saw (Baughn 2026-12-28: the whole tree): it fells the tree in front of it from the cut up (TreeWalk), each
 * block paid for from the rail before it goes, and asked for in the name of who told it to. What falls goes into the
 * robot's crates, else to the ground.
 */
public final class SawJob {
    /** The saw's motor, W, and what a log and a block of leaves take, J. */
    static final double WATTS = 2000, LOG_J = 500, LEAF_J = 50;
    /** The most blocks looked at in a tick. */
    private static final int LOOK = 64;

    private final TreeWalk tree;
    private final UUID who;
    /** The block it is at, not paid for yet. */
    private @Nullable BlockPos at;
    private double joules;
    /** What went wrong on the way, the first of it (OK: nothing). */
    private Result trouble;
    private int waited;

    public static final Codec<SawJob> CODEC = RecordCodecBuilder.create(i -> i.group(
        TreeWalk.CODEC.fieldOf("tree").forGetter(j -> j.tree),
        UUIDUtil.CODEC.fieldOf("who").forGetter(j -> j.who),
        BlockPos.CODEC.optionalFieldOf("at").forGetter(j -> java.util.Optional.ofNullable(j.at)),
        Codec.INT.xmap(Result::byId, r -> r.id).optionalFieldOf("trouble", Result.OK).forGetter(j -> j.trouble)
    ).apply(i, (tree, who, at, trouble) -> {
        SawJob j = new SawJob(tree, who);
        j.at = at.orElse(null);
        j.trouble = trouble;
        return j;
    }));

    private SawJob(TreeWalk tree, UUID who) {
        this.tree = tree;
        this.who = who;
        trouble = Result.OK;
    }

    /** Fell what stands here. */
    public static SawJob at(BlockPos cut, UUID who) {
        return new SawJob(TreeWalk.from(cut, cut.getY()), who);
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
            if (at == null && (at = tree.next(l)) == null) {
                if (tree.cutShort()) trouble(Result.UNLOADED_EDGE);
                return trouble;
            }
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
            at = null;
        }
        return null;
    }

    private void stow(RobotBogie r, ServerLevel l, BlockPos from, ItemStack s) {
        var crates = r.crates();
        for (var c : crates) if (!s.isEmpty()) s = c.addItem(s);
        if (s.isEmpty()) return;
        if (!crates.isEmpty()) trouble(Result.FULL);
        Block.popResource(l, from, s);
    }
}
