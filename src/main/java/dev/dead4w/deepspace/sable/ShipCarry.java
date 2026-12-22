package dev.dead4w.deepspace.sable;

import dev.dead4w.deepspace.DeepSpace;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.JOMLConversion;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * Sable carries a player with the ship they stand on in the player's tick, so the server keeps them aboard while
 * their client sends nothing (a stall, a slow connection). But Minecraft ticks a player only in chunks that tick
 * entities, and in space a fast player's chunk tickets do not follow them ({@code FastFlightChunksMixin}): within a
 * few ticks of silence the ship has left those chunks, the player is no longer ticked and stays behind in empty
 * space. A player not ticked this tick is carried here, as Sable would have.
 */
@EventBusSubscriber(modid = DeepSpace.MOD_ID)
public final class ShipCarry {
    private ShipCarry() {}

    /** Per player: the server tick in which Minecraft last ticked them. */
    private static final Map<ServerPlayer, Integer> TICKED = new WeakHashMap<>();

    /** Called at the start of {@code ServerPlayer.tick} ({@code mixin.sable.ShipCarryTickMixin}). */
    public static void ticked(ServerPlayer player) {
        TICKED.put(player, player.server.getTickCount());
    }

    @SubscribeEvent
    static void carry(ServerTickEvent.Post event) {
        int now = event.getServer().getTickCount();
        for (ServerPlayer player : event.getServer().getPlayerList().getPlayers()) {
            Integer ticked = TICKED.get(player);
            if (ticked != null && ticked == now) continue;
            if (player.isRemoved() || player.isPassenger() || player.isSpectator() || ShipBoarding.boarding(player)) continue;
            var ship = Sable.HELPER.getTrackingSubLevel(player);
            if (ship == null || ship.isRemoved() || ship.getLevel() != player.level()) continue;
            var at = JOMLConversion.toJOML(player.position());
            var carried = ship.logicalPose().transformPosition(ship.lastPose().transformPositionInverse(at));
            player.setPos(new Vec3(carried.x, carried.y, carried.z));
        }
    }
}
