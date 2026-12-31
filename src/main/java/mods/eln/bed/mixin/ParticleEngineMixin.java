package mods.eln.bed.mixin;

import mods.eln.bed.BedParticle;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The bits of a breaking block, which don't come through the level (ClientLevelMixin). */
@Mixin(ParticleEngine.class)
public abstract class ParticleEngineMixin {
    @Inject(method = "add", at = @At("HEAD"))
    private void eln$plot(Particle p, CallbackInfo ci) {
        ((BedParticle) p).eln$bringOut();
    }
}
