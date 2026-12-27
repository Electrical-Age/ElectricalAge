package mods.eln.robotics.rail;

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

    @Override
    protected boolean placeBlock(BlockPlaceContext ctx, BlockState state) {
        if (!super.placeBlock(ctx, state)) return false;
        if (ctx.replacingClickedOnBlock()) return true;
        Direction face = ctx.getClickedFace();
        BlockPos on = ctx.getClickedPos().relative(face.getOpposite());
        BlockState clicked = ctx.getLevel().getBlockState(on);
        if (clicked.is(getBlock()) && RobotRailBlock.mount(clicked) != face && !RobotRailBlock.arm(clicked, face))
            ctx.getLevel().setBlock(on, clicked.setValue(RobotRailBlock.ARMS[face.get3DDataValue()], true), Block.UPDATE_ALL);
        return true;
    }
}
