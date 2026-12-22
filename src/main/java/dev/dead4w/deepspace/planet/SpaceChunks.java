package dev.dead4w.deepspace.planet;

import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.sable.SableAsteroids;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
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

    public static boolean emptyTerrain(Level level) {
        return Space.is(level) || Planet.isOrbit(level.dimension());
    }

    /** Sable handles moving hulls separately. Only its storage plots need vanilla block collision scans. */
    public static boolean outsidePlotsInSpace(Level level, int x0, int z0, int x1, int z1) {
        if (!emptyTerrain(level)) return false;
        var plots = SubLevelContainer.getContainer(level);
        if (plots == null) return false;

        // Sable's origin and side length are in plots. Convert both ends from blocks via chunks.
        int shift = 4 + plots.getLogPlotSize();
        var origin = plots.getOrigin();
        int side = 1 << plots.getLogSideLength();
        return (x1 >> shift) < origin.x || (x0 >> shift) >= origin.x + side
                || (z1 >> shift) < origin.y || (z0 >> shift) >= origin.y + side;
    }

    /**
     * A chunk of empty space that is not loaded now, and not one of Sable's plots. Reading a block there need not load
     * it (main thread only: elsewhere it cannot be told, and the answer is no).
     */
    public static boolean unloadedVoid(ServerLevel level, int chunkX, int chunkZ) {
        if (!emptyTerrain(level) || !level.getServer().isSameThread()) return false;
        int x = chunkX << 4, z = chunkZ << 4;
        return level.getChunkSource().getChunkNow(chunkX, chunkZ) == null && outsidePlotsInSpace(level, x, z, x, z);
    }

    /** Whether a chunk of space is as every empty one: no blocks in it, nor beside it to light it. */
    public static boolean plainVoid(ServerLevel level, LevelChunk chunk) {
        if (!emptyTerrain(level)) return false;
        ChunkPos p = chunk.getPos();
        if (!outsidePlotsInSpace(level, p.getMinBlockX(), p.getMinBlockZ(), p.getMaxBlockX(), p.getMaxBlockZ())) return false;
        for (int dz = -1; dz <= 1; dz++)
            for (int dx = -1; dx <= 1; dx++) {
                LevelChunk c = dx == 0 && dz == 0 ? chunk : level.getChunkSource().getChunkNow(p.x + dx, p.z + dz);
                if (c != null) for (LevelChunkSection s : c.getSections()) if (!s.hasOnlyAir()) return false;
            }
        return true;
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
        dev.dead4w.deepspace.sable.FastShips.clear();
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
