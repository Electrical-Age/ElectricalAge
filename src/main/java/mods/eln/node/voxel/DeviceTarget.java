package mods.eln.node.voxel;

import mods.eln.misc.Direction;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Where a click with a small device puts it: the block pos, on its face side. The click (SixNodeItem.useOn) and the
 * preview (DevicePreview) both ask here. buried: the click is on the imitated block's own material inside the block (a
 * hollow's floor halfway up), so the face behind it is under that material: refused, as on a slab's top.
 */
public record DeviceTarget(BlockPos pos, Direction side, boolean buried) {
    /** How far off a block's face a hit still counts as on it (blocks): rounding. A carved voxel is 1/16. */
    private static final double ON_FACE = 1e-3;

    /**
     * For a click on face `face` of the block at `at`, the point hit (in the world), seen from eye (VoxelNode.eyeOf; null
     * for the point alone). In front of the face, against it; but a voxel block takes the device itself, on the face
     * behind what was clicked (VoxelNode.placeFace), unless the click is on the outer face of the block it imitates, on
     * its own material: that is seen as the outside of a block, chiselled elsewhere or not. So also right beside a cable
     * that comes out there, whose outline (what VoxelPick goes by) reaches 2 voxels over the stone.
     */
    public static DeviceTarget of(Level level, BlockPos at, net.minecraft.core.Direction face, Vec3 hit, Vec3 eye) {
        DeviceTarget front = new DeviceTarget(at.relative(face), Direction.fromIntMinecraftSide(face.get3DDataValue()).getInverse(), false);
        if (!(level.getBlockState(at).getBlock() instanceof VoxelNodeBlock)) return front;
        if (!(level.getBlockEntity(at) instanceof VoxelNodeEntity e) || !(e.getNode() instanceof VoxelNode v)) return new DeviceTarget(at, front.side, false);
        if (v.host != null && onOuterFace(v, at, face, hit)) return front;
        VoxelNode.Aimed a = v.aimed(eye, hit);
        Vec3 h = hit.subtract(Vec3.atLowerCornerOf(at)).relative(face, -0.5 / 16);   // (in the voxel clicked)
        return new DeviceTarget(at, v.placeFace(face, a), v.host != null && a.equals(VoxelPick.NONE) && onHost(v.scene(), h));
    }

    /** Is the point on the block's own plane at face, on what is left of the imitated block there (no part shares its
     *  voxels), and on no device's box (a model may be drawn over them)? */
    private static boolean onOuterFace(VoxelNode v, BlockPos at, net.minecraft.core.Direction face, Vec3 hit) {
        var axis = face.getAxis();
        double plane = at.get(axis) + (face.getAxisDirection() == net.minecraft.core.Direction.AxisDirection.POSITIVE ? 1 : 0);
        if (Math.abs(hit.get(axis) - plane) >= ON_FACE) return false;
        Vec3 h = hit.subtract(Vec3.atLowerCornerOf(at));
        VoxelPick.Scene s = v.scene();
        return onHost(s, h) && VoxelPick.holding(s, h.x, h.y, h.z).element() < 0;
    }

    /** Is the voxel at the block-local point h one left of the imitated block (no part shares its voxels)? */
    private static boolean onHost(VoxelPick.Scene s, Vec3 h) {
        int x = Math.clamp((int) Math.floor(h.x * 16), 0, 15), y = Math.clamp((int) Math.floor(h.y * 16), 0, 15), z = Math.clamp((int) Math.floor(h.z * 16), 0, 15);
        for (int[] b : s.host())
            if (x >= b[0] && x < b[3] && y >= b[1] && y < b[4] && z >= b[2] && z < b[5]) return true;
        return false;
    }
}
