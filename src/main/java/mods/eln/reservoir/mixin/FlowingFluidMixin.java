package mods.eln.reservoir.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import mods.eln.oil.FuelBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * A poured liquid looks for a way down through its own flow, as water and lava do: they find theirs in
 * #minecraft:washed_away_by_fluids, and without this one stopped seeing a ledge once it had flowed there, and spread
 * everywhere. Not by that tag: any other liquid would then wash fuel away.
 */
@Mixin(FlowingFluid.class)
public class FlowingFluidMixin {
    @WrapOperation(method = "canMaybePassThrough", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/material/FlowingFluid;canHoldAnyFluid(Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean eln$ownFlow(BlockState state, Operation<Boolean> original) {
        return original.call(state) || state.getBlock() instanceof FuelBlock && state.getFluidState().getType().isSame((Fluid) (Object) this);
    }
}
