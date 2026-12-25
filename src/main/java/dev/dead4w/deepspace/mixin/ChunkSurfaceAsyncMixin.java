package dev.dead4w.deepspace.mixin;

import dev.dead4w.deepspace.planet.Interior;
import net.minecraft.Util;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.status.ChunkStatusTasks;
import net.minecraft.world.level.chunk.status.ChunkStep;
import net.minecraft.world.level.chunk.status.WorldGenContext;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.Heightmap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.EnumSet;
import java.util.concurrent.CompletableFuture;

/**
 * Builds a chunk's surface on the worker pool, as vanilla does its noise. Vanilla runs the surface step inside the
 * one "worldgen" queue, so it waits behind every other chunk's surface, carvers and features: on a many-core machine
 * that queue is what limits generation, while the cores idle. The step reads and writes only its own chunk (it has
 * no neighbour requirements; nothing else touches the chunk until it is done), so it may run beside the queue.
 */
@Mixin(ChunkStatusTasks.class)
public abstract class ChunkSurfaceAsyncMixin {
    /** FlatLevelSource writes 98,304 identical states, leaving air in every palette. Start with one entry instead. */
    @Inject(method = "generateNoise", at = @At("HEAD"), cancellable = true)
    private static void deep_space$solidRock(WorldGenContext context, ChunkStep step, StaticCache2D<GenerationChunkHolder> cache,
                                            ChunkAccess chunk, CallbackInfoReturnable<CompletableFuture<ChunkAccess>> cir) {
        if (!(context.generator() instanceof FlatLevelSource flat) || Interior.index(context.level().dimension()) <= 0
                || !(chunk instanceof ProtoChunk proto) || proto.getBelowZeroRetrogen() != null) return;
        var layers = flat.settings().getLayers();
        var rock = Blocks.DEEPSLATE.defaultBlockState();
        if (layers.size() != chunk.getHeight()) return;
        for (var layer : layers) if (layer != rock) return;
        var sections = chunk.getSections();
        for (var section : sections) if (!section.hasOnlyAir()) return;
        for (int i = 0; i < sections.length; i++) {
            var states = new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, rock, PalettedContainer.Strategy.SECTION_STATES);
            sections[i] = new LevelChunkSection(states, sections[i].getBiomes());
        }
        Heightmap.primeHeightmaps(chunk, EnumSet.of(Heightmap.Types.OCEAN_FLOOR_WG, Heightmap.Types.WORLD_SURFACE_WG));
        cir.setReturnValue(CompletableFuture.completedFuture(chunk));
    }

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

    @Inject(method = "initializeLight", at = @At("HEAD"))
    private static void deep_space$interior(WorldGenContext context, ChunkStep step, StaticCache2D<GenerationChunkHolder> cache,
                                             ChunkAccess chunk, CallbackInfoReturnable<CompletableFuture<ChunkAccess>> cir) {
        if (context.level().dimension() != net.minecraft.world.level.Level.OVERWORLD
                || chunk.getMinBuildHeight() != -64
                || !(context.generator() instanceof net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator)) return;
        var pos = new net.minecraft.core.BlockPos.MutableBlockPos();
        var rock = Blocks.DEEPSLATE.defaultBlockState();
        var origin = chunk.getPos();
        for (int y = -64; y < -59; y++)
            for (int x = 0; x < 16; x++)
                for (int z = 0; z < 16; z++)
                    if (chunk.getBlockState(pos.set(origin.getBlockX(x), y, origin.getBlockZ(z))).is(Blocks.BEDROCK))
                        chunk.setBlockState(pos, rock, false);
    }
}
