package mods.eln.robotics.rail;

import mods.eln.compat.jade.ProbeLines;
import mods.eln.i18n.I18N;
import mods.eln.misc.Utils;
import mods.eln.node.BuildRights;
import mods.eln.node.Support;
import mods.eln.robotics.bogie.RobotBogie;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jspecify.annotations.Nullable;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * A Robot Rail (robotics v2, Baughn 2026-12-27: explicit grid rails, hand-placed): the block a robot's core runs in. It is
 * mounted on one side of its block, or on none (a truss, an open cage), and has an arm to each side it leads to; two
 * rails are joined where both have an arm toward the other. It never bends by itself: placing adds arms to the new rail
 * and the one clicked, and the wrench turns single arms on and off. The level's RailGraphData keeps the graph, so the
 * network holds in unloaded chunks; the block has no entity.
 */
public class RobotRailBlock extends Block {
    /** The side it is mounted on. */
    public enum Mount implements StringRepresentable {
        NONE(null), DOWN(Direction.DOWN), UP(Direction.UP), NORTH(Direction.NORTH), SOUTH(Direction.SOUTH), WEST(Direction.WEST), EAST(Direction.EAST);

        public final @Nullable Direction side;

        Mount(@Nullable Direction side) {
            this.side = side;
        }

        public static Mount on(@Nullable Direction side) {
            return side == null ? NONE : values()[1 + side.get3DDataValue()];
        }

        @Override
        public String getSerializedName() {
            return side == null ? "none" : side.getSerializedName();
        }
    }

    public static final EnumProperty<Mount> MOUNT = EnumProperty.create("mount", Mount.class);
    /** The arms, by Direction.get3DDataValue(). */
    public static final BooleanProperty[] ARMS = {BlockStateProperties.DOWN, BlockStateProperties.UP, BlockStateProperties.NORTH, BlockStateProperties.SOUTH,
        BlockStateProperties.WEST, BlockStateProperties.EAST};
    /** The track: half its width, its height over the mount (px); the truss's posts. */
    private static final double HALF = 4, HIGH = 2.6, POST = 1.6;

    private final Map<BlockState, VoxelShape> shapes = new IdentityHashMap<>();

    public RobotRailBlock(Properties p) {
        super(p);
        BlockState s = stateDefinition.any().setValue(MOUNT, Mount.DOWN);
        for (BooleanProperty a : ARMS) s = s.setValue(a, false);
        registerDefaultState(s);
        for (BlockState b : stateDefinition.getPossibleStates()) shapes.put(b, shapeOf(b));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(MOUNT).add(ARMS);
    }

    // ---- its state as the graph's cell

    public static @Nullable Direction mount(BlockState s) {
        return s.getValue(MOUNT).side;
    }

    public static boolean arm(BlockState s, Direction d) {
        return s.getValue(ARMS[d.get3DDataValue()]);
    }

    public static int arms(BlockState s) {
        int m = 0;
        for (Direction d : Direction.values()) if (arm(s, d)) m |= RailGraph.bit(d);
        return m;
    }

    /** The rail on this mount with these arms (none into the mount). */
    public BlockState state(@Nullable Direction mount, int arms) {
        BlockState s = defaultBlockState().setValue(MOUNT, Mount.on(mount));
        for (Direction d : Direction.values()) s = s.setValue(ARMS[d.get3DDataValue()], d != mount && (arms & RailGraph.bit(d)) != 0);
        return s;
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        if (level instanceof ServerLevel sl && state != old) RailGraphData.get(sl).placed(pos, state);
    }

