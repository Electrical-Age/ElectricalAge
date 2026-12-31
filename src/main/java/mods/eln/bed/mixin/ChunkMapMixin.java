package mods.eln.bed.mixin;

import mods.eln.bed.PlotGrid;
import mods.eln.bed.PlotWatch;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A plot's chunk is watched by those who see its bed: block changes and node publishes go to them. */
@Mixin(ChunkMap.class)
public abstract class ChunkMapMixin {
    @Inject(method = "isChunkTracked", at = @At("HEAD"), cancellable = true)
    private void eln$plot(ServerPlayer player, int x, int z, CallbackInfoReturnable<Boolean> cir) {
        if (PlotGrid.containsChunk(x, z)) cir.setReturnValue(PlotWatch.shows(player, x, z));
    }
}
