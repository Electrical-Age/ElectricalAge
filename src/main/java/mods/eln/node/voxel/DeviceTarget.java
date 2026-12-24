package mods.eln.node.voxel;

import mods.eln.misc.Direction;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Where a click with a small device puts it: the block pos, on its face side. The click (SixNodeItem.useOn) and the
 * preview (DevicePreview) both ask here.
 */
public record DeviceTarget(BlockPos pos, Direction side) {
    /** How far off a block's face a hit still counts as on it (blocks): rounding. A carved voxel is 1/16. */
    private static final double ON_FACE = 1e-3;

    /**
     * For a click on face `face` of the block at `at`, the point hit (in the world), seen from eye (VoxelNode.eyeOf; null
     * for the point alone). In front of the face, against it; but a voxel block takes the device itself, on the face
     * behind what was clicked (VoxelNode.placeFace), unless the click is on the outer face of the block it imitates:
     * that is seen as the outside of a block, chiselled elsewhere or not.
     */
    public static DeviceTarget of(Level level, BlockPos at, net.minecraft.core.Direction face, Vec3 hit, Vec3 eye) {
        DeviceTarget front = new DeviceTarget(at.relative(face), Direction.fromIntMinecraftSide(face.get3DDataValue()).getInverse());
        if (!(level.getBlockState(at).getBlock() instanceof VoxelNodeBlock)) return front;
        if (!(level.getBlockEntity(at) instanceof VoxelNodeEntity e) || !(e.getNode() instanceof VoxelNode v)) return new DeviceTarget(at, front.side);
        VoxelNode.Aimed aimed = v.aimed(eye, hit);
        if (v.host != null && aimed.equals(VoxelPick.NONE) && onOuterFace(at, face, hit)) return front;
        return new DeviceTarget(at, v.placeFace(face, aimed));
    }

    private static boolean onOuterFace(BlockPos at, net.minecraft.core.Direction face, Vec3 hit) {
        var axis = face.getAxis();
        double plane = at.get(axis) + (face.getAxisDirection() == net.minecraft.core.Direction.AxisDirection.POSITIVE ? 1 : 0);
        return Math.abs(hit.get(axis) - plane) < ON_FACE;
    }
}
