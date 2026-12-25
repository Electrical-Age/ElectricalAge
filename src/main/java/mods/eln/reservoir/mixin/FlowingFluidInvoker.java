package mods.eln.reservoir.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The game's own test whether a fluid may flow from a block into the next (oil/Spill): claims mods put their veto there. */
@Mixin(FlowingFluid.class)
public interface FlowingFluidInvoker {
    @Invoker("canMaybePassThrough")
    boolean eln$canMaybePassThrough(BlockGetter level, BlockPos from, BlockState fromState, Direction dir, BlockPos to, BlockState toState, FluidState toFluid);
}
