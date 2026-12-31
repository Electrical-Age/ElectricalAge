package mods.eln.node.voxel;

import mods.eln.node.NodeBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;

/**
 * The voxel node's block (notes/pipes/DESIGN.md section 2): its shape is its parts' boxes (pipes collide); breaking
 * takes the part under the crosshair, and the block goes with its last part.
 */
public class VoxelNodeBlock extends NodeBlock implements net.minecraft.world.level.block.SimpleWaterloggedBlock {
    public static final net.minecraft.world.level.block.state.properties.BooleanProperty WATERLOGGED =
        net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED;

    public VoxelNodeBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(WATERLOGGED, false));
    }

    /** How long a cable smoulders after it was seen to burn, ticks (then only a rare wisp). */
    static final int SMOULDER_TICKS = 2400;

    /** Burnt cables smoke (Baughn 2026-11-11: obviously failed): thickly with embers for a while after they burn, then a
     *  wisp now and then. Client only; drawn from the published parts. */
    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, net.minecraft.util.RandomSource random) {
        if (!(level.getBlockEntity(pos) instanceof VoxelNodeEntity e)) return;
        boolean fresh = level.getGameTime() - e.clientBurnt < SMOULDER_TICKS;
        for (VoxelPart p : e.clientParts) {
            if (!(p instanceof CablePart c) || c.burnt == null) continue;
            if (!fresh && random.nextInt(12) != 0) continue;
            for (int[] b : c.boxes()) {
                double x = pos.getX() + (b[0] + random.nextDouble() * (b[3] - b[0])) / 16, y = pos.getY() + b[4] / 16.0,
                    z = pos.getZ() + (b[2] + random.nextDouble() * (b[5] - b[2])) / 16;
                level.addParticle(net.minecraft.core.particles.ParticleTypes.SMOKE, x, y, z, 0, 0.01, 0);
                if (fresh && random.nextInt(6) == 0)
                    level.addParticle(net.minecraft.core.particles.ParticleTypes.SMALL_FLAME, x, y, z, 0, 0.005, 0);
                if (!fresh) break;
            }
        }
    }

    // waterloggable, like the six-node block (cables and devices under water; a converted underwater block stays wet)
    @Override
    protected void createBlockStateDefinition(net.minecraft.world.level.block.state.StateDefinition.Builder<net.minecraft.world.level.block.Block, BlockState> builder) {
        builder.add(WATERLOGGED);
    }

    @Override
    protected net.minecraft.world.level.material.FluidState getFluidState(BlockState state) {
        return state.getValue(WATERLOGGED) ? net.minecraft.world.level.material.Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override
    protected BlockState updateShape(BlockState state, net.minecraft.world.level.LevelReader level, net.minecraft.world.level.ScheduledTickAccess ticks,
            BlockPos pos, net.minecraft.core.Direction dir, BlockPos neighbourPos, BlockState neighbour, net.minecraft.util.RandomSource random) {
        if (state.getValue(WATERLOGGED))
            ticks.scheduleTick(pos, net.minecraft.world.level.material.Fluids.WATER, net.minecraft.world.level.material.Fluids.WATER.getTickDelay(level));
        // an imitated fence or wall keeps its connections (Mimic)
        if (!level.isClientSide() && level.getBlockEntity(pos) instanceof VoxelNodeEntity e && e.getNode() instanceof VoxelNode v && v.host != null) {
            BlockState h = v.host.updateShape(level, ticks, pos, dir, neighbourPos, neighbour, random);
            if (h != v.host && !h.isAir()) {
                v.host = h;
                v.elementsChanged();
                // (this block's state stays, so the game tells nobody; what stood on a corner stair's full side drops. It
                // can't go round: a block's shape follows its neighbours' states, which this doesn't change)
                v.notifyNeighbor();
            }
        }
        return super.updateShape(state, level, ticks, pos, dir, neighbourPos, neighbour, random);
    }

    /** The voxel block to imitate host with: the variant carrying its fence or wall tags (neighbours join it), else the
     *  plain one; waterlogged as the host was. */
    public static BlockState forHost(BlockState host) {
        net.minecraft.world.level.block.Block b = mods.eln.registry.ElnRegistry.VOXEL_NODE_BLOCK.get();
        if (host != null) {
            if (host.is(net.minecraft.tags.BlockTags.WOODEN_FENCES)) b = mods.eln.registry.ElnRegistry.VOXEL_NODE_WOODEN_FENCE.get();
            else if (host.is(net.minecraft.tags.BlockTags.FENCES)) b = mods.eln.registry.ElnRegistry.VOXEL_NODE_FENCE.get();
            else if (host.is(net.minecraft.tags.BlockTags.WALLS) || host.getBlock() instanceof net.minecraft.world.level.block.IronBarsBlock)
                b = mods.eln.registry.ElnRegistry.VOXEL_NODE_WALL.get();
        }
        boolean wet = host != null && host.getOptionalValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED).orElse(false);
        return b.defaultBlockState().setValue(WATERLOGGED, wet);
    }

    /** The state to place at pos: waterlogged if a water source is there. */
    public BlockState stateFor(Level world, BlockPos pos) {
        var f = world.getFluidState(pos);
        return defaultBlockState().setValue(WATERLOGGED, f.is(net.minecraft.world.level.material.Fluids.WATER) && f.isSource());
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new VoxelNodeEntity(pos, state);
    }

    /**
     * A pipe or cable kit in hand lays against a pipe as against any block (no sneaking: AdventurAgent); a six-node
     * item goes onto a free face of the block, or in front of it (DeviceTarget). Any other item gets its own use if the
     * block has none for the click (AdventurAgent: a stone or an incubator clicked on a chiselled block did nothing): a
     * block goes in front of the face clicked, by the game's own rules. The client passes only what the server's node
     * can't use (VoxelNode.mayUse), so it shows the block placed, and food, a shield or the other hand have their turn.
     */
    @Override
    protected net.minecraft.world.InteractionResult useItemOn(net.minecraft.world.item.ItemStack stack, BlockState state, Level level, BlockPos pos,
            net.minecraft.world.entity.player.Player player, net.minecraft.world.InteractionHand hand, net.minecraft.world.phys.BlockHitResult hit) {
        if (stack.getItem() instanceof PipeTool || stack.getItem() instanceof mods.eln.node.six.SixNodeItem
            || hand != net.minecraft.world.InteractionHand.MAIN_HAND) return net.minecraft.world.InteractionResult.PASS;
        if (level.isClientSide() && level.getBlockEntity(pos) instanceof VoxelNodeEntity e
            && !VoxelNode.mayUse(mods.eln.compat.jade.VoxelProbe.clientAimed.apply(e, hit.getLocation()), e.parts(), player)) return net.minecraft.world.InteractionResult.PASS;
        return activate(level, pos, player, hit, true);
    }

    static VoxelShape shapeOf(java.util.List<VoxelPart> parts) {
        return shapeOf(parts, 0);
    }

    /** The parts' boxes, grown by grow voxels across (not past the block): thin pipes are hard to aim at
     *  (AdventurAgent: a 5 degree band at 3 blocks), so the outline is fatter than what collides. */
    static VoxelShape shapeOf(java.util.List<VoxelPart> parts, int grow) {
        java.util.List<int[]> boxes = new java.util.ArrayList<>();
        for (VoxelPart p : parts) boxes.addAll(p.taken());
        return union(boxes, grow);
    }

    /** The union of boxes (voxels, grown by grow, not past the block), optimised once at the end. */
    static VoxelShape union(java.util.List<int[]> boxes, int grow) {
        VoxelShape s = Shapes.empty();
        for (int[] b : boxes)
            s = Shapes.joinUnoptimized(s, box(Math.max(0, b[0] - grow), Math.max(0, b[1] - grow), Math.max(0, b[2] - grow),
                Math.min(16, b[3] + grow), Math.min(16, b[4] + grow), Math.min(16, b[5] + grow)), net.minecraft.world.phys.shapes.BooleanOp.OR);
        return s.optimize();
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        VoxelNodeEntity e = tileAt(level, pos, VoxelNodeEntity.class);
        if (e == null) return Shapes.block();
        var c = e.shapes();
        BlockState host = e.host();
        VoxelShape s;
        if (host == null) s = c.outline();
        else if (e.isCarved()) s = c.outlineCarved();
        else s = Shapes.or(c.outline(), host.getShape(level, pos, context));   // (the imitated block: Mimic)
        return s.isEmpty() ? Shapes.block() : s;
    }

    /** The parts' outline (grown) and the model boxes of six-node elements hosted here (as they are clicked; they don't
     *  collide). deviceBoxes: every device's boxes as they are aimed at (VoxelNodeEntity.aimBoxes). */
    static VoxelShape outlineOf(java.util.List<VoxelPart> parts, java.util.List<int[]> deviceBoxes) {
        java.util.List<int[]> boxes = new java.util.ArrayList<>();
        for (VoxelPart p : parts)
            for (int[] b : p.taken())
                boxes.add(new int[]{Math.max(0, b[0] - 2), Math.max(0, b[1] - 2), Math.max(0, b[2] - 2), Math.min(16, b[3] + 2), Math.min(16, b[4] + 2), Math.min(16, b[5] + 2)});
        for (int[] b : deviceBoxes) if (b != null) boxes.add(b);
        return union(boxes, 0);
    }

    /** Drawn by its block model (client/render/VoxelModel) in the chunk mesh. */
    @Override
    protected net.minecraft.world.level.block.RenderShape getRenderShape(BlockState state) {
        return net.minecraft.world.level.block.RenderShape.MODEL;
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        VoxelNodeEntity e = tileAt(level, pos, VoxelNodeEntity.class);
        if (e == null) return Shapes.empty();
        BlockState host = e.host();
        var c = e.shapes();
        if (host == null) return c.collision();
        if (e.isCarved()) return c.collisionCarved();
        return Shapes.or(c.collision(), host.getCollisionShape(level, pos, context));
    }

    // ---- an imitated block (Mimic): its sound, its tool and speed when aimed at, its connections kept up to date

    @Override
    public net.minecraft.world.level.block.SoundType getSoundType(BlockState state, net.minecraft.world.level.LevelReader level, BlockPos pos,
                                                                 @Nullable net.minecraft.world.entity.Entity entity) {
        VoxelNodeEntity e = tileAt(level, pos, VoxelNodeEntity.class);
        BlockState host = e == null ? null : e.host();
        return host != null ? host.getSoundType(level, pos, entity) : super.getSoundType(state, level, pos, entity);
    }

    /**
     * What the player's crosshair is on in this block (VoxelNodeEntity.aimed, from the player's own line of sight,
     * traced here: the server is not sent the ray a player mines along); null if it is on another block or nothing. The
     * client named this block, by SightLine's rule: it may lie behind another voxel block whose outline the ray brushes.
     * A ray that ran out of reach inside this block's cell (a miss whose position is this block: the server's eye
     * lagging a player at the end of its reach) counts: the line goes on from where it ended. A ray that stopped on
     * the outline always gives a part or device, or with an imitated block maybe neither (GameTest
     * voxel_pick_never_nothing); only a ray that ended in the cell's air with nothing ahead gives neither without one,
     * and then breaking takes nothing (onDestroyedByPlayer: not the cable that happens to be left in the block).
     */
    public static VoxelNode.Aimed aimedBy(VoxelNodeEntity e, BlockPos pos, net.minecraft.world.entity.player.Player player) {
        var bh = SightLine.pickIn(player, player.blockInteractionRange() + 1, pos);
        if (bh == null) return null;
        return e.aimed(mods.eln.bed.BedView.near(player.level(), bh.getLocation(), player.getEyePosition(1f)), bh.getLocation());   // (the eye pick traced from)
    }


    @Override
    protected float getDestroyProgress(BlockState state, net.minecraft.world.entity.player.Player player, BlockGetter level, BlockPos pos) {
        VoxelNodeEntity e = tileAt(level, pos, VoxelNodeEntity.class);
        VoxelNode.Aimed a = e == null ? null : aimedBy(e, pos, player);   // (once: every tick of mining asks)
        // the imitated block itself (in this block, on none of its parts or devices): its own speed
        if (onHost(e, a)) return e.host().getDestroyProgress(player, level, pos);
        return mods.eln.node.BreakTool.progress(state, player, level, pos, e == null ? mods.eln.node.BreakTool.Kind.PICKAXE : toolFor(e, a));
    }

    /** As getDestroyProgress judges it (the imitated block itself, or by the part aimed at); aimed at nothing in it, by all it holds. */
    @Override
    public BlockState minedAs(net.minecraft.world.entity.player.Player player, BlockGetter level, BlockPos pos) {
        VoxelNodeEntity e = tileAt(level, pos, VoxelNodeEntity.class);
        VoxelNode.Aimed a = e == null ? null : aimedBy(e, pos, player);
        if (onHost(e, a)) return e.host();
        if (a != null && (a.element() >= 0 || a.part() >= 0)) return toolFor(e, a).reference();
        BlockState state = level.getBlockState(pos);
        if (e == null || e.host() != null) return state;
        var kinds = java.util.EnumSet.noneOf(mods.eln.node.BreakTool.Kind.class);
        for (VoxelPart p : e.parts()) kinds.add(toolFor(p));
        for (int i = 0; i < mods.eln.node.six.SixNode.SLOTS; i++) if (e.descriptorAt(i) != null) kinds.add(mods.eln.node.BreakTool.Kind.PICKAXE);
        return mods.eln.node.BreakTool.ofAll(kinds, state);
    }

    /** Whether the player aims at the block this one imitates, on none of its parts or devices. */
    private static boolean onHost(VoxelNodeEntity e, VoxelNode.Aimed a) {
        return a != null && e.host() != null && a.element() < 0 && a.part() < 0;
    }

    /** The tool for what the player aims at (a: aimedBy, or null) (BreakTool): shears for a cable, a pickaxe for a pipe,
     *  its fittings and devices. */
    static mods.eln.node.BreakTool.Kind toolFor(VoxelNodeEntity e, VoxelNode.Aimed a) {
        var parts = e.parts();
        return a != null && a.part() >= 0 && a.part() < parts.size() ? toolFor(parts.get(a.part())) : mods.eln.node.BreakTool.Kind.PICKAXE;
    }

    private static mods.eln.node.BreakTool.Kind toolFor(VoxelPart p) {
        return p instanceof CablePart ? mods.eln.node.BreakTool.Kind.SHEARS : mods.eln.node.BreakTool.Kind.PICKAXE;
    }

    /** Middle-click: what the crosshair is on, as breaking and Jade pick it. */
    @Override
    public net.minecraft.world.item.ItemStack getCloneItemStack(net.minecraft.world.level.LevelReader level, BlockPos pos, BlockState state, boolean includeData,
                                                                net.minecraft.world.entity.player.Player player) {
        VoxelNodeEntity e = tileAt(level, pos, VoxelNodeEntity.class);
        if (e == null || player == null || !(e.getNode() instanceof VoxelNode node)) return super.getCloneItemStack(level, pos, state, includeData, player);
        VoxelNode.Aimed a = aimedBy(e, pos, player);
        return node.pickItem(a == null ? VoxelPick.NONE : a, level);
    }

    /** Breaking takes the part under the crosshair; the block stays while others remain. */
    @Override
    public boolean onDestroyedByPlayer(BlockState state, Level level, BlockPos pos, net.minecraft.world.entity.player.Player player,
                                       net.minecraft.world.item.ItemStack tool, boolean willHarvest, net.minecraft.world.level.material.FluidState fluid) {
        VoxelNodeEntity e = tileAt(level, pos, VoxelNodeEntity.class);
        if (e == null || player == null) return super.onDestroyedByPlayer(state, level, pos, player, tool, willHarvest, fluid);
        if (level.isClientSide())
            return e.parts().size() + e.deviceCount() <= 1 && super.onDestroyedByPlayer(state, level, pos, player, tool, willHarvest, fluid);
        if (!(e.getNode() instanceof VoxelNode node)) return super.onDestroyedByPlayer(state, level, pos, player, tool, willHarvest, fluid);
        VoxelNode.Aimed a = aimedBy(e, pos, player);
        int index = a == null ? -1 : a.part(), el = a == null ? -1 : a.element();
        // nothing of this block under the crosshair (mining went on after what was aimed at went): nothing goes
        // (AdventurAgent: a fallback took the cable left in the block, and with it the block)
        if (el < 0 && index < 0) {
            // the imitated block itself: it drops; the parts stay
            if (node.host != null) {
                if (a != null) node.clearHost(player);
                return false;
            }
            // only faces this version could not load are left (no part, plate or host to aim at): the block goes, as a
            // six-node block's does; onBreakBlock logs each discarded face. Else the block could never be broken.
            if (node.parts.isEmpty() && e.deviceCount() == 0)
                return super.onDestroyedByPlayer(state, level, pos, player, tool, willHarvest, fluid);
            return false;
        }
        node.breakingByPlayer = true;
        try {
            if (el >= 0) {
                if (!(player instanceof net.minecraft.server.level.ServerPlayer sp) || !node.playerAskToBreakSlot(sp, el)) return false;
            } else if (!node.playerAskToBreakPart(player, index)) return false;
        } finally {
            node.breakingByPlayer = false;
        }
        if (!node.isEmptyNode()) return false;   // (others remain)
        if (node.lastPartGone()) return false;
        return super.onDestroyedByPlayer(state, level, pos, player, tool, willHarvest, fluid);
    }
}
