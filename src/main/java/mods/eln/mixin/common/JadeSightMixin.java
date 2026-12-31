package mods.eln.mixin.common;

import mods.eln.bed.BedCarrier;
import mods.eln.bed.PlotGrid;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Predicate;

/** Jade (optional) looks for entities by their boxes, and a trailer's is over its whole load: it takes the game's word for what is a trailer and what is on it. */
@Pseudo
@Mixin(targets = "snownee.jade.overlay.RayTracing")
public abstract class JadeSightMixin {
    @Shadow(remap = false)
    private HitResult target;
    @Shadow(remap = false)
    private Vec3 hitLocation;

    @Inject(method = "fire", at = @At("HEAD"), cancellable = true, remap = false)
    private void eln$onDeck(CallbackInfo ci) {
        if (Minecraft.getInstance().hitResult instanceof BlockHitResult h && h.getType() == HitResult.Type.BLOCK && PlotGrid.contains(h.getBlockPos())) {
            target = h;
            hitLocation = h.getLocation();
            ci.cancel();
        }
    }

    @ModifyVariable(method = "getEntityHitResult", at = @At("HEAD"), argsOnly = true, remap = false)
    private static Predicate<Entity> eln$notByItsBox(Predicate<Entity> may) {
        return e -> !(e instanceof BedCarrier) && may.test(e);
    }
}
