package mods.eln.bed.mixin;

import mods.eln.bed.PlotGrid;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Plots' chunks, which are never within the view's range, are kept beside the others. */
@Mixin(ClientChunkCache.class)
public abstract class ClientChunkCacheMixin {
    @Shadow
    @Final
    private ClientLevel level;
    @Shadow
    @Final
    private LevelChunk emptyChunk;
    @Unique
    private final Map<Long, LevelChunk> eln$plots = new ConcurrentHashMap<>();

    @Inject(method = "getChunk(IILnet/minecraft/world/level/chunk/status/ChunkStatus;Z)Lnet/minecraft/world/level/chunk/LevelChunk;", at = @At("HEAD"), cancellable = true)
    private void eln$get(int x, int z, ChunkStatus status, boolean orEmpty, CallbackInfoReturnable<LevelChunk> cir) {
        if (!PlotGrid.containsChunk(x, z)) return;
        LevelChunk c = eln$plots.get(ChunkPos.pack(x, z));
        cir.setReturnValue(c == null && orEmpty ? emptyChunk : c);
    }

    @Inject(method = "replaceWithPacketData", at = @At("HEAD"), cancellable = true)
    private void eln$put(int x, int z, ClientboundLevelChunkPacketData data, CallbackInfoReturnable<LevelChunk> cir) {
        if (!PlotGrid.containsChunk(x, z)) return;
        ChunkPos pos = new ChunkPos(x, z);
        LevelChunk c = eln$plots.computeIfAbsent(pos.pack(), k -> new LevelChunk(level, pos));
        c.replaceWithPacketData(x, z, data);
        level.onChunkLoaded(pos);
        cir.setReturnValue(c);
    }

    @Inject(method = "drop", at = @At("HEAD"), cancellable = true)
    private void eln$drop(ChunkPos pos, CallbackInfo ci) {
        if (!PlotGrid.containsChunk(pos.x(), pos.z())) return;
        LevelChunk c = eln$plots.remove(pos.pack());
        if (c != null) level.unload(c);
        ci.cancel();
    }
}
