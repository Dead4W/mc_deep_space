package dev.dead4w.deepspace.client;

import dev.dead4w.deepspace.dh.DhFrame;
import net.minecraft.client.Minecraft;

/** {@link DhFrame} kept up with the player, on the client thread, whenever DH asks where the player is. */
public final class DhFrameClient {
    private DhFrameClient() {}

    public static int offset() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isSameThread()) {
            var player = mc.player;
            DhFrame.follow(player == null ? null : player.level().dimension(), player == null ? 0 : player.getX());
        }
        return DhFrame.offset();
    }
}
