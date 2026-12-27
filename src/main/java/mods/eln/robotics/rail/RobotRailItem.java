package mods.eln.robotics.rail;

import net.minecraft.world.level.Level;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** The Robot Rail's item: placed against another rail, that one gets an arm toward it (the block can't tell which was clicked). */
public class RobotRailItem extends BlockItem {
    public RobotRailItem(Block block, Properties p) {
        super(block, p);
    }

    /** An end of a line that a new rail's arm points at gets an arm back: a wall's first rail joins the floor's last. */
    private void joinEnds(Level level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        for (Direction d : Direction.values()) {
            BlockPos at = pos.relative(d);
            BlockState n = level.getBlockState(at);
            Direction back = d.getOpposite();
            if (s.is(getBlock()) && RobotRailBlock.arm(s, d) && n.is(getBlock()) && !RobotRailBlock.arm(n, back) && RobotRailBlock.mount(n) != back && isEnd(level, at, n))
                level.setBlock(at, n.setValue(RobotRailBlock.ARMS[back.get3DDataValue()], true), Block.UPDATE_ALL);
        }
    }

    /** Has it an arm that no other rail meets, or none at all? */
    private boolean isEnd(Level level, BlockPos pos, BlockState s) {
        for (Direction d : Direction.values()) {
            BlockState n = level.getBlockState(pos.relative(d));
            if (RobotRailBlock.arm(s, d) && !(n.is(getBlock()) && RobotRailBlock.arm(n, d.getOpposite()))) return true;
        }
        return RobotRailBlock.arms(s) == 0;
    }

    @Override
    protected boolean placeBlock(BlockPlaceContext ctx, BlockState state) {
        if (!super.placeBlock(ctx, state)) return false;
        if (ctx.replacingClickedOnBlock()) return true;
        Direction face = ctx.getClickedFace();
        BlockPos on = ctx.getClickedPos().relative(face.getOpposite());
        BlockState clicked = ctx.getLevel().getBlockState(on);
        if (clicked.is(getBlock()) && RobotRailBlock.mount(clicked) != face && !RobotRailBlock.arm(clicked, face))
            ctx.getLevel().setBlock(on, clicked.setValue(RobotRailBlock.ARMS[face.get3DDataValue()], true), Block.UPDATE_ALL);
        joinEnds(ctx.getLevel(), ctx.getClickedPos());
        return true;
    }
}
