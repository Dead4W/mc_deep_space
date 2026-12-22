package dev.dead4w.deepspace.sable;

import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.network.ShipBoardPayload;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.mixinterface.entity.entity_sublevel_collision.EntityMovementExtension;
import dev.ryanhcode.sable.mixinterface.entity.entity_sublevel_collision.LivingEntityMovementExtension;
import dev.ryanhcode.sable.mixinterface.player_freezing.PlayerFreezeExtension;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Puts a player back aboard the ship they logged out or set their spawn on, with the server in charge throughout.
 * <p>
 * Sable holds such a player ("freezes" them) until the ship has loaded, then puts them on its deck: on the server at
 * the ship's pose of now, on the client at the first pose it receives, which a ship in flight has long left, and
 * after 160 ticks it gives up on both sides. A slow client, a slow connection or a ship crossing into another level
 * meanwhile left the player behind, and their next position packet took them off the ship on the server as well.
 * <p>
 * Here the server takes the hold over: until the client confirms ({@code ShipBoardAckPayload}) that it stands at the
 * point given in plot coordinates ({@link ShipBoardPayload}), the server keeps the player at that point of the
 * ship, wherever it flies, into whichever level it moves, and ignores the client's position packets. The client
 * holds still (no movement, no packets) until it has the ship, then places itself on it as it sees it. No timeouts:
 * the hold ends with the confirmation, or when the ship is gone.
 */
@EventBusSubscriber(modid = DeepSpace.MOD_ID)
public final class ShipBoarding {
    private ShipBoarding() {}

    /** The ship (in {@code level}) and point the player is held at; {@code hold} the place to wait at until it loads. */
    private record Boarding(UUID ship, ResourceKey<Level> level, Vec3 point, Vec3 hold, int seq) {}

    private static final Map<UUID, Boarding> BOARDING = new ConcurrentHashMap<>();
    /** Ticks the chunk at the hold has been loaded without the ship turning up. */
    private static final Map<UUID, Integer> MISSING = new ConcurrentHashMap<>();
    private static int seq;
    /** The hold is announced again this often: a client that changed levels meanwhile starts over. */
    private static final int RESEND = 40;
    /** A ship that has not come with its chunk this long after it loaded is not coming (it was removed). */
    private static final int GONE = 100;

    /** Read from the network thread: position packets of a held player are dropped. */
    public static boolean boarding(ServerPlayer player) {
        return BOARDING.containsKey(player.getUUID());
    }

    @SubscribeEvent
    static void tick(ServerTickEvent.Pre event) {
        int now = event.getServer().getTickCount();
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            var frozen = (PlayerFreezeExtension) player;
            UUID ship = frozen.sable$getFrozenToSubLevel();
            var anchor = frozen.sable$getFrozenToSubLevelAnchor();
            if (ship != null && anchor != null) {
                // Logged in or respawned aboard: Sable's hold ends here, before its own placement this tick.
                frozen.sable$freezeTo(null, null);
                start(player, ship, player.level().dimension(), new Vec3(anchor.x(), anchor.y(), anchor.z()), player.position());
            }
            Boarding b = BOARDING.get(player.getUUID());
            if (b != null) hold(player, b, now);
        }
    }

    private static void start(ServerPlayer player, UUID ship, ResourceKey<Level> level, Vec3 point, Vec3 hold) {
        var b = new Boarding(ship, level, point, hold, ++seq);
        BOARDING.put(player.getUUID(), b);
        MISSING.remove(player.getUUID());
        player.connection.send(new ShipBoardPayload(b.seq(), ship, point));
        DeepSpace.LOG.info("Holding {} aboard ship {} in {} at {} until the client confirms ({})",
                player.getName().getString(), ship, level.location(), point, b.seq());
    }

    private static void hold(ServerPlayer player, Boarding b, int now) {
        if (player.isRemoved() || player.isDeadOrDying() || player.isPassenger() || player.isSpectator()
                || player.level().dimension() != b.level()) {
            cancel(player, "left the level or the hold");
            return;
        }
        var container = SubLevelContainer.getContainer(player.level());
        if (container == null) {
            cancel(player, "no ships here");
            return;
        }
        if (!(container.getSubLevel(b.ship()) instanceof ServerSubLevel ship) || ship.isRemoved()) {
            player.setPos(b.hold());
            player.setDeltaMovement(Vec3.ZERO);
            boolean held = container instanceof ServerSubLevelContainer server
                    && server.getHoldingChunkMap().getHoldingSubLevel(b.ship()) != null;
            if (held || !player.serverLevel().hasChunkAt(BlockPos.containing(b.hold()))) {
                MISSING.remove(player.getUUID());
            } else if (MISSING.merge(player.getUUID(), 1, Integer::sum) > GONE) {
                cancel(player, "the ship is gone");
            }
            return;
        }
        MISSING.remove(player.getUUID());
        player.setPos(ship.logicalPose().transformPosition(b.point()));
        player.setDeltaMovement(Vec3.ZERO);
        ((EntityMovementExtension) player).sable$setTrackingSubLevel(ship);
        ((LivingEntityMovementExtension) player).sable$getInheritedVelocity().zero();
        if ((now + b.seq()) % RESEND == 0) player.connection.send(new ShipBoardPayload(b.seq(), b.ship(), b.point()));
    }

    private static void cancel(ServerPlayer player, String why) {
        Boarding b = BOARDING.remove(player.getUUID());
        MISSING.remove(player.getUUID());
        if (b == null) return;
        if (!player.isRemoved()) player.connection.send(new ShipBoardPayload(++seq, null, Vec3.ZERO));
        DeepSpace.LOG.info("Released {} from ship {}: {}", player.getName().getString(), b.ship(), why);
    }

    /** {@code ShipBoardAckPayload}: the client stands on the ship; from now on its own packets place it. */
    public static void confirmed(ServerPlayer player, int seq) {
        Boarding b = BOARDING.get(player.getUUID());
        if (b == null || b.seq() != seq) return;
        BOARDING.remove(player.getUUID());
        MISSING.remove(player.getUUID());
        DeepSpace.LOG.info("{} confirmed standing aboard ship {} ({})", player.getName().getString(), b.ship(), seq);
    }

    /** The ship a held player is on moved into another level ({@link SableTransfer}): hold them there. */
    public static void moved(ServerPlayer player, ServerSubLevel dst, Vec3 point) {
        if (!boarding(player)) return;
        start(player, dst.getUniqueId(), dst.getLevel().dimension(), point, player.position());
    }

    @SubscribeEvent
    static void died(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) cancel(player, "died");
    }

    @SubscribeEvent
    static void respawned(PlayerEvent.PlayerRespawnEvent event) {
        // The new player is held anew if they respawn aboard (Sable's respawn freeze, picked up next tick).
        BOARDING.remove(event.getEntity().getUUID());
        MISSING.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    static void loggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        BOARDING.remove(event.getEntity().getUUID());
        MISSING.remove(event.getEntity().getUUID());
    }
}
