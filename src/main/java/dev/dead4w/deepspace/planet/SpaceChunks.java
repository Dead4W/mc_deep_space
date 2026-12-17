package dev.dead4w.deepspace.planet;

import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.sable.SableAsteroids;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/**
 * The chunks of space are empty (solid things are Sable sub-levels, {@link SpaceAsteroids}). Saving an empty chunk
 * writes ~1 KB for nothing (and a 4 KB sector), so an empty one is not saved ({@code SpaceChunkSaveMixin}): it is
 * made again, empty, the next time. A chunk that was on disk is still saved when it changes, or old blocks would
 * come back.
 */
@EventBusSubscriber(modid = DeepSpace.MOD_ID)
public final class SpaceChunks {
    private SpaceChunks() {}

    public static boolean emptyTerrain(net.minecraft.world.level.Level level) {
        return Space.is(level) || Planet.isOrbit(level.dimension());
    }

    /** Chunks of space that were read from disk (they have something, or had). */
    private static final java.util.Map<net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level>, LongSet> ON_DISK = new java.util.HashMap<>();

    @SubscribeEvent
    static void loaded(ChunkEvent.Load e) {
        if (!e.isNewChunk() && e.getLevel() instanceof ServerLevel level && emptyTerrain(level))
            synchronized (ON_DISK) {
                ON_DISK.computeIfAbsent(level.dimension(), k -> new LongOpenHashSet()).add(e.getChunk().getPos().toLong());
            }
    }

    @SubscribeEvent
    static void stopped(ServerStoppedEvent e) {
        synchronized (ON_DISK) {
            ON_DISK.clear();
        }
    }

    /** This chunk need not be written: space, nothing in it, never on disk, not part of a sub-level's plot. */
    public static boolean skipSave(ServerLevel level, ChunkAccess chunk) {
        if (!emptyTerrain(level)) return false;
        for (LevelChunkSection s : chunk.getSections()) if (!s.hasOnlyAir()) return false;
        if (!chunk.getBlockEntitiesPos().isEmpty()) return false;
        synchronized (ON_DISK) {
            LongSet on = ON_DISK.get(level.dimension());
            if (on != null && on.contains(chunk.getPos().toLong())) return false;
        }
        return !SableAsteroids.plotChunk(level, chunk.getPos());
    }
}
