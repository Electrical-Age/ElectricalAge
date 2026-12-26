package mods.eln.oil.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import mods.eln.oil.FuelBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.FireBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * An old flame with nothing under it that burns goes out in vanilla, whatever burns beside it: planks have long caught by
 * then, but heavy oil and residue burn so slowly that a pool went out with the flame in a burnt-out corner. Beside poured
 * fuel it burns on, as over it.
 */
@Mixin(FireBlock.class)
public class FireBlockMixin {
    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/block/FireBlock;canCatchFire(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)Z"))
    private boolean eln$besideFuel(FireBlock fire, BlockGetter level, BlockPos below, Direction face, Operation<Boolean> original) {
        return original.call(fire, level, below, face) || FuelBlock.burnsBeside(level, below.above());
    }
}
