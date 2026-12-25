package dev.dead4w.deepspace;

import dev.dead4w.deepspace.network.PlayerTiltPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Quaternionf;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Server side of the free flight orientation: passes each player's on to those who see them. */
@EventBusSubscriber(modid = DeepSpace.MOD_ID)
public final class PlayerTilts {
    private static final Map<UUID, Quaternionf> TILTS = new HashMap<>();

    private PlayerTilts() {}

    public static void receive(ServerPlayer p, PlayerTiltPayload in) {
        Quaternionf view = new Quaternionf(in.view());
        float l = view.lengthSquared();
        if (!Float.isFinite(l) || l < 1e-4f) return;
        view.normalize();
        if (in.on()) TILTS.put(p.getUUID(), view);
        else TILTS.remove(p.getUUID());
        PacketDistributor.sendToPlayersTrackingEntity(p, new PlayerTiltPayload(p.getId(), in.on(), view));
    }

    @SubscribeEvent
    static void tracked(PlayerEvent.StartTracking e) {
        if (!(e.getTarget() instanceof ServerPlayer seen) || !(e.getEntity() instanceof ServerPlayer viewer)) return;
        Quaternionf view = TILTS.get(seen.getUUID());
        if (view != null) PacketDistributor.sendToPlayer(viewer, new PlayerTiltPayload(seen.getId(), true, view));
    }

    @SubscribeEvent
    static void left(PlayerEvent.PlayerLoggedOutEvent e) {
        TILTS.remove(e.getEntity().getUUID());
    }
}
