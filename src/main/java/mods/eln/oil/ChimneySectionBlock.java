package mods.eln.oil;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A block of a chimney's stack (Baughn 2026-12-27): stacked on the chimney of its kind (ChimneyDescriptor.section), brick or
 * steel. CROWN: nothing of its kind stands on it, so it ends in the crown and its open mouth.
 */
public class ChimneySectionBlock extends Block {
    public static final BooleanProperty CROWN = BooleanProperty.create("crown");

    private final VoxelShape shaft, crowned;

    /** half: half its shaft's width (px); crownHalf, crownY: half its crown's width, and the crown's foot (px). */
    public ChimneySectionBlock(double half, double crownHalf, double crownY, Properties p) {
        super(p);
        shaft = Block.box(8 - half, 0, 8 - half, 8 + half, 16, 8 + half);
        crowned = Shapes.or(shaft, Block.box(8 - crownHalf, crownY, 8 - crownHalf, 8 + crownHalf, 16, 8 + crownHalf));
        registerDefaultState(stateDefinition.any().setValue(CROWN, true));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(CROWN);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(CROWN, !ctx.getLevel().getBlockState(ctx.getClickedPos().above()).is(this));
    }

    @Override
    protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction dir,
                                     BlockPos neighbourPos, BlockState neighbour, RandomSource random) {
        return dir == Direction.UP ? state.setValue(CROWN, !neighbour.is(this)) : state;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return state.getValue(CROWN) ? crowned : shaft;
    }
}
