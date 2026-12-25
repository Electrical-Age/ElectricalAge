package mods.eln.oil;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import net.neoforged.neoforge.fluids.FluidType;

/**
 * How a fluid behaves poured out into the world (Baughn 2026-12-25: "you'd be able to pour them out"): crude, the
 * column's liquid cuts and latex. Flow follows the species' viscosity at 20 °C, catching its flash point.
 *
 * @param drop     levels lost per block (1: 7 blocks far, 2: 3, 3: 2, 4: 1)
 * @param slope    how far it looks for a way down (blocks)
 * @param ticks    ticks per block of flow
 * @param catches  how readily fire spreads to it (vanilla's ignite odds: oak planks 5; no number above 0 catches less
 *                 readily than those); 0: only a flame that touches it burns it
 * @param burns    how fast a flame burns a block of it away (vanilla's burn odds: oak planks 20); 0: it doesn't burn
 * @param usesUp   the chance that a flame burning a flowing block of it uses up the source it flows from (a flame its
 *                 source is out of reach of would burn for ever otherwise)
 * @param push     how much of a swimmer's stroke counts
 * @param drag     the share of its speed a swimmer keeps each tick, sideways
 * @param dragY    the same, up and down
 * @param sink     the share of gravity that pulls a swimmer down
 */
public record Pour(int drop, int slope, int ticks, int catches, int burns, double usesUp,
                   float push, double drag, double dragY, double sink) {
    public static final Pour
        GASOLINE = new Pour(1, 4, 5, 100, 100, 0.1, 0.02f, 0.8, 0.8, 1 / 16.0),
        DIESEL = new Pour(2, 2, 10, 5, 20, 0.1, 0.02f, 0.75, 0.75, 1 / 12.0),
        CRUDE = new Pour(2, 2, 30, 60, 40, 0.1, 0.015f, 0.6, 0.7, 1 / 6.0),
        LATEX = new Pour(2, 2, 30, 0, 0, 0, 0.015f, 0.6, 0.7, 1 / 6.0),
        HEAVY_OIL = new Pour(3, 2, 40, 0, 10, 0.5, 0.012f, 0.45, 0.6, 1 / 6.0),
        RESIDUE = new Pour(4, 1, 60, 0, 5, 0.5, 0.01f, 0.3, 0.5, 1 / 6.0);

    /** Config fire.poolFires: poured fuel burns. Off: nothing lights it. */
    public static volatile boolean fires = true;

    /** Its flow, on the fluid's properties. */
    BaseFlowingFluid.Properties flow(BaseFlowingFluid.Properties p) {
        return p.slopeFindDistance(slope).levelDecreasePerBlock(drop).tickRate(ticks);
    }

    static BlockBehaviour.Properties block(BlockBehaviour.Properties p, MapColor colour) {
        return p.mapColor(colour).replaceable().noCollision().strength(100f).pushReaction(PushReaction.POPPED)
            .noLootTable().liquid().sound(SoundType.EMPTY);
    }

    /**
     * The one way to put a poured fluid into the world other than its bucket (a spill): at pos a source (level 8) or a
     * flowing block of level 1-7, which dries up at its next flow tick unless something feeds it. Only where it would flow
     * by itself: into air and what a liquid washes away (which drops), over a lower level of the same fluid; never over
     * fire, another liquid or a block, and in a loaded chunk. False: nothing placed.
     */
    public static boolean place(ServerLevel level, BlockPos pos, FlowingFluid fluid, int amount) {
        if (amount <= 0 || !level.isLoaded(pos)) return false;
        FluidState f = amount >= 8 ? fluid.getSource(false) : fluid.getFlowing(amount, false);
        BlockState want = f.createLegacyBlock(), there = level.getBlockState(pos);
        if (want.isAir() || !level.isInWorldBounds(pos) || !takes(there, fluid)) return false;
        if (there.getFluidState().getAmount() >= f.getAmount() && !f.isSource()) return false;
        if (there.getFluidState().isEmpty() && !there.isAir()) level.destroyBlock(pos, true);
        return level.setBlock(pos, want, 3);
    }

    /** Whether a source of fluid can go where there is: air, what a liquid washes away, or its own flow. */
    static boolean takes(BlockState there, Fluid fluid) {
        if (stops(there, fluid)) return false;
        FluidState now = there.getFluidState();
        return now.isEmpty() ? there.isAir() || there.is(BlockTags.WASHED_AWAY_BY_FLUIDS) : !now.isSource();
    }

    /** Does what is there stop a poured fluid: fire (it would put it out; it catches instead) or another liquid. */
    static boolean stops(BlockState there, Fluid fluid) {
        FluidState f = there.getFluidState();
        return there.is(BlockTags.FIRE) || !f.isEmpty() && !f.getType().isSame(fluid);
    }

    /** Its source block; flows as any fluid but for what stops it. */
    static final class Source extends BaseFlowingFluid.Source {
        Source(Properties p) {
            super(p);
        }

        @Override
        protected void spreadTo(LevelAccessor level, BlockPos pos, BlockState state, net.minecraft.core.Direction dir, FluidState target) {
            if (!stops(state, this)) super.spreadTo(level, pos, state, dir, target);
        }
    }

    /** Its flowing block. */
    static final class Flowing extends BaseFlowingFluid.Flowing {
        Flowing(Properties p) {
            super(p);
        }

        @Override
        protected void spreadTo(LevelAccessor level, BlockPos pos, BlockState state, net.minecraft.core.Direction dir, FluidState target) {
            if (!stops(state, this)) super.spreadTo(level, pos, state, dir, target);
        }
    }

    /**
     * Its fluid type: how an entity moves in it. NeoForge leaves custom fluids to say so (without this, a player in a
     * lake couldn't move at all: AdventurAgent). Like water, thicker: slower, sinking slowly, with a jump out at the shore.
     */
    static final class Type extends FluidType {
        final Pour pour;

        Type(Pour pour, FluidType.Properties p) {
            super(p.canExtinguish(false).canConvertToSource(false).supportsBoating(true).canSwim(true).canDrown(true)
                .motionScale(0.003).fallDistanceModifier(0f));
            this.pour = pour;
        }

        @Override
        public boolean move(LivingEntity entity, Vec3 input, double gravity) {
            double oldY = entity.getY();
            entity.moveRelative(pour.push, input);
            entity.move(MoverType.SELF, entity.getDeltaMovement());
            var m = entity.getDeltaMovement().multiply(pour.drag, pour.dragY, pour.drag);
            if (gravity != 0) m = m.add(0, -gravity * pour.sink, 0);
            entity.setDeltaMovement(m);
            // climb out at the shore, as in water
            var d = entity.getDeltaMovement();
            if (entity.horizontalCollision && entity.isFree(d.x, d.y + 0.6 - entity.getY() + oldY, d.z))
                entity.setDeltaMovement(d.x, 0.3, d.z);
            return true;
        }
    }
}
