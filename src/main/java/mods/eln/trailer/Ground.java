package mods.eln.trailer;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** What a trailer stands on. */
final class Ground {
    private Ground() {
    }

    /** The top of the highest thing solid to this entity here between these heights, or NaN: nothing. */
    static double at(Entity who, double x, double z, double below, double above) {
        Level l = who.level();
        CollisionContext to = CollisionContext.of(who);   // (stopped water is solid to some: Stasis)
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int y = (int) Math.floor(below); y >= (int) Math.floor(above) - 1; y--) {   // (a fence or a wall stands half a block out of its own)
            p.set(x, y, z);
            BlockState s = l.getBlockState(p);
            if (s.isAir()) continue;
            VoxelShape shape = s.getCollisionShape(l, p, to);
            if (shape.isEmpty()) continue;
            double top = y + shape.max(Direction.Axis.Y, z - p.getZ(), x - p.getX());
            if (top <= below && top >= above) return top;
        }
        return Double.NaN;
    }
}
