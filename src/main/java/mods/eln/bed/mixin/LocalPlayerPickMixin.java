package mods.eln.bed.mixin;

import mods.eln.client.entity.DeckRenderer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The crosshair on a trailer, or a block on its deck. */
@Mixin(LocalPlayer.class)
public abstract class LocalPlayerPickMixin {
    @Inject(method = "raycastHitResult", at = @At("RETURN"), cancellable = true)
    private void eln$beds(float partial, Entity camera, CallbackInfoReturnable<HitResult> cir) {
        cir.setReturnValue(DeckRenderer.pick((LocalPlayer) (Object) this, camera, partial, cir.getReturnValue()));
    }
}
