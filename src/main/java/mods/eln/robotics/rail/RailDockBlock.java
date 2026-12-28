package mods.eln.robotics.rail;

import mods.eln.compat.jade.ProbeLines;
import mods.eln.i18n.I18N;
import mods.eln.misc.Utils;
import mods.eln.node.BuildRights;
import mods.eln.robotics.Robotics;
import mods.eln.robotics.bogie.RobotBogie;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import org.jspecify.annotations.Nullable;

import java.util.Map;

/**
 * The Rail Dock (Baughn 2026-12-28: under the rail, not beside it, where a wide robot passes): the rail is bolted to its
 * facing side. It moves goods between the crates of the robot at rest there and whatever holds items on its other sides,
 * out of the robot or into it (LOADS); hoppers and pipes reach the crates through it as well (RailDockEntity).
 */
public class RailDockBlock extends Block implements EntityBlock {
    /** The side its rail is on. */
    public static final EnumProperty<Direction> FACING = BlockStateProperties.FACING;
    /** Into the robot; else out of it. */
    public static final BooleanProperty LOADS = BooleanProperty.create("loads");

    public RailDockBlock(Properties p) {
        super(p);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.UP).setValue(LOADS, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(FACING, LOADS);
    }

    /** Toward a rail beside it, one above or below first; none: toward the player. */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        Direction to = ctx.getNearestLookingDirection().getOpposite();
        for (Direction d : new Direction[]{Direction.EAST, Direction.WEST, Direction.SOUTH, Direction.NORTH, Direction.DOWN, Direction.UP})
            if (ctx.getLevel().getBlockState(ctx.getClickedPos().relative(d)).getBlock() instanceof RobotRailBlock) to = d;
        return defaultBlockState().setValue(FACING, to);
    }

    private static String mode(BlockState s) {
        return s.getValue(LOADS) ? I18N.tr("Loads robots") : I18N.tr("Unloads robots");
    }

    /** The wrench turns it, an empty hand changes which way the goods go. */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        boolean wrench = Utils.isPlayerUsingWrench(player);
        if (!wrench && !player.getMainHandItem().isEmpty()) return InteractionResult.PASS;
        if (!level.isClientSide()) {
            if (!BuildRights.ask(player, level, pos, mods.eln.misc.Direction.fromEnumFacing(hit.getDirection()).getInverse(), player.getMainHandItem())) return InteractionResult.FAIL;
            BlockState to = wrench ? state.cycle(FACING) : state.cycle(LOADS);
            level.setBlock(pos, to, Block.UPDATE_ALL);
            level.playSound(null, pos, SoundType.METAL.getHitSound(), SoundSource.BLOCKS, 0.7f, 1.2f);
            if (!wrench) player.sendOverlayMessage(Component.literal(mode(to)));
        }
        return InteractionResult.SUCCESS;
    }

    /** What a probe reads (Jade). */
    public static Map<String, String> waila(ServerLevel level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        BlockPos rail = pos.relative(s.getValue(FACING));
        RobotBogie r = RailNet.of(level).robotAt(rail);
        return ProbeLines.of().headline(I18N.tr("Mode"), mode(s))
            .headline(I18N.tr("Robot"), !(level.getBlockState(rail).getBlock() instanceof RobotRailBlock) ? I18N.tr("No rail in front")
                : r == null ? I18N.tr("None") : r.crates().isEmpty() ? I18N.tr("%1$ (no crate)", r.getDisplayName().getString()) : r.getDisplayName().getString());
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new RailDockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> @Nullable BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide() || type != Robotics.RAIL_DOCK_ENTITY.get() ? null : (l, p, s, e) -> ((RailDockEntity) e).tick();
    }

    @Override
    protected BlockState rotate(BlockState s, Rotation r) {
        return s.setValue(FACING, r.rotate(s.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState s, Mirror m) {
        return s.setValue(FACING, m.mirror(s.getValue(FACING)));
    }
}
