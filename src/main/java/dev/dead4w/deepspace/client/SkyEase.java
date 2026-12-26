package dev.dead4w.deepspace.client;

import dev.dead4w.deepspace.planet.Planet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3d;

/**
 * Over a pole one comes out up to a strip beside the true place ({@link Planet#STRIP}), where the sky stands a few
 * degrees round. It is seen as before the crossing, and turns to its place over some seconds.
 */
final class SkyEase {
    private SkyEase() {}

    private static final double SECONDS = 8;
    private static @Nullable ClientLevel level;
    private static Vec3 last = Vec3.ZERO;
    /** Blocks to add to x, at the crossing. */
    private static double off;
    private static long since;

    /** The space directions of the axes at {@code cam}, as the sky is drawn from there. */
    static Matrix3d frame(ClientLevel here, Planet home, Vec3 cam) {
        var eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        if (here != level) {
            level = here;
            off = 0;
            Clouds.stay();
        } else if (!eye.equals(last)) {
            var by = SeamAfterimage.across(here, last, eye);
            if (by != null && by.pole()) {
                off = home.wrapX(last.x + home.halfC() + left() - (by.dx() - last.x));
                since = System.nanoTime();
                Clouds.turned(home, by);
            }
        }
        last = eye;
        return home.frame(cam.x + left(), cam.z);
    }

    static double left() {
        if (off == 0) return 0;
        double t = (System.nanoTime() - since) / (SECONDS * 1e9);
        if (t < 1) return off * (1 - t * t * (3 - 2 * t));
        return off = 0;
    }
}
