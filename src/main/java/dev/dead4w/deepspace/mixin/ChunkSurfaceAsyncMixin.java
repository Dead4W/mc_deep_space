package dev.dead4w.deepspace.mixin;

import net.minecraft.Util;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatusTasks;
import net.minecraft.world.level.chunk.status.ChunkStep;
import net.minecraft.world.level.chunk.status.WorldGenContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;

/**
 * Builds a chunk's surface on the worker pool, as vanilla does its noise. Vanilla runs the surface step inside the
 * one "worldgen" queue, so it waits behind every other chunk's surface, carvers and features: on a many-core machine
 * that queue is what limits generation, while the cores idle. The step reads and writes only its own chunk (it has
 * no neighbour requirements; nothing else touches the chunk until it is done), so it may run beside the queue.
 */
@Mixin(ChunkStatusTasks.class)
public abstract class ChunkSurfaceAsyncMixin {
    @Inject(method = "generateSurface", at = @At("HEAD"), cancellable = true)
    private static void deep_space$surfaceAsync(WorldGenContext context, ChunkStep step, StaticCache2D<GenerationChunkHolder> cache,
                                             ChunkAccess chunk, CallbackInfoReturnable<CompletableFuture<ChunkAccess>> cir) {
        ServerLevel level = context.level();
        cir.setReturnValue(CompletableFuture.supplyAsync(() -> {
            WorldGenRegion region = new WorldGenRegion(level, cache, step, chunk);
            context.generator().buildSurface(region, level.structureManager().forWorldGenRegion(region),
                    level.getChunkSource().randomState(), chunk);
            return chunk;
        }, Util.backgroundExecutor()));
    }
}
