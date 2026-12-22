package dev.dead4w.deepspace.client;

import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.network.ShipBoardAckPayload;
import dev.dead4w.deepspace.network.ShipBoardPayload;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.mixinterface.player_freezing.PlayerFreezeExtension;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The client's side of {@code ShipBoarding}: held aboard by the server, the player stays put (no movement, no
 * position packets: {@code SpacePlayerTickMixin}) for as long as the ship takes to arrive, through a slow login,
 * a slow connection or a move into another level; then stands at the given point of the ship as this client sees
 * it, and says so. Sable's own hold, which places the player on the ship's first pose, is taken over.
 */
@EventBusSubscriber(modid = DeepSpace.MOD_ID, value = Dist.CLIENT)
public final class ShipBoardingClient {
    private ShipBoardingClient() {}

    private static ShipBoardPayload held;
    private static int confirmed = -1;

    public static boolean holding() {
        return held != null;
    }

    public static void receive(ShipBoardPayload payload) {
        if (payload.ship() == null) {
            if (held != null) DeepSpace.LOG.info("Released from ship {}", held.ship());
            held = null;
            return;
        }
        // The server repeats the hold until confirmed; an older one is over.
        if (payload.seq() <= confirmed || held != null && payload.seq() < held.seq()) return;
        if (held == null || held.seq() != payload.seq())
            DeepSpace.LOG.info("Held aboard ship {} at {} ({})", payload.ship(), payload.point(), payload.seq());
        held = payload;
    }

    @SubscribeEvent
    static void tick(ClientTickEvent.Pre event) {
        var player = Minecraft.getInstance().player;
        if (held == null || player == null) return;
        var frozen = (PlayerFreezeExtension) player;
        if (frozen.sable$getFrozenToSubLevel() != null) frozen.sable$freezeTo(null, null);
        player.setDeltaMovement(Vec3.ZERO);
        var container = SubLevelContainer.getContainer(player.level());
        if (container == null || !(container.getSubLevel(held.ship()) instanceof ClientSubLevel ship)
                || ship.isRemoved() || !ship.isFinalized() || ship.getPlot().getBoundingBox() == null) return;
        ShipFrame.board(player, ship, held.point());
        PacketDistributor.sendToServer(new ShipBoardAckPayload(held.seq()));
        DeepSpace.LOG.info("Standing aboard ship {} ({})", held.ship(), held.seq());
        confirmed = held.seq();
        held = null;
    }

    @SubscribeEvent
    static void loggedOut(ClientPlayerNetworkEvent.LoggingOut event) {
        held = null;
        confirmed = -1;
    }
}
