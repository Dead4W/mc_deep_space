package dev.dead4w.deepspace.planet;

import dev.dead4w.deepspace.DeepSpace;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.lighting.LightEngine;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.EnumSet;

import static dev.dead4w.deepspace.planet.Interior.BAND;
import static dev.dead4w.deepspace.planet.Interior.FLOOR;
import static dev.dead4w.deepspace.planet.Interior.STEP;

/**
 * Layer one is made of whole rock, its top section too, which is the bottom section of the surface level. {@link
 * Interior#mirror} keeps later edits the same on both sides; caves, ores and lava the surface was made with are
 * copied here, once both chunks are loaded. Otherwise a cave would be rock from below and open at the crossing.
 */
@EventBusSubscriber(modid = DeepSpace.MOD_ID)
public final class InteriorOverlap {
    private InteriorOverlap() {}

    private static final long BUDGET = 2_000_000;
    private static final LongLinkedOpenHashSet QUEUE = new LongLinkedOpenHashSet();

    @SubscribeEvent
    static void load(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getChunk() instanceof LevelChunk)) return;
        int i = Interior.index(level.dimension());
        if (i == 0 || i == 1) QUEUE.add(event.getChunk().getPos().toLong());
    }

    @SubscribeEvent
    static void tick(ServerTickEvent.Post event) {
        long start = System.nanoTime();
        while (!QUEUE.isEmpty() && System.nanoTime() - start < BUDGET)
            copy(event.getServer(), new ChunkPos(QUEUE.removeFirstLong()));
    }

    @SubscribeEvent
    static void stopped(ServerStoppedEvent event) {
        QUEUE.clear();
    }

    /** Nothing to do while one of the two is not there: its own load comes back to it. */
    static void copy(MinecraftServer server, ChunkPos pos) {
        var lower = server.getLevel(Interior.key(1));
        if (lower == null) return;
        LevelChunk to = lower.getChunkSource().getChunkNow(pos.x, pos.z);
        LevelChunk from = to == null ? null : server.overworld().getChunkSource().getChunkNow(pos.x, pos.z);
        if (from == null) return;
        var source = from.getSection(from.getSectionIndex(FLOOR));
        var target = to.getSection(to.getSectionIndex(STEP));
        boolean empty = target.hasOnlyAir(), changed = false;
        var light = lower.getChunkSource().getLightEngine();
        var at = new BlockPos.MutableBlockPos();
        for (int y = 0; y < BAND; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            var state = source.getBlockState(x, y, z);
            var old = target.getBlockState(x, y, z);
            if (state == old) continue;
            at.set(pos.getMinBlockX() + x, STEP + y, pos.getMinBlockZ() + z);
            if (old.hasBlockEntity()) to.removeBlockEntity(at);
            // Not through the level: placed lava and water would start to flow and harden, and the surface with them.
            target.setBlockState(x, y, z, state);
            if (state.getBlock() instanceof net.minecraft.world.level.block.EntityBlock block) {
                var entity = block.newBlockEntity(at.immutable(), state);
                if (entity != null) to.addAndRegisterBlockEntity(entity);
            }
            if (LightEngine.hasDifferentLightProperties(lower, at, old, state)) {
                to.getSkyLightSources().update(to, x, STEP + y, z);
                light.checkBlock(at.immutable());
            }
            lower.getChunkSource().blockChanged(at.immutable());
            changed = true;
        }
        if (!changed) return;
        if (empty != target.hasOnlyAir()) light.updateSectionStatus(at.set(pos.getMinBlockX(), STEP, pos.getMinBlockZ()), !empty);
        Heightmap.primeHeightmaps(to, EnumSet.of(Heightmap.Types.WORLD_SURFACE, Heightmap.Types.OCEAN_FLOOR,
                Heightmap.Types.MOTION_BLOCKING, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES));
        to.setUnsaved(true);
    }
}
