package mods.eln.oil;

import mods.eln.oil.mixin.FireBlockInvoker;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.jspecify.annotations.Nullable;

/**
 * A poured fluid's block (Pour): a liquid that vanilla's fire spreads to, stands on and burns away. Vanilla alone never
 * uses a liquid up (what fire removes is written back as the liquid it held), so a burnt source goes here, and a burnt
 * flowing block takes its source with it by Pour.usesUp; the flame goes on to the fuel beside it. Fuel against lava catches at once, and a flint and steel or a
 * fire charge used on it lights its surface. Latex is one too, that doesn't burn. Lakes and ponds are another block
 * (ReservoirOilBlock) and never burn.
 */
public final class FuelBlock extends LiquidBlock {
    public final Pour pour;

    FuelBlock(FlowingFluid fluid, Pour pour, Properties p) {
        super(fluid, p);
        this.pour = pour;
    }

    public boolean canBurn() {
        return pour.burns() > 0 && Pour.fires;
    }

    /** Fire can stand by it. (NeoForge's own rule is "spreads to it", which would put out a flame on heavy oil.) */
    @Override
    public boolean isFlammable(BlockState state, BlockGetter level, BlockPos pos, Direction side) {
        return canBurn();
    }

    @Override
    public int getFireSpreadSpeed(BlockState state, BlockGetter level, BlockPos pos, Direction side) {
        return !canBurn() ? 0 : asking ? Math.max(1, pour.catches()) : pour.catches();
    }

    @Override
    public int getFlammability(BlockState state, BlockGetter level, BlockPos pos, Direction side) {
        return canBurn() ? pour.burns() : 0;
    }

    @Override
    public boolean ignitedByLava(BlockState state, BlockGetter level, BlockPos pos, Direction side) {
        return canBurn();
    }

    /** A flame burnt this block: it, or with luck the source it flows from, is used up. With an item (a dispenser's flint
     *  and steel, which sends what it can't put a fire in here), it is only lit. */
    @Override
    public boolean onCaughtFire(BlockState state, Level level, BlockPos pos, @Nullable Direction side, @Nullable LivingEntity igniter, ItemStack item) {
        if (!item.isEmpty()) return !level.isClientSide() && light(level, pos, null);
        if (!level.isClientSide() && canBurn()) {
            BlockPos source = state.getFluidState().isSource() ? pos : level.getRandom().nextDouble() < pour.usesUp() ? source(level, pos) : null;
            if (source != null) level.setBlock(source, Blocks.AIR.defaultBlockState(), 3);
            passOn(level, pos);
            if (source != null && !source.equals(pos)) passOn(level, source);   // (what else fed on it may be out of pos's reach)
        }
        return super.onCaughtFire(state, level, pos, side, igniter, item);
    }

    /** Set while spreads asks: heavy oil and residue, which fire doesn't spread to, count too then. */
    private static boolean asking;

    /** Whether fire may come to the air at p by itself: vanilla's own question before it spreads there, which is where
     *  claims mods stop it (they don't refuse a place event without a player). */
    private static boolean spreads(Level level, BlockPos p) {
        asking = true;
        try {
            return ((FireBlockInvoker) Blocks.FIRE).eln$getIgniteOdds(level, p) > 0;
        } finally {
            asking = false;
        }
    }

    /** The flame over a block dies with it, and a pool lit once went out with most of it left. So other fuel, a source up to
     *  two blocks away with nothing solid between, else what flows beside pos, looks a tick later, when pos is fire or air,
     *  whether the pool still burns there. Only fuel that has room for a flame, and where fire may spread; what is under pos
     *  has pos. */
    private static void passOn(Level level, BlockPos pos) {
        BlockPos to = beside(level, pos, true);
        if (to != null) level.scheduleTick(to, level.getBlockState(to).getBlock(), 1);
    }

