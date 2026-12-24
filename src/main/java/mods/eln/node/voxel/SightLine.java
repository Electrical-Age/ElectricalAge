package mods.eln.node.voxel;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/**
 * Which block the crosshair is on, where voxel blocks are concerned (#661); what in that block is VoxelPick's. The
 * outline stands 2 voxels proud of every part, so a thin cable is easy to hit, but the game's ray stops at the first
 * outline it touches: a pipe it only brushed was picked over a cable behind it looked at squarely. So a ray that enters
 * no part, device or imitated block of the first voxel block goes on, and if it then enters a part or device of another
 * voxel block, within reach and before any other block's outline or an entity, that block is the one aimed at. Else it
 * is the first block as before: a thin cable on a wall or floor is as easy to hit as ever.
 * <p>
 * The one rule for both sides: the client's crosshair (LocalPlayerMixin; Jade follows it, VoxelProbe.sight) and every
 * trace the server makes of its own. Only a hit on a voxel block is looked at any further.
 */
public final class SightLine {
    private SightLine() {
    }

    /** What the viewer looks at within reach: its own ray (Entity.pick), looked on along. */
    public static HitResult pick(Entity viewer, double reach) {
        return lookOn(viewer, 1f, reach, viewer.pick(reach, 1f, false));
    }

    /** The rule: first, the result of viewer's ray at that partial tick, or the hit on the voxel block it goes on to. */
    public static HitResult lookOn(Entity viewer, float partial, double reach, HitResult first) {
        if (!(first instanceof BlockHitResult at) || at.getType() != HitResult.Type.BLOCK) return first;
        Level level = viewer.level();
        VoxelNodeEntity e = voxel(level, level.getBlockState(at.getBlockPos()), at.getBlockPos());
        if (e == null) return first;
        Vec3 eye = viewer.getEyePosition(partial), look = viewer.getViewVector(partial), hit = at.getLocation();
        // (a hit off this line was traced from elsewhere, by another mod's camera: its own business)
        Vec3 dir = look.normalize();
        if (hit.distanceToSqr(eye.add(dir.scale(hit.subtract(eye).dot(dir)))) > 1e-6) return first;
        if (e.touch(eye, hit) != VoxelPick.Touch.BRUSHED) return first;
        BlockHitResult next = walk(viewer, eye, eye.add(look.scale(reach)), at.getBlockPos(), null);
        if (next == null) return first;
        // (an entity before it is in the way: the first block stays, as the game's own ray has it)
        var box = viewer.getBoundingBox().expandTowards(look.scale(reach)).inflate(1);
        return ProjectileUtil.getEntityHitResult(viewer, eye, next.getLocation(), box, EntitySelector.CAN_BE_PICKED,
            eye.distanceToSqr(next.getLocation())) == null ? next : first;
    }

    /**
     * The player's ray in the block at pos, which the player's client named (breaking, a left-click, a middle-click send
     * the block, not the ray): the first block it touches, or one past nothing but voxel blocks. The client has already
     * chosen between those by the rule; asked again here with an eye that lags, the answer could be the other one, and the
     * break refused. Null if the ray is not in pos.
     */
    static BlockHitResult pickIn(Player player, double reach, BlockPos pos) {
        if (!(player.pick(reach, 1f, false) instanceof BlockHitResult first)) return null;
        if (first.getBlockPos().equals(pos)) return first;
        if (first.getType() != HitResult.Type.BLOCK || voxel(player.level(), player.level().getBlockState(first.getBlockPos()), first.getBlockPos()) == null)
            return null;
        Vec3 eye = player.getEyePosition(1f);
        return walk(player, eye, eye.add(player.getViewVector(1f).scale(reach)), first.getBlockPos(), pos);
    }

    /** Along the ray past the block at after: the hit on the first voxel block it enters something of (named: on the
     *  voxel block there, whatever is entered before), or null where another block or an imitated one comes first. */
    private static BlockHitResult walk(Entity viewer, Vec3 eye, Vec3 to, BlockPos after, BlockPos named) {
        Level level = viewer.level();
        CollisionContext context = CollisionContext.of(viewer);
        BlockHitResult[] found = {null};
        boolean[] past = {false};
        BlockGetter.traverseBlocks(eye, to, level, (l, pos) -> {
            if (!past[0]) {
                past[0] = pos.equals(after);
                return null;
            }
            BlockState state = l.getBlockState(pos);
            if (state.isAir()) return null;
            BlockHitResult h = l.clipWithInteractionOverride(eye, to, pos.immutable(), state.getShape(l, pos, context), state);
            if (h == null) return null;
            VoxelNodeEntity e = voxel(l, state, pos);
            if (e == null) return true;
            if (named != null) {
                if (!pos.equals(named)) return null;
            } else {
                VoxelPick.Touch t = e.touch(eye, h.getLocation());
                if (t == VoxelPick.Touch.BRUSHED) return null;
                if (t == VoxelPick.Touch.BLOCKED) return true;
            }
            found[0] = h;
            return true;
        }, l -> true);
        return found[0];
    }

    private static VoxelNodeEntity voxel(Level level, BlockState state, BlockPos pos) {
        return state.getBlock() instanceof VoxelNodeBlock && level.getBlockEntity(pos) instanceof VoxelNodeEntity e ? e : null;
    }
}
