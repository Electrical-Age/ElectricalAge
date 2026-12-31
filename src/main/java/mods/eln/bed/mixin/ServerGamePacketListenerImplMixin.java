package mods.eln.bed.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import mods.eln.bed.SolidDecks;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Who stands on a trailer's deck isn't flying, and isn't kicked for it; and nobody walks into what is on it. */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {
    @ModifyReturnValue(method = "noBlocksAround", at = @At("RETURN"))
    private boolean eln$deck(boolean none, Entity entity) {
        return none && !SolidDecks.touches(entity, entity.level(), entity.getBoundingBox().inflate(0.0625).expandTowards(0, -0.55, 0));
    }

    @ModifyReturnValue(method = "isEntityCollidingWithAnythingNew", at = @At("RETURN"))
    private boolean eln$intoDeck(boolean hit, LevelReader level, Entity entity, AABB was, double x, double y, double z) {
        return hit || SolidDecks.entered(entity, was, entity.getBoundingBox().move(x - entity.getX(), y - entity.getY(), z - entity.getZ()));
    }
}
