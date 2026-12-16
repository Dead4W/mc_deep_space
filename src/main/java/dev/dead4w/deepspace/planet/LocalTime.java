package dev.dead4w.deepspace.planet;

import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.CanContinueSleepingEvent;
import net.neoforged.neoforge.event.entity.player.CanPlayerSleepEvent;
import net.neoforged.neoforge.event.entity.player.PlayerSpawnPhantomsEvent;

/**
 * Time of day by place (PLAN.md 6.3, {@link Sun}) on the server side: beds work at any hour and never skip time (see
 * {@code ServerLevelSleepMixin}); phantoms come only where it is night.
 */
@EventBusSubscriber(modid = DeepSpace.MOD_ID)
public final class LocalTime {
    private LocalTime() {}

    private static MinecraftServer sleepingServer;

    /** The planets share one clock, including players on opposite sides of a planet or in different levels. */
    @SubscribeEvent
    static void updateClock(ServerTickEvent.Pre e) {
        MinecraftServer server = e.getServer();
        boolean sleeping = false;
        for (var player : server.getPlayerList().getPlayers()) {
            if (player.isSpectator()) continue;
            sleeping = player.isSleeping();
            if (!sleeping) break;
        }
        if (sleeping == (sleepingServer == server)) return;
        sleepingServer = sleeping ? server : null;
        server.forceTimeSynchronization();
    }

    @SubscribeEvent
    static void stopped(ServerStoppedEvent e) {
        if (sleepingServer == e.getServer()) sleepingServer = null;
    }

    public static float dayRate(MinecraftServer server, float normal) {
        // NeoForge uses a negative sentinel for vanilla's one daylight tick per server tick.
        return sleepingServer == server ? 10f * (normal < 0 ? 1f : normal) : normal;
    }

    @SubscribeEvent
    static void canSleep(CanPlayerSleepEvent e) {
        if (e.getProblem() == Player.BedSleepingProblem.NOT_POSSIBLE_NOW) e.setProblem(null);
    }

    @SubscribeEvent
    static void keepSleeping(CanContinueSleepingEvent e) {
        if (e.getProblem() == Player.BedSleepingProblem.NOT_POSSIBLE_NOW) e.setContinueSleeping(true);
    }

    @SubscribeEvent
    static void phantoms(PlayerSpawnPhantomsEvent e) {
        var level = e.getEntity().level();
        if (Planet.of(level.dimension()) == null) return;
        if (Sun.skyDarken(level, e.getEntity().getX(), e.getEntity().getZ()) < 5)
            e.setResult(PlayerSpawnPhantomsEvent.Result.DENY);
    }
}
