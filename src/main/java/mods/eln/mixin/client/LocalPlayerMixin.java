package mods.eln.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import mods.eln.node.voxel.SightLine;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * What the crosshair is on (Minecraft.hitResult): a ray that only brushed a voxel block's outline goes on to the cable,
 * pipe or device it does meet behind it (SightLine, #661). It changes the finished answer, whoever worked it out, and only
 * where that is a voxel block. Optional: without it the first outline is picked, as before.
 */
@Mixin(LocalPlayer.class)
public abstract class LocalPlayerMixin {
    @ModifyReturnValue(method = "raycastHitResult", at = @At("RETURN"))
    private HitResult eln$lookOn(HitResult hit, float partial, Entity camera) {
        return SightLine.lookOn(camera, partial, ((LocalPlayer) (Object) this).blockInteractionRange(), hit);
    }
}
