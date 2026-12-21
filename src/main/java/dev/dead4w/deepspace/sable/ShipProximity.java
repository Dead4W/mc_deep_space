package dev.dead4w.deepspace.sable;

import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.planet.Space;
import dev.dead4w.deepspace.network.ShipVelocityPayload;
import dev.dead4w.deepspace.network.ShipRenamedPayload;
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
    // At 1800 blocks/s a client stall of a fifth of a second exceeds Sable's 320-block range.
    // Give movement packets time to catch up before dropping physics or network tracking:
    // a ship that loses its chunk tickets stops dead in space, and the player flies on.
    private static final int GRACE_TICKS = 100;
    private static final Map<ServerPlayer, ShipProximity> LAST = new WeakHashMap<>();
    private final Vector3dc position;
    private final ServerSubLevel body;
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

    private ShipProximity(Vector3dc position, ServerSubLevel body, int tick) {
        this.position = position;
        this.body = body;
        lastNear = tick;
    }

    // The body's own velocity: the client's fallback before snapshots arrive, and its measure
    // of how fast the ship is braking, which rounded snapshot poses show only in steps.
    private static void sendVelocity(ServerPlayer player, ServerSubLevel body) {
        player.connection.send(new ShipVelocityPayload(body.getUniqueId(), ShipExit.velocity(body, player.position())));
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
            if (!player.isPassenger() && ship instanceof ServerSubLevel body) sendVelocity(player, body);
            if (recent == null || recent.position != pos)
                LAST.put(player, new ShipProximity(pos, ship instanceof ServerSubLevel body ? body : null, player.tickCount));
            else recent.lastNear = player.tickCount;
        } else if (recent != null) {
            double range = SableConfig.SUB_LEVEL_TRACKING_RANGE.getAsDouble();
            boolean here = recent.body == null || recent.body.getLevel() == player.level();
            if (!here) {
                // The ship crossed into the next level first; the player follows within moments.
                if (player.tickCount - recent.lastNear > GRACE_TICKS) LAST.remove(player);
                return;
            }
            if (recent.position.distanceSquared(player.getX(), player.getY(), player.getZ()) < range * range) {
                recent.lastNear = player.tickCount;
            } else if (player.tickCount - recent.lastNear > GRACE_TICKS) {
                LAST.remove(player);
                return;
            }
            // The suit's dampeners hold the player to the ship they flew off.
            if (recent.body != null && !recent.body.isRemoved()) sendVelocity(player, recent.body);
        }
    }

    /**
     * A ship crossed into another level as a new sub-level. Whoever flew off the old one keeps it: tickets and
     * tracking (the player crosses a few ticks later), and the suit's velocity reference.
     */
    public static void moved(ServerSubLevel from, ServerSubLevel to, net.minecraft.core.BlockPos shift) {
        for (var e : LAST.entrySet()) {
            if (e.getValue().body != from) continue;
            ServerPlayer player = e.getKey();
            e.setValue(new ShipProximity(to.logicalPose().position(), to, player.tickCount));
            player.connection.send(new ShipRenamedPayload(from.getUniqueId(), to.getUniqueId(), shift));
            DeepSpace.LOG.info("{} keeps ship {} as {} in {}", player.getName().getString(), from.getUniqueId(),
                    to.getUniqueId(), to.getLevel().dimension().location());
        }
    }

    /** A player who flew off this ship within the grace period, wherever they are now; else null. */
    public static ServerPlayer keeper(ServerSubLevel ship) {
        for (var e : LAST.entrySet()) {
            var recent = e.getValue();
            if (recent.body == ship && e.getKey().tickCount - recent.lastNear <= GRACE_TICKS) return e.getKey();
        }
        return null;
    }

    // Both Sable checks pass the same live pose vector, even when the player is no longer aboard.
    public static boolean nearby(ServerPlayer player, Vector3dc position) {
        var recent = LAST.get(player);
        return recent != null && recent.position == position;
    }
}
