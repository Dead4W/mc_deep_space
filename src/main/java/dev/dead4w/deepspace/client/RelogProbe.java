package dev.dead4w.deepspace.client;

import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.sable.RelogTest;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

/**
 * The client of {@link RelogTest}: connects again a few seconds after each disconnect, respawns when dead, and
 * stalls for {@link #STALL_MS} while held aboard (before confirming) and again soon after, as a slow machine or
 * connection does. Closes the game once a connection attempt fails (the test server stopped).
 */
@EventBusSubscriber(modid = DeepSpace.MOD_ID, value = Dist.CLIENT)
public final class RelogProbe {
    private RelogProbe() {}

    private static final int RECONNECT_TICKS = 60;
    private static final long STALL_MS = 3000;
    private static int reconnectIn = -1, respawnIn = -1, sinceLogin = -1;
    private static boolean joinedSinceAttempt = true, stalledHeld;

    @SubscribeEvent
    static void screen(ScreenEvent.Opening e) {
        if (!RelogTest.enabled()) return;
        if (e.getNewScreen() instanceof DisconnectedScreen) {
            if (!joinedSinceAttempt) {
                DeepSpace.LOG.info("[relog test] client: cannot connect any more, closing");
                Minecraft.getInstance().stop();
                return;
            }
            reconnectIn = RECONNECT_TICKS;
        } else if (e.getNewScreen() instanceof DeathScreen) {
            respawnIn = 20;
            stalledHeld = false;
            sinceLogin = 0;
        }
    }

    @SubscribeEvent
    static void loggedIn(ClientPlayerNetworkEvent.LoggingIn e) {
        if (!RelogTest.enabled()) return;
        joinedSinceAttempt = true;
        sinceLogin = 0;
        stalledHeld = false;
    }

    @SubscribeEvent
    static void tick(ClientTickEvent.Post e) {
        if (!RelogTest.enabled()) return;
        var mc = Minecraft.getInstance();
        if (reconnectIn > 0 && --reconnectIn == 0) {
            DeepSpace.LOG.info("[relog test] client: connecting again");
            joinedSinceAttempt = false;
            ConnectScreen.startConnecting(new TitleScreen(), mc, ServerAddress.parseString("localhost"),
                    new ServerData("relog test", "localhost", ServerData.Type.OTHER), false, null);
        }
        if (respawnIn > 0 && --respawnIn == 0 && mc.player != null) {
            DeepSpace.LOG.info("[relog test] client: respawning");
            mc.player.respawn();
            mc.setScreen(null);
        }
        if (mc.player != null && sinceLogin >= 0 && ++sinceLogin == 40) stall("aboard");
    }

    /** While held aboard, before this client has placed the player and confirmed: the server must hold on. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    static void stallHeld(ClientTickEvent.Pre e) {
        if (!RelogTest.enabled() || stalledHeld || !ShipBoardingClient.holding()) return;
        stalledHeld = true;
        stall("held");
    }

    private static void stall(String when) {
        DeepSpace.LOG.info("[relog test] client: stalling {} ms ({})", STALL_MS, when);
        try {
            Thread.sleep(STALL_MS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }
}
