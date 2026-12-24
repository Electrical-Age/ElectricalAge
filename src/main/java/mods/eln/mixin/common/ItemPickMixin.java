package mods.eln.mixin.common;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import mods.eln.node.voxel.SightLine;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The ray an item traces for itself, on both sides (a bucket, a glass bottle, a boat, a spawn egg): past a voxel block's
 * outline it only brushes, as the crosshair (SightLine, #661), so a bucket acts on the block that is outlined.
 */
@Mixin(Item.class)
public abstract class ItemPickMixin {
    @ModifyReturnValue(method = "getPlayerPOVHitResult", at = @At("RETURN"))
    private static BlockHitResult eln$lookOn(BlockHitResult hit, Level level, Player player, ClipContext.Fluid fluid) {
        // (its own line, by the player's yaw: on the server the view vector is by the head's, up to a tick behind)
        return SightLine.lookOn(player, player.getEyePosition(), Player.calculateViewVector(player.getXRot(), player.getYRot()),
            player.blockInteractionRange(), hit, fluid);
    }
}
