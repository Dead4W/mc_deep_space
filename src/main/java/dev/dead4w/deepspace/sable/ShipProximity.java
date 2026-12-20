package dev.dead4w.deepspace.sable;

import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.planet.Space;
import dev.dead4w.deepspace.network.ShipVelocityPayload;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.SableConfig;
import org.joml.Vector3dc;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** Keep the last ship simulated within network range without carrying the departing player. */
@EventBusSubscriber(modid = DeepSpace.MOD_ID)
public final class ShipProximity {
    // At 1300 blocks/s a short client stall exceeds Sable's 320-block range.
    // Give movement packets time to catch up before dropping physics or network tracking.
    private static final int GRACE_TICKS = 12;
    private static final Map<ServerPlayer, ShipProximity> LAST = new WeakHashMap<>();
    private final Vector3dc position;
    private int lastNear;
    private int nextResync;

    public static void resync(ServerPlayer player, UUID id) {
        var recent = LAST.get(player);
        if (recent == null || player.tickCount < recent.nextResync || !Space.is(player.level())) return;
        var container = SubLevelContainer.getContainer(player.level());
        if (container == null || !(container.getSubLevel(id) instanceof ServerSubLevel ship)
                || ship.isRemoved() || recent.position != ship.logicalPose().position()) return;
        // Sable will recheck range and send the full plot on its next tracking tick.
        if (ship.getTrackingPlayers().remove(player.getUUID())) {
            recent.nextResync = player.tickCount + 60;
            DeepSpace.LOG.info("Resyncing missing ship {} for {}", id, player.getUUID());
        }
    }

    private ShipProximity(Vector3dc position, int tick) {
        this.position = position;
        lastNear = tick;
    }

    @SubscribeEvent
    static void remember(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!Space.is(player.level()) || player.isSpectator()) {
            LAST.remove(player);
            return;
        }
        var ship = player.isPassenger()
                ? Sable.HELPER.getContaining(player.level(), player.getRootVehicle().blockPosition())
                : Sable.HELPER.getTrackingSubLevel(player);
        var recent = LAST.get(player);
        if (ship != null && !ship.isRemoved()) {
            var pos = ship.logicalPose().position();
            if (!player.isPassenger() && ship instanceof ServerSubLevel body) {
                player.connection.send(new ShipVelocityPayload(body.getUniqueId(), ShipExit.velocity(body, player.position())));
            }
            if (recent == null || recent.position != pos) LAST.put(player, new ShipProximity(pos, player.tickCount));
            else recent.lastNear = player.tickCount;
        } else if (recent != null) {
            double range = SableConfig.SUB_LEVEL_TRACKING_RANGE.getAsDouble();
            if (recent.position.distanceSquared(player.getX(), player.getY(), player.getZ()) < range * range) {
                recent.lastNear = player.tickCount;
            } else if (player.tickCount - recent.lastNear > GRACE_TICKS) {
                LAST.remove(player);
            }
        }
    }

    // Both Sable checks pass the same live pose vector, even when the player is no longer aboard.
    public static boolean nearby(ServerPlayer player, Vector3dc position) {
        var recent = LAST.get(player);
        return recent != null && recent.position == position;
    }
}
