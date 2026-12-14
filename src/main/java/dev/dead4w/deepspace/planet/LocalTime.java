package dev.dead4w.deepspace.planet;

import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.world.entity.player.Player;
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
