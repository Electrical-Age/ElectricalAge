package mods.eln.bed.mixin;

import mods.eln.bed.PlotGrid;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatusTasks;
import net.minecraft.world.level.chunk.status.ChunkStep;
import net.minecraft.world.level.chunk.status.WorldGenContext;
import net.minecraft.world.level.levelgen.Heightmap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.EnumSet;
import java.util.concurrent.CompletableFuture;

/** Plots have no land: nothing is generated there but the biomes. */
@Mixin(ChunkStatusTasks.class)
public abstract class ChunkStatusTasksMixin {
    @Inject(method = "generateStructureStarts", at = @At("HEAD"), cancellable = true)
    private static void eln$starts(WorldGenContext context, ChunkStep step, StaticCache2D<GenerationChunkHolder> chunks, ChunkAccess chunk,
                                   CallbackInfoReturnable<CompletableFuture<ChunkAccess>> cir) {
        if (!PlotGrid.containsChunk(chunk.getPos().x(), chunk.getPos().z())) return;
        context.level().onStructureStartsAvailable(chunk);
        cir.setReturnValue(CompletableFuture.completedFuture(chunk));
    }

    @Inject(method = "buildTerrain", at = @At("HEAD"), cancellable = true)
    private static void eln$terrain(WorldGenContext context, ChunkStep step, StaticCache2D<GenerationChunkHolder> chunks, ChunkAccess chunk,
                                    CallbackInfoReturnable<CompletableFuture<ChunkAccess>> cir) {
        if (!PlotGrid.containsChunk(chunk.getPos().x(), chunk.getPos().z())) return;
        Heightmap.primeHeightmaps(chunk, EnumSet.of(Heightmap.Types.MOTION_BLOCKING, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
            Heightmap.Types.OCEAN_FLOOR, Heightmap.Types.WORLD_SURFACE));
        cir.setReturnValue(CompletableFuture.completedFuture(chunk));
    }

    @Inject(method = {"generateStructureReferences", "generateFeatures", "generateSpawn"}, at = @At("HEAD"), cancellable = true)
    private static void eln$nothing(WorldGenContext context, ChunkStep step, StaticCache2D<GenerationChunkHolder> chunks, ChunkAccess chunk,
                                    CallbackInfoReturnable<CompletableFuture<ChunkAccess>> cir) {
        if (PlotGrid.containsChunk(chunk.getPos().x(), chunk.getPos().z())) cir.setReturnValue(CompletableFuture.completedFuture(chunk));
    }
}
