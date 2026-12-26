package dev.dead4w.deepspace.client;

import dev.dead4w.deepspace.network.PoleTurnPayload;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * Over a pole the map is turned round, which a relative teleport cannot say: it only shifts, by what is right for
 * where the server had the player. The way gone since then would lead back over the pole, and the server would carry
 * the player across again and again. So the player's own place is turned, before the server is told of it.
 */
public final class PoleTurn {
    private PoleTurn() {}

    private static @Nullable PoleTurnPayload turn;

    public static void next(PoleTurnPayload payload) {
        turn = payload;
    }

    /** The player has just been shifted by (dx, dz). */
    public static void teleported(Player player, double dx, double dz, boolean relative) {
        var by = turn;
        turn = null;
        if (by == null) return;
        if (relative) {
            double x = by.sumX() + dx, z = by.sumZ() + dz;
            player.xo = x - player.xo;
            player.zo = z - player.zo;
            player.xOld = x - player.xOld;
            player.zOld = z - player.zOld;
            player.setPos(x - player.getX(), player.getY(), z - player.getZ());
        }
        player.setDeltaMovement(player.getDeltaMovement().multiply(-1, 1, -1));
    }
}
