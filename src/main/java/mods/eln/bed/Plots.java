package mods.eln.bed;

import mods.eln.Eln;
import mods.eln.misc.Coordonate;
import mods.eln.node.NodeManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

/** A plot's own blocks: a floor for the load to stand on, and edges round it, so that nothing is placed, grows or flows past them. */
public final class Plots {
    private Plots() {
    }

    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Eln.MODID);

    /** The trailer's model shows the floor; this is what stands under a load and is clicked: a plate to the eye, but a full block to what
     *  asks for one to stand on or be fastened to (the cable router, torches). */
    public static final DeferredBlock<Block> FLOOR = BLOCKS.registerBlock("bed_floor", p -> new Unseen(p, Block.box(0, 13, 0, 16, 16, 16), Shapes.block()), Plots::ours);
    /** Nothing to click or to bump into, but nothing goes in its place either. */
    public static final DeferredBlock<Block> EDGE = BLOCKS.registerBlock("bed_edge", p -> new Unseen(p, Shapes.empty(), Shapes.empty()), p -> ours(p).noCollision());
    public static final VoxelShape HEADBOARD = Block.box(0, 0, 0.8, 16, 15.2, 3.6);
    /** An edge that is the headboard to who walks into it (TrailerShape's box of it). Clicks on that are the trailer's. */
    public static final DeferredBlock<Block> BOARD = BLOCKS.registerBlock("bed_board", p -> new Unseen(p, Shapes.empty(), HEADBOARD), Plots::ours);

    private static BlockBehaviour.Properties ours(BlockBehaviour.Properties p) {
        return p.strength(-1, 3_600_000).noLootTable().noOcclusion().sound(SoundType.METAL).pushReaction(PushReaction.IMMOVEABLE).isValidSpawn((s, l, at, t) -> false);
    }

    private static final class Unseen extends Block {
        private final VoxelShape shape, solid;

        Unseen(Properties p, VoxelShape shape, VoxelShape solid) {
            super(p);
            this.shape = shape;
            this.solid = solid;
        }

        @Override
        protected VoxelShape getCollisionShape(BlockState s, BlockGetter l, BlockPos p, CollisionContext c) {
            return solid;
        }

        @Override
        protected VoxelShape getShape(BlockState s, BlockGetter l, BlockPos p, CollisionContext c) {
            return shape;
        }

        @Override
        protected RenderShape getRenderShape(BlockState s) {
            return RenderShape.INVISIBLE;
        }

        @Override
        protected boolean propagatesSkylightDown(BlockState s) {
            return true;
        }

        @Override
        protected float getShadeBrightness(BlockState s, BlockGetter l, BlockPos p) {
            return 1;
        }
    }

    static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
    }

    public static boolean isOurs(BlockState s) {
        return s.is(FLOOR.get()) || s.is(EDGE.get()) || s.is(BOARD.get());
    }

    /** Lay the floor and the edges where they are missing (its chunk is loaded); what a load has put in the room stays. */
    static void build(ServerLevel l, int plot) {
        BlockPos a = PlotGrid.anchor(plot);
        // (the last block laid is the last to be looked at)
        if (l.getBlockState(a).is(FLOOR.get()) && l.getBlockState(a.offset(PlotGrid.HALF_X + 1, PlotGrid.HEIGHT + 1, PlotGrid.MAX_Z + 1)).is(EDGE.get())) return;
        for (BlockPos p : PlotGrid.shell(plot)) {
            BlockPos o = p.subtract(a);
            boolean over = PlotGrid.inFloor(o);
            if (over && o.getY() > 0 && o.getY() <= PlotGrid.HEIGHT || !l.getBlockState(p).isAir()) continue;
            boolean board = o.getY() == 1 && o.getZ() == PlotGrid.MAX_Z + 1 && Math.abs(o.getX()) <= PlotGrid.HALF_X;
            l.setBlock(p, (over && o.getY() == 0 ? FLOOR : board ? BOARD : EDGE).get().defaultBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    static void clear(ServerLevel l, int plot) {
        for (BlockPos p : PlotGrid.shell(plot)) if (isOurs(l.getBlockState(p))) l.removeBlock(p, false);
    }

    /** Does nothing stand in the plot's room: no block, and no device of EA's, which are saved apart from their blocks? Only a loaded plot can tell. */
    public static boolean isEmpty(ServerLevel l, int plot) {
        ChunkPos c = PlotGrid.chunk(plot);
        if (l.getChunkSource().getChunkNow(c.x(), c.z()) == null) return false;
        for (BlockPos p : PlotGrid.room(plot)) if (!l.getBlockState(p).isAir() || hasNode(l, p)) return false;
        return true;
    }

    /** Has nothing ever been put into this plot (loads its chunk)? */
    public static boolean untouched(ServerLevel l, int plot) {
        ChunkPos c = PlotGrid.chunk(plot);
        l.getChunk(c.x(), c.z());
        for (BlockPos p : PlotGrid.room(plot)) if (!l.getBlockState(p).isAir() || hasNode(l, p)) return false;
        return true;
    }

    private static boolean hasNode(ServerLevel l, BlockPos p) {
        Coordonate c = new Coordonate(p, l);
        return NodeManager.instance != null && (NodeManager.instance.getNodeFromCoordonate(c) != null || NodeManager.instance.hasOrphanAt(c));
    }
}