    /** The fuel by pos that a flame there goes on to, or null. burnt: pos has just burnt away. */
    private static @Nullable BlockPos beside(Level level, BlockPos pos, boolean burnt) {
        BlockPos to = null;
        boolean source = false;
        int seen = 0;
        for (BlockPos p : BlockPos.betweenClosed(pos.offset(-2, -1, -2), pos.offset(2, 1, 2))) {
            if (p.equals(pos) || !level.isLoaded(p)) continue;
            BlockState s = level.getBlockState(p);
            if (!(s.getBlock() instanceof FuelBlock f) || !f.canBurn()) continue;
            boolean still = s.getFluidState().isSource();
            if (p.distChessboard(pos) > 1) {
                BlockPos mid = pos.offset((p.getX() - pos.getX()) / 2, 0, (p.getZ() - pos.getZ()) / 2);
                if (!still || !level.getBlockState(mid).getCollisionShape(level, mid).isEmpty()) continue;
            }
            if (source && !still) continue;
            BlockPos room = burnt && p.equals(pos.below()) ? pos : room(level, p);
            if (room == null || room != pos && !spreads(level, room)) continue;
            if (still && !source) seen = 0;
            source = still;
            if (level.getRandom().nextInt(++seen) == 0) to = p.immutable();
        }
        return to;
    }

