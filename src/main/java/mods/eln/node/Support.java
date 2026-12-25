package mods.eln.node;

import mods.eln.misc.Direction;
import mods.eln.node.voxel.VoxelNode;
import mods.eln.node.voxel.VoxelNodeBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SupportType;

/**
 * What a device can hold on to: the one rule for small devices and big machines, their clicks, the preview, and whether
 * they stay. A block holds on its full faces (Baughn: a slab's top, a stair's back, glass; 1.12 asked for an opaque
 * cube). A chiselled or imitated block (VoxelNode.host) holds where the block it imitates does, by what is left of it;
 * what else is in it (cables, pipes, devices) holds nothing.
 */
public final class Support {
    private Support() {
    }

    /** May a device go in the block at pos on its face `side`? box: the voxels of that block it takes; of a chiselled
     *  neighbour at least one voxel right behind them must be left. Null: behind any of the face. */
    public static boolean holds(Level level, BlockPos pos, Direction side, int[] box) {
        return fullFace(level, pos, side) && !carvedBehind(level, pos, side, box);
    }

    /** Does a device in the block at pos stay on its face `side`? Chiselling behind it doesn't drop it, while any of the
     *  block is left. */
    public static boolean keeps(Level level, BlockPos pos, Direction side) {
        if (!fullFace(level, pos, side)) return false;
        VoxelNode v = host(level, pos.relative(side.toEnumFacing()));
        return v == null || !v.keepsCarving() || !v.hostVoxels().isEmpty();
    }

    /** Is nothing left of a chiselled neighbour right behind box (as in holds)? False beside any other block. */
    public static boolean carvedBehind(Level level, BlockPos pos, Direction side, int[] box) {
        var d = side.toEnumFacing();
        VoxelNode v = host(level, pos.relative(d));
        if (v == null) return false;
        int n = d.getAxis().ordinal();
        int[] b = box == null ? new int[]{0, 0, 0, 16, 16, 16} : box.clone();
        b[n] = d.get3DDataValue() % 2 == 0 ? 15 : 0;   // (the neighbour's layer against this block)
        b[n + 3] = b[n] + 1;
        return VoxelNode.free(java.util.List.of(b), v.hostVoxels());
    }

    private static boolean fullFace(Level level, BlockPos pos, Direction side) {
        var d = side.toEnumFacing();
        BlockPos o = pos.relative(d);
        VoxelNode v = host(level, o);
        return (v == null ? level.getBlockState(o) : v.host).isFaceSturdy(level, o, d.getOpposite(), SupportType.FULL);
    }

    /** The voxel node at p, if it imitates a block. */
    private static VoxelNode host(Level level, BlockPos p) {
        return level.getBlockState(p).getBlock() instanceof VoxelNodeBlock
            && NodeManager.instance.getNodeFromCoordonate(new mods.eln.misc.Coordonate(p, level)) instanceof VoxelNode v && v.host != null ? v : null;
    }
}