    @Override
    protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean moved) {
        RailGraphData.get(level).removed(pos);
    }

    /** What a probe reads (Jade): its station, and its network's power. */
    public static Map<String, String> waila(ServerLevel level, BlockPos pos) {
        RailGraph.Cell c = RailGraphData.get(level).graph.get(pos);
        ProbeLines l = ProbeLines.of();
        if (c != null && c.station() != null) l.headline(I18N.tr("Station"), c.station());
        return l.headline(I18N.tr("Supply"), Utils.plotPercent(RailNet.of(level).supply(pos)));
    }

    // ---- placing

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        Level level = ctx.getLevel();
        BlockPos pos = ctx.getClickedPos();
        Direction toClicked = ctx.getClickedFace().getOpposite();
        BlockState clicked = ctx.replacingClickedOnBlock() ? null : level.getBlockState(pos.relative(toClicked));
        boolean onRail = clicked != null && clicked.is(this);
        Direction mount = null;
        if (!onRail) {
            if (holds(level, pos, toClicked)) mount = toClicked;
        } else {
            Direction same = mount(clicked), ahead = ctx.getHorizontalDirection();
            if (same != null && holds(level, pos, same)) mount = same;
            else if (same != null && holds(level, pos, ahead)) mount = ahead;   // (up a wall from a floor's rail; a truss goes on as one)
        }
        int arms = onRail ? RailGraph.bit(toClicked) : 0;
        for (Direction d : Direction.values()) {
            BlockState n = level.getBlockState(pos.relative(d));
            if (n.is(this) && arm(n, d.getOpposite())) arms |= RailGraph.bit(d);
        }
        if (mount != null) arms &= ~RailGraph.bit(mount);
        if (arms == 0) {   // alone: along the player's look
            for (Direction d : ctx.getNearestLookingDirections()) {
                if (mount != null && d.getAxis() == mount.getAxis()) continue;
                arms = RailGraph.bit(d) | RailGraph.bit(d.getOpposite());
                break;
            }
        } else if (Integer.bitCount(arms) == 1) {   // from one rail: straight on
            arms |= RailGraph.bit(Direction.from3DDataValue(Integer.numberOfTrailingZeros(arms)).getOpposite());
        }
        return state(mount, arms);
    }

    private static boolean holds(Level level, BlockPos pos, Direction side) {
        return Support.holds(level, pos, mods.eln.misc.Direction.fromEnumFacing(side), null);
    }

    /** The mount gone: it stays, as a truss (Baughn's robots would otherwise lose their road to one block mined). */
    @Override
    protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction dir,
                                     BlockPos neighbourPos, BlockState neighbour, RandomSource random) {
        if (dir == mount(state) && level instanceof Level l && !Support.keeps(l, pos, mods.eln.misc.Direction.fromEnumFacing(dir))) return state.setValue(MOUNT, Mount.NONE);
        return state;
    }

    // ---- the wrench

    /**
     * The arm a click on this rail means: on a track, the side of its middle the click is on, and its hub for the arm
     * away from the mount; on a truss, the side the click is nearest.
     */
    public static Direction armAt(BlockState state, BlockPos pos, Vec3 hit) {
        Direction mount = mount(state);
        Vec3 v = hit.subtract(Vec3.atCenterOf(pos));
        Direction best = null;
        double far = mount == null ? -1 : 2.5 / 16;   // (the hub's middle)
        for (Direction d : Direction.values()) {
            if (mount != null && d.getAxis() == mount.getAxis()) continue;
            double x = v.x * d.getStepX() + v.y * d.getStepY() + v.z * d.getStepZ();
            if (x > far) {
                far = x;
                best = d;
            }
        }
        return best == null ? mount.getOpposite() : best;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!Utils.isPlayerUsingWrench(player)) return throughCage(level, pos, player);
        if (!level.isClientSide()) {
            if (!BuildRights.ask(player, level, pos, mods.eln.misc.Direction.fromEnumFacing(hit.getDirection()).getInverse(), player.getMainHandItem())) return InteractionResult.FAIL;
            Direction d = armAt(state, pos, hit.getLocation());
            level.setBlock(pos, state.cycle(ARMS[d.get3DDataValue()]), Block.UPDATE_ALL);
            level.playSound(null, pos, SoundType.METAL.getHitSound(), SoundSource.BLOCKS, 0.7f, 1.2f);
        }
        return InteractionResult.SUCCESS;
    }

    /** A cage's posts stand before the robot in it: an empty hand on them is on the robot. */
    private static InteractionResult throughCage(Level level, BlockPos pos, Player player) {
        if (!player.getMainHandItem().isEmpty()) return InteractionResult.PASS;
        var in = level.getEntitiesOfClass(RobotBogie.class, new AABB(pos));
        return in.isEmpty() ? InteractionResult.PASS : in.getFirst().interact(player, InteractionHand.MAIN_HAND, Vec3.ZERO);
    }

    // ---- shape, turning

    /** A box over the mount (depth from it, px) and between these px in the other two axes, either way of the block's middle. */
    private static VoxelShape track(Direction mount, @Nullable Direction arm) {
        double[] lo = {8 - HALF, 8 - HALF, 8 - HALF}, hi = {8 + HALF, 8 + HALF, 8 + HALF};
        span(lo, hi, mount, 16 - HIGH - 8, 8);
        if (arm != null) span(lo, hi, arm, HALF, 8);
        return Block.box(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]);
    }

    /** Along d, from a to b px off the block's middle. */
    private static void span(double[] lo, double[] hi, Direction d, double a, double b) {
        int i = d.getAxis().ordinal();
        boolean up = d.getAxisDirection() == Direction.AxisDirection.POSITIVE;
        lo[i] = up ? 8 + a : 8 - b;
        hi[i] = up ? 8 + b : 8 - a;
    }

    /** The track as wide as its block; a truss: its block. */
    private static VoxelShape whole(@Nullable Direction mount) {
        if (mount == null) return Shapes.block();
        double[] lo = {0, 0, 0}, hi = {16, 16, 16};
        span(lo, hi, mount, 16 - HIGH - 8, 8);
        return Block.box(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]);
    }

    private static VoxelShape shapeOf(BlockState s) {
        Direction mount = mount(s);
        VoxelShape v = Shapes.empty();
        if (mount != null) v = track(mount, null);
        else   // the cage's eight corners
            for (int c = 0; c < 8; c++) {
                double x = (c & 1) * (16 - POST), y = (c >> 1 & 1) * (16 - POST), z = (c >> 2 & 1) * (16 - POST);
                v = Shapes.or(v, Block.box(x, y, z, x + POST, y + POST, z + POST));
            }
        for (Direction d : Direction.values()) {
            if (!arm(s, d)) continue;
            if (mount != null && d.getAxis() != mount.getAxis()) v = Shapes.or(v, track(mount, d));
            else if (d != mount)   // a truss's half: its four posts
                for (int c = 0; c < 4; c++) {
                    double[] lo = new double[3], hi = new double[3];
                    int i = d.getAxis().ordinal(), j = (i + 1) % 3, k = (i + 2) % 3;
                    lo[j] = (c & 1) * (16 - POST);
                    lo[k] = (c >> 1) * (16 - POST);
                    hi[j] = lo[j] + POST;
                    hi[k] = lo[k] + POST;
                    span(lo, hi, d, 0, 8);
                    v = Shapes.or(v, Block.box(lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]));
                }
        }
        return v;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        // (to the wrench it is as wide as its block: an arm that is off can be pointed at)
        if (ctx instanceof EntityCollisionContext e && e.getEntity() instanceof Player p && Utils.isPlayerUsingWrench(p)) return whole(mount(state));
        return shapes.get(state);
    }

    @Override
    protected BlockState rotate(BlockState s, Rotation r) {
        int arms = 0;
        for (Direction d : Direction.values()) if (arm(s, d)) arms |= RailGraph.bit(r.rotate(d));
        return state(mount(s) == null ? null : r.rotate(mount(s)), arms);
    }

    @Override
    protected BlockState mirror(BlockState s, Mirror m) {
        int arms = 0;
        for (Direction d : Direction.values()) if (arm(s, d)) arms |= RailGraph.bit(m.mirror(d));
        return state(mount(s) == null ? null : m.mirror(mount(s)), arms);
    }
}
