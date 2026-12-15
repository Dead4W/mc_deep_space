package dev.dead4w.deepspace.client;

import com.seibel.distanthorizons.core.config.Config;
import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.client.Minecraft;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.Comparator;

@EventBusSubscriber(modid = DeepSpace.MOD_ID, value = Dist.CLIENT)
final class SingleplayerStartup {
    private SingleplayerStartup() {}

    // Warmup tickets expire after five seconds of play, giving the player's tickets time to take over.
    private static final TicketType<ChunkPos> WARMUP =
            TicketType.create("deep_space_spawn", Comparator.comparingLong(ChunkPos::toLong), 100);
    private static int radius;
    private static volatile float progress = -1;
    private static boolean limiting;

    @SubscribeEvent
    static void beforeLoad(ServerAboutToStartEvent event) {
        var server = event.getServer();
        radius = 0;
        progress = -1;
        if (!server.isSingleplayer() || server.getWorldData().overworldData().isInitialized()) return;
        radius = Math.min(Minecraft.getInstance().options.renderDistance().get(),
                Integer.getInteger("deep_space.spawnRadius", 12));
        if (radius > 0) progress = 0;
    }

    static float spawnProgress(float vanilla) {
        float extra = progress;
        return extra < 0 ? vanilla : vanilla * 0.25f + extra * 0.75f;
    }

    @SubscribeEvent
    static void starting(ServerStartingEvent event) {
        var server = event.getServer();
        if (!server.isSingleplayer()) return;
        if (radius > server.getGameRules().getInt(GameRules.RULE_SPAWN_CHUNK_RADIUS)) {
            var level = server.overworld();
            var chunks = level.getChunkSource();
            var center = new ChunkPos(level.getSharedSpawnPos());
            long start = System.nanoTime();
            // Start vanilla post-processing where all eight neighbours are covered. Distance one
            // prepares block ticking without enabling entity ticking or expanding the square.
            int inner = Math.min(radius - 1, Minecraft.getInstance().options.simulationDistance().get());
            for (int z = -radius; z <= radius; z++)
                for (int x = -radius; x <= radius; x++) {
                    var pos = new ChunkPos(center.x + x, center.z + z);
                    int distance = Math.max(Math.abs(x), Math.abs(z)) <= inner ? 1 : 0;
                    chunks.addRegionTicket(WARMUP, pos, distance, pos);
                }
            int total = (2 * radius + 1) * (2 * radius + 1);
            int done = 0;
            for (int z = -radius; z <= radius; z++)
                for (int x = -radius; x <= radius; x++) {
                    level.getChunk(center.x + x, center.z + z);
                    progress = 0.9f * ++done / total;
                }
            // Drain the initial region writes before DH and the client start building their caches.
            chunks.save(true);
            DeepSpace.LOG.info("Spawn generated and saved: {} chunks in {} ms", total, (System.nanoTime() - start) / 1_000_000);
        }
        progress = 1;

        // DH's shared task picker reads this limit at dispatch. Leave other mods' overrides alone.
        var threads = Config.Common.MultiThreading.numberOfThreads;
        int cap = Math.max(1, Runtime.getRuntime().availableProcessors() / 4);
        if (threads.getApiValue() == null && threads.get() > cap) {
            threads.setApiValueWithoutFiringEvents(cap, DeepSpace.MOD_ID);
            limiting = true;
            DeepSpace.LOG.info("Distant Horizons: limiting startup to {} threads", cap);
        }
    }

    @SubscribeEvent
    static void tick(ServerTickEvent.Post event) {
        if (limiting && event.getServer().getTickCount() >= 20 * 120) restoreThreads();
    }

    @SubscribeEvent
    static void stopped(ServerStoppedEvent event) {
        progress = -1;
        if (limiting) restoreThreads();
    }

    private static void restoreThreads() {
        var threads = Config.Common.MultiThreading.numberOfThreads;
        if (DeepSpace.MOD_ID.equals(threads.getApiUser())) threads.setApiValueWithoutFiringEvents(null, DeepSpace.MOD_ID);
        limiting = false;
    }
}
