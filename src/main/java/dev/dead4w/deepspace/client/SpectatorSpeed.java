package dev.dead4w.deepspace.client;

import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * The flying speed chosen with the scroll wheel ({@code SpectatorSpeedMixin}) is the client's alone: the server
 * never hears of it, and every move into another level (a new client player, the server's abilities sent again)
 * would put it back to vanilla's. It is kept here and put back.
 */
@EventBusSubscriber(modid = DeepSpace.MOD_ID, value = Dist.CLIENT)
public final class SpectatorSpeed {
    private SpectatorSpeed() {}

    /** The speed chosen, or negative: none (vanilla's, or the server's). */
    private static float chosen = -1;

    public static void chose(float speed) {
        chosen = speed;
    }

    @SubscribeEvent
    static void tick(ClientTickEvent.Post e) {
        var p = Minecraft.getInstance().player;
        if (p == null || chosen < 0 || !p.isSpectator()) return;
        if (p.getAbilities().getFlyingSpeed() != chosen) p.getAbilities().setFlyingSpeed(chosen);
    }

    @SubscribeEvent
    static void loggedOut(ClientPlayerNetworkEvent.LoggingOut e) {
        chosen = -1;
    }
}
