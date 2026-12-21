package dev.dead4w.deepspace.client;

import dev.dead4w.deepspace.planet.Planet;
import net.minecraft.client.Minecraft;

/**
 * High over a planet the ground is far below: vanilla's far clip plane (4 × the render distance) and DH's ((its
 * distance + 512) · √2) only reckon with how far it reaches sideways, so from some thousands of blocks up the chunks,
 * the clouds and DH's ground are cut away. On a planet both reach as far as the farthest ground they draw: that
 * distance seen from the camera's height.
 */
public final class HighView {
    private HighView() {}

    /**
     * DH's near clip high up ({@code -1}: none), which is also the distance its LODs dither in from (out to 1.5 ×
     * it, see its terrain shader): DH puts it 1 000 blocks over the world's top below the camera, so from some
     * thousands of blocks up the ground itself lies in that fade and goes see-through. On a planet: half the
     * height over the highest ground, so the fade ends above it.
     */
    public static float near(float near) {
        if (near < 0) return near;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || Planet.of(mc.level.dimension()) == null) return near;
        double over = mc.gameRenderer.getMainCamera().getPosition().y - mc.level.getMaxBuildHeight();
        return (float) Math.max(16, Math.min(near, over * 0.5));
    }

    /** {@code far} (a far clip distance, blocks), made to reach down to the ground drawn within it from here. */
    public static float far(float far) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return far;
        // In space ships are drawn out to the ship range (fog is off there)
        if (dev.dead4w.deepspace.planet.Space.is(mc.level.dimension()))
            return (float) Math.max(far, dev.dead4w.deepspace.DeepSpaceConfig.shipRange() * 1.05);
        Planet p = Planet.of(mc.level.dimension());
        if (p == null) return far;
        double alt = mc.gameRenderer.getMainCamera().getPosition().y - p.seaLevel() + 64; // and the deepest ground
        if (alt <= 0) return far;
        return (float) Math.max(far, Math.sqrt(alt * alt + (double) far * far) * 1.05);
    }
}
