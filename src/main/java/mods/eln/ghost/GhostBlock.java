package mods.eln.ghost;

import mods.eln.Eln;
import mods.eln.compat.BlockMeta;
import mods.eln.misc.Coordonate;
import mods.eln.misc.Direction;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The invisible blocks that make up a multiblock device around its node (1.12 GhostBlock). META: tCube (full block),
 * tFloor (thin floor plate), tLadder (climbable, no shape). Breaking or using one is forwarded to its GhostElement,
 * i.e. to the device. 1.12's per-device collision boxes for tCube ghosts come with the multiblock batch (P2).
 */
public class GhostBlock extends Block implements mods.eln.node.BreakTool.Mined {
    public static final int tCube = 0;
    public static final int tFloor = 1;
    public static final int tLadder = 2;

    private static final VoxelShape FLOOR = Block.box(0, 0, 0, 16, 1, 16);

    public GhostBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(BlockMeta.META, tCube));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockMeta.META);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        switch (state.getValue(BlockMeta.META)) {
            case tFloor:
                return FLOOR;
            case tLadder:
                return Shapes.empty();
            default:
                return Shapes.block();
        }
    }

    /** A machine's other blocks break as the machine does: fast with a pickaxe (BreakTool). */
    @Override
    protected float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        return mods.eln.node.BreakTool.progress(state, player, level, pos, mods.eln.node.BreakTool.Kind.PICKAXE);
    }

    @Override
    public BlockState minedAs(Player player, BlockGetter level, BlockPos pos) {
        return mods.eln.node.BreakTool.Kind.PICKAXE.reference();
    }

    /** As NodeBlock: a bucket emptied into a floor or ladder cell took the machine's block away. */
    @Override
    protected boolean canBeReplaced(BlockState state, net.minecraft.world.level.material.Fluid fluid) {
        return false;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    public boolean isLadder(BlockState state, net.minecraft.world.level.LevelReader level, BlockPos pos, net.minecraft.world.entity.LivingEntity entity) {
        return state.getValue(BlockMeta.META) == tLadder;
    }

    @Override
    protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean movedByPiston) {
        GhostElement element = getElement(level, pos);
        if (element != null) element.breakBlock();
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        return activate(level, pos, player, hit, false);
    }

    @Override
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        // a kit routes to a machine's port on its ghost (the Auto Miner's power: Baughn, a click there opened its screen)
        // (but a utility pole, on its ghosts too, is strung with a cable kit: Baughn 2026-11-07)
        if (stack.getItem() instanceof mods.eln.node.voxel.PipeTool && !(stack.getItem() instanceof mods.eln.node.voxel.CableKitItem
            && !level.isClientSide() && getElement(level, pos) instanceof GhostElement g
            && mods.eln.gridnode.GridLink.getElementFromCoordinate(g.getObservatorCoordonate()) != null))
            return InteractionResult.PASS;
        // a device in hand goes against this cell when the machine doesn't use the click, as on the machine's own block
        // (TransparentNodeBlock.useItemOn; todo #664: the click was swallowed)
        return activate(level, pos, player, hit, stack.getItem() instanceof mods.eln.node.transparent.TransparentNodeItem);
    }

    /** The click to the machine. passUnused: passed on to the item in hand if the machine didn't use it and it isn't a
     *  wrench click; only on a multiblock's own cells (not an elevator's floor or a miner's pipe, which take no clicks). */
    private InteractionResult activate(Level level, BlockPos pos, Player player, BlockHitResult hit, boolean passUnused) {
        if (!level.isClientSide()) {
            GhostElement element = getElement(level, pos);
            if (element != null) {
                float vx = (float) (hit.getLocation().x - pos.getX()), vy = (float) (hit.getLocation().y - pos.getY()),
                    vz = (float) (hit.getLocation().z - pos.getZ());
                boolean used = element.onBlockActivated(player, Direction.fromIntMinecraftSide(hit.getDirection().get3DDataValue()), vx, vy, vz);
                if (passUnused && !used && !mods.eln.misc.Utils.isPlayerUsingWrench(player)
                    && owner(level, pos) instanceof mods.eln.node.transparent.TransparentNodeElement machine
                    && element.getUUID() == machine.transparentNodeDescriptor.getGhostGroupUuid()) return InteractionResult.PASS;
            }
        }
        return InteractionResult.SUCCESS;
    }

    /** Middle-click on a machine's ghost: the machine (#161). */
    @Override
    public ItemStack getCloneItemStack(net.minecraft.world.level.LevelReader level, BlockPos pos, BlockState state, boolean includeData,
                                      net.minecraft.world.entity.player.Player player) {
        if (!(level instanceof Level world) || world.isClientSide()) return ItemStack.EMPTY;
        GhostElement g = getElement(world, pos);
        if (g == null) return ItemStack.EMPTY;
        var n = mods.eln.node.NodeManager.instance.getNodeFromCoordonate(g.getObservatorCoordonate());
        return n instanceof mods.eln.node.Node node ? node.pickItem(null, level) : ItemStack.EMPTY;
    }

    /**
     * The machine a ghost cell at pos belongs to, on the server: its transparent node's element, or null (Jade shows its
     * lines on every cell of a multiblock, not "Electrical Age Multiblock Part").
     */
    public static mods.eln.node.transparent.TransparentNodeElement owner(Level world, BlockPos pos) {
        if (Eln.ghostManager == null || world.isClientSide()) return null;
        GhostElement g = Eln.ghostManager.getGhost(new Coordonate(pos, world));
        if (g == null) return null;
        var n = mods.eln.node.NodeManager.instance.getNodeFromCoordonate(g.getObservatorCoordonate());
        return n instanceof mods.eln.node.transparent.TransparentNode t ? t.element : null;
    }

    GhostElement getElement(Level world, BlockPos pos) {
        return Eln.ghostManager.getGhost(new Coordonate(pos, world));
    }

    public String getNodeUuid() {
        return "g";
    }
}
