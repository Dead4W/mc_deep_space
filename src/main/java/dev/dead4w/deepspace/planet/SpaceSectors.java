package dev.dead4w.deepspace.planet;

import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.mixin.MinecraftServerAccessor;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.progress.ChunkProgressListener;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.border.BorderChangeListener;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.storage.DerivedLevelData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import org.jetbrains.annotations.Nullable;

/**
 * Makes the space sectors ({@link Space}, the sun's and each body's) as levels while the server runs: a sector exists from the first time
 * anything goes there, and from then on at every start (its folder is there), so a player who logged out in it
 * comes back in it. Each is a copy of the sun's sector {@link Space#SUN} (a data pack dimension): the same
 * generator (empty), the same dimension type. Sectors are not unloaded until the server stops; an empty one costs
 * little (no chunks are kept, none is saved: {@link SpaceChunks}).
 */
@EventBusSubscriber(modid = DeepSpace.MOD_ID)
public final class SpaceSectors {
    private SpaceSectors() {}

    private static final Pattern NAME = Pattern.compile("space_(?:[a-z]+_)?-?\\d+_-?\\d+");

    /** The level of sector {@code key}, made now if there is none yet. */
    public static ServerLevel level(MinecraftServer server, ResourceKey<Level> key) {
        ServerLevel l = server.getLevel(key);
        return l != null ? l : make(server, key);
    }

    public static ServerLevel level(MinecraftServer server, int ix, int iz) {
        return level(server, Space.key(ix, iz));
    }

    @SuppressWarnings("deprecation")
    private static synchronized ServerLevel make(MinecraftServer server, ResourceKey<Level> key) {
        ServerLevel have = server.getLevel(key);
        if (have != null) return have;
        boolean interior = Interior.index(key) > 0;
        if (!interior && !Space.is(key)) throw new IllegalArgumentException("not a space sector: " + key.location());
        ServerLevel overworld = server.overworld();
        var source = interior ? Interior.key(1) : Space.SUN;
        LevelStem template = server.registryAccess().registryOrThrow(Registries.LEVEL_STEM)
                .get(ResourceKey.create(Registries.LEVEL_STEM, source.location()));
        if (template == null) throw new IllegalStateException("data pack dimension " + source.location() + " is missing");
        var acc = (MinecraftServerAccessor) server;
        var storage = acc.deep_space$storage();
        try {
            Files.createDirectories(storage.getDimensionPath(key)); // so it is made again at the next start
        } catch (IOException e) {
            DeepSpace.LOG.warn("Could not make the folder of {}", key.location(), e);
        }
        var data = server.getWorldData();
        ServerLevel level = new ServerLevel(server, acc.deep_space$executor(), storage,
                new DerivedLevelData(data, data.overworldData()), key, template, QUIET, false,
                BiomeManager.obfuscateSeed(data.worldGenOptions().seed()), java.util.List.of(), false,
                overworld.getRandomSequences());
        overworld.getWorldBorder().addListener(new BorderChangeListener.DelegateBorderChangeListener(level.getWorldBorder()));
        server.forgeGetWorldMap().put(key, level);
        server.markWorldsDirty();
        NeoForge.EVENT_BUS.post(new LevelEvent.Load(level));
        DeepSpace.LOG.info("Dimension {} made", key.location());
        return level;
    }

    /** Every sector that has been made before (it has a folder) is made again before anyone joins. */
    @SubscribeEvent
    static void starting(ServerStartingEvent e) {
        MinecraftServer server = e.getServer();
        Path dir = ((MinecraftServerAccessor) server).deep_space$storage().getDimensionPath(Space.SUN).getParent();
        if (!Files.isDirectory(dir)) return;
        try (var list = Files.list(dir)) {
            list.map(p -> p.getFileName().toString()).filter(n -> NAME.matcher(n).matches() || n.startsWith("generic_earth_"))
                    .map(n -> ResourceKey.create(Registries.DIMENSION, DeepSpace.id(n)))
                    .filter(k -> Space.is(k) || Interior.index(k) > 0)
                    .forEach(k -> level(server, k));
        } catch (IOException ex) {
            DeepSpace.LOG.warn("Could not list the space sectors", ex);
        }
    }

    private static final ChunkProgressListener QUIET = new ChunkProgressListener() {
        @Override
        public void updateSpawnPos(ChunkPos center) {}

        @Override
        public void onStatusChange(ChunkPos chunkPos, @Nullable ChunkStatus chunkStatus) {}

        @Override
        public void start() {}

        @Override
        public void stop() {}
    };
}
