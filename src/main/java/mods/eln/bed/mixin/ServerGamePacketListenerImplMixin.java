package mods.eln.bed.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import mods.eln.bed.SolidDecks;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Who stands on a trailer's deck isn't flying, and isn't kicked for it. */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {
    @ModifyReturnValue(method = "noBlocksAround", at = @At("RETURN"))
    private boolean eln$deck(boolean none, Entity entity) {
        return none && !SolidDecks.touches(entity, entity.level(), entity.getBoundingBox().inflate(0.0625).expandTowards(0, -0.55, 0));
    }
}