    /** (from passOn) Lit, unless a flame stands on it or on fuel beside it, or it rains on it; if other fuel has flowed over
     *  it since, that or what is beside it, once. For a source,
     *  only a flame on a source counts: what flows may dry up under the other. */
    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!canBurn() || !level.canSpreadFireAround(pos)) return;
        for (BlockPos p : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 1, 1))) {
            BlockState on = level.getBlockState(p);
            if (on.getBlock() instanceof FuelBlock && (on.getFluidState().isSource() || !state.getFluidState().isSource())
                && level.getBlockState(p.above()).is(BlockTags.FIRE)) return;
        }
        BlockPos p = room(level, pos);
        if (p == null) {
            BlockPos next = beside(level, pos, false);
            p = next == null ? null : room(level, next);
        }
        if (p != null && !level.isRainingAt(p) && spreads(level, p)) flame(level, p, null);
    }

    /** Poured fuel that burns touches pos: a flame there has something to burn. */
    public static boolean burnsBeside(BlockGetter level, BlockPos pos) {
        for (Direction d : Direction.values()) if (level.getBlockState(pos.relative(d)).getBlock() instanceof FuelBlock f && f.canBurn()) return true;
        return false;
    }

    /** What flowed here has dried up, and a flame by it may die with it: the flame goes on, as from a burnt block. */
    @Override
    protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean moved) {
        super.affectNeighborsAfterRemoval(state, level, pos, moved);
        if (state.getFluidState().isSource() || !canBurn() || !level.getBlockState(pos).isAir()) return;
        for (Direction d : Direction.values()) {
            if (level.getBlockState(pos.relative(d)).is(BlockTags.FIRE)) {
                passOn(level, pos);
                return;
            }
        }
    }

    /** The most blocks followed upstream: a fall of the world's height with a pool at each end is less. */
    static final int UPSTREAM = 1024;

    /** The source the fluid at pos flows from: up a fall, else to the fuller neighbour. Null if it has none (it is
     *  drying up) or it is in chunks that aren't loaded. */
    public static @Nullable BlockPos source(Level level, BlockPos pos) {
        BlockPos p = pos;
        FluidState f = level.getFluidState(p);
        for (int i = 0; i < UPSTREAM && !f.isEmpty(); i++) {
            if (f.isSource()) return p.immutable();
            BlockPos next = null;
            FluidState best = f;
            BlockPos up = p.above();
            FluidState above = level.getFluidState(up);
            if (above.getType().isSame(f.getType())) {
                next = up;
                best = above;
            } else {
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    BlockPos n = p.relative(d);
                    if (!level.isLoaded(n)) continue;
                    FluidState g = level.getFluidState(n);
                    if (g.getType().isSame(f.getType()) && (g.isSource() || g.getAmount() > best.getAmount() && !best.isSource())) {
                        next = n;
                        best = g;
                    }
                }
            }
            if (next == null) return null;
            p = next;
            f = best;
        }
        return null;
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        super.onPlace(state, level, pos, old, moved);
        if (!old.is(this)) catchFromLava(level, pos);
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, @Nullable Orientation orientation, boolean moved) {
        super.neighborChanged(state, level, pos, block, orientation, moved);
        catchFromLava(level, pos);
    }

    /** (Vanilla's lava alone lights what is beside it about once a minute.) Not in the rain. */
    private void catchFromLava(Level level, BlockPos pos) {
        if (!canBurn() || !(level instanceof ServerLevel sl) || !sl.canSpreadFireAround(pos)) return;
        BlockPos lava = null;
        for (Direction d : Direction.values()) {
            BlockPos n = pos.relative(d);
            BlockState s = level.getBlockState(n);
            if (s.is(BlockTags.FIRE)) return;   // (it burns already)
            if (s.getFluidState().is(FluidTags.LAVA)) lava = n;
        }
        BlockPos p = lava == null ? null : room(level, pos);
        if (p == null || level.isRainingAt(p) || !spreads(level, p)) return;
        BlockState fire = EventHooks.fireFluidPlaceBlockEvent(level, p, lava, BaseFireBlock.getState(level, p));
        if (fire != level.getBlockState(p)) level.setBlock(p, fire, 11);
    }

    /** Where a flame on the fuel at pos stands: over it, else beside it, where there is air. Null if there is none. */
    private static @Nullable BlockPos room(Level level, BlockPos pos) {
        for (Direction d : new Direction[]{Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST}) {
            BlockPos p = pos.relative(d);
            if (level.isInWorldBounds(p) && level.getBlockState(p).isAir()) return p;
        }
        return null;
    }

    /** A flame at p, unless a listener of the place event refuses it (a claims mod, for by: the player, or null). */
    private static boolean flame(Level level, BlockPos p, @Nullable Entity by) {
        BlockSnapshot was = BlockSnapshot.create(level.dimension(), level, p);
        if (!level.setBlock(p, BaseFireBlock.getState(level, p), 11)) return false;
        if (!EventHooks.onBlockPlace(by, was, Direction.UP)) return true;
        was.restore(11);
        return false;
    }

    /** A flame on the fuel at pos, lit by a player or by nobody (null). False if there is no room for one, it can't burn or
     *  the place event refuses it. */
    public boolean light(Level level, BlockPos pos, @Nullable Entity by) {
        BlockPos p = canBurn() ? room(level, pos) : null;
        return p != null && flame(level, p, by);
    }

    /** The fuel at pos, spilled by a vessel at from, lights itself: in the claim that stood in, else if fire may spread to
     *  where its flame would stand. */
    public boolean lightItself(ServerLevel level, BlockPos pos, BlockPos from) {
        BlockPos p = canBurn() ? room(level, pos) : null;
        return p != null && (mods.eln.compat.Claims.sameClaim(level, p, from) || spreads(level, p)) && flame(level, p, null);
    }

    /** A flint and steel's or a fire charge's right-click passes through a liquid to the bed, where fire has no room: the
     *  fuel it passes first is lit instead. */
    public static void onUse(PlayerInteractEvent.RightClickBlock e) {
        if (strike(e)) {
            e.setCanceled(true);
            e.setCancellationResult(InteractionResult.SUCCESS);
        }
    }

    /** The same with nothing behind the fuel in reach. */
    public static void onUse(PlayerInteractEvent.RightClickItem e) {
        if (strike(e)) {
            e.setCanceled(true);
            e.setCancellationResult(InteractionResult.SUCCESS);
        }
    }

    private static boolean strike(PlayerInteractEvent e) {
        ItemStack stack = e.getItemStack();
        boolean charge = stack.is(Items.FIRE_CHARGE);
        if (!charge && !stack.canPerformAction(ItemAbilities.FIRESTARTER_LIGHT)) return false;
        Player player = e.getEntity();
        Level level = e.getLevel();
        // (SightLine's rays pass through liquids; this one is for the liquid)
        var eye = player.getEyePosition();
        BlockHitResult hit = level.clip(new ClipContext(eye, eye.add(player.getViewVector(1f).scale(player.blockInteractionRange())),
            ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, player));
        if (hit.getType() != HitResult.Type.BLOCK) return false;
        BlockPos pos = hit.getBlockPos();
        if (!(level.getBlockState(pos).getBlock() instanceof FuelBlock fuel) || !fuel.canBurn()) return false;
        if (!level.mayInteract(player, pos) || !player.mayUseItemAt(pos.above(), Direction.UP, stack)) return false;
        if (level.isClientSide()) return true;
        if (!fuel.light(level, pos, player)) return true;
        level.playSound(null, pos, charge ? SoundEvents.FIRECHARGE_USE : SoundEvents.FLINTANDSTEEL_USE, SoundSource.BLOCKS, 1f,
            level.getRandom().nextFloat() * 0.4f + 0.8f);
        level.gameEvent(player, GameEvent.BLOCK_PLACE, pos);
        if (charge) stack.consume(1, player);
        else stack.hurtAndBreak(1, player, e.getHand().asEquipmentSlot());
        return true;
    }
}
