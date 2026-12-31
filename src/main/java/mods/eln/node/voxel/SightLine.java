package mods.eln.node.voxel;

import mods.eln.node.NodeBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Which block the crosshair is on, where voxel blocks are concerned (#661); what in that block is VoxelPick's. The
 * outline stands 2 voxels proud of every part, so a thin cable is easy to hit, but the game's ray stops at the first
 * outline it touches: a pipe it only brushed was picked over a cable behind it looked at squarely. So a ray that enters
 * no part, device or imitated block of the first voxel block goes on, and if it then enters a part or device of another
 * voxel block, within reach and before any other block's outline or an entity, that block is the one aimed at. Else it
 * is the first block as before: a thin cable on a wall or floor is as easy to hit as ever.
 * <p>
 * The one rule for both sides: the client's crosshair (LocalPlayerMixin; Jade follows it, VoxelProbe.sight), an item's own
 * trace (a bucket's: ItemPickMixin) and every trace the server makes of its own. Only a hit on a voxel block is looked at
 * any further. Not with a block in the main hand: it is placed against what is clicked, and against a cable right behind
 * the pipe it would have to stand in the pipe's own block.
 */
public final class SightLine {
    private SightLine() {
    }

    /** What the viewer looks at within reach: its own ray (Entity.pick), looked on along, or the block on a trailer's deck before it. */
    public static HitResult pick(Entity viewer, double reach) {
        HitResult clicked = mods.eln.bed.BedView.pickInClick(viewer, reach);
        if (clicked != null) return clicked;
        return mods.eln.bed.BedView.pick(viewer, 1f, reach, lookOn(viewer, 1f, reach, viewer.pick(reach, 1f, false)));
    }

    /** The rule: first, the result of viewer's ray at that partial tick, or the hit on the voxel block it goes on to. */
    public static HitResult lookOn(Entity viewer, float partial, double reach, HitResult first) {
        return first instanceof BlockHitResult at
            ? lookOn(viewer, viewer.getEyePosition(partial), viewer.getViewVector(partial), reach, at, ClipContext.Fluid.NONE) : first;
    }

    /** lookOn for the ray from eye along look, which may stop at fluid too: one it meets on the way to that voxel block is
     *  what it hits. */
    public static BlockHitResult lookOn(Entity viewer, Vec3 eye, Vec3 look, double reach, BlockHitResult first, ClipContext.Fluid fluid) {
        if (first.getType() != HitResult.Type.BLOCK) return first;
        VoxelNodeEntity e = voxel(viewer.level(), first.getBlockPos());
        if (e == null || viewer instanceof LivingEntity l && isBlock(l.getMainHandItem().getItem())) return first;
        if (fluid.canPick(viewer.level().getFluidState(first.getBlockPos()))) return first;   // (a waterlogged pipe: its water)
        Vec3 hit = first.getLocation();
        // (a hit off this line was traced from elsewhere, by another mod's camera: its own business)
        Vec3 dir = look.normalize();
        if (hit.distanceToSqr(eye.add(dir.scale(hit.subtract(eye).dot(dir)))) > 1e-6) return first;
        if (e.touch(eye, hit) != VoxelPick.Touch.BRUSHED) return first;
        BlockHitResult next = walk(viewer, eye, eye.add(look.scale(reach)), first.getBlockPos(), null, fluid);
        if (next == null) return first;
        // (an entity before it is in the way: the first block stays, as the game's own ray has it)
        var box = viewer.getBoundingBox().expandTowards(look.scale(reach)).inflate(1);
        return ProjectileUtil.getEntityHitResult(viewer, eye, next.getLocation(), box, EntitySelector.CAN_BE_PICKED,
            eye.distanceToSqr(next.getLocation())) == null ? next : first;
    }

    /** An item that places a whole block (a six-node device goes into a voxel block, but for
     *  the outside of what it imitates, which the ray never passes: DeviceTarget). */
    private static boolean isBlock(Item item) {
        return item instanceof BlockItem || item instanceof mods.eln.node.transparent.TransparentNodeItem;
    }

    /**
     * The player's ray in the block at pos, which the player's client named (breaking, a left-click, a middle-click send
     * the block, not the ray): the first block it touches, or one past nothing but voxel blocks, and no block one of them
     * imitates. The client has already
     * chosen between those by the rule; asked again here with an eye that lags, the answer could be the other one, and the
     * break refused. Null if the ray is not in pos.
     */
    static BlockHitResult pickIn(Player player, double reach, BlockPos pos) {
        if (mods.eln.bed.PlotGrid.contains(pos)) return pick(player, reach) instanceof BlockHitResult h && h.getBlockPos().equals(pos) ? h : null;
        if (!(player.pick(reach, 1f, false) instanceof BlockHitResult first)) return null;
        if (first.getBlockPos().equals(pos)) return first;
        VoxelNodeEntity e = first.getType() == HitResult.Type.BLOCK ? voxel(player.level(), first.getBlockPos()) : null;
        Vec3 eye = player.getEyePosition(1f), to = eye.add(player.getViewVector(1f).scale(reach));
        return e == null || e.hostBetween(eye, to) ? null : walk(player, eye, to, first.getBlockPos(), pos, ClipContext.Fluid.NONE);
    }

    /** Along the ray past the block at after: the hit on the first voxel block it enters something of (named: on the
     *  voxel block there, whatever is entered before), or null where another block or an imitated one comes first. Where
     *  there is such a hit, the hit on the first fluid before it, if any. */
    private static BlockHitResult walk(Entity viewer, Vec3 eye, Vec3 to, BlockPos after, BlockPos named, ClipContext.Fluid fluid) {
        Level level = viewer.level();
        ClipContext context = new ClipContext(eye, to, ClipContext.Block.OUTLINE, fluid, viewer);
        BlockHitResult[] found = {null}, wet = {null};
        boolean[] past = {false};
        BlockGetter.traverseBlocks(eye, to, level, (l, pos) -> {
            if (!past[0]) {
                past[0] = pos.equals(after);
                return null;
            }
            BlockState state = l.getBlockState(pos);
            if (state.isAir()) return null;
            FluidState f = state.getFluidState();
            if (wet[0] == null && !f.isEmpty()) wet[0] = context.getFluidShape(f, l, pos).clip(eye, to, pos.immutable());
            BlockHitResult h = l.clipWithInteractionOverride(eye, to, pos.immutable(), context.getBlockShape(state, l, pos), state);
            if (h == null) return null;
            VoxelNodeEntity e = voxel(l, pos);
            if (e == null) return true;
            if (named != null) {
                if (!pos.equals(named)) return e.hostBetween(eye, to) ? true : null;
            } else {
                VoxelPick.Touch t = e.touch(eye, h.getLocation());
                if (t == VoxelPick.Touch.BRUSHED) return null;
                if (t == VoxelPick.Touch.BLOCKED) return true;
            }
            found[0] = wet[0] != null && eye.distanceToSqr(wet[0].getLocation()) < eye.distanceToSqr(h.getLocation()) ? wet[0] : h;
            return true;
        }, l -> true);
        return found[0];
    }

    private static VoxelNodeEntity voxel(Level level, BlockPos pos) {
        return NodeBlock.tileAt(level, pos, VoxelNodeEntity.class);
    }
}
