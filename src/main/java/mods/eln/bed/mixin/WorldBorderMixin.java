package mods.eln.bed.mixin;

import mods.eln.bed.PlotGrid;
import net.minecraft.world.level.border.WorldBorder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Plots are past any border (Incognito's is 25 000 blocks out), and their blocks may be used and placed all the same. */
@Mixin(WorldBorder.class)
public abstract class WorldBorderMixin {
    @Inject(method = "isWithinBounds(DDD)Z", at = @At("HEAD"), cancellable = true)
    private void eln$plot(double x, double z, double margin, CallbackInfoReturnable<Boolean> cir) {
        if (PlotGrid.contains(x, z)) cir.setReturnValue(true);
    }
}
