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
        double y = mc.gameRenderer.getMainCamera().getPosition().y;
        float ground = (float) Math.max(16, Math.min(near, (y - mc.level.getMaxBuildHeight()) * 0.5));
        double gone = handover(y);
        if (gone <= 0) return ground;
        // Nothing nearer than this is drawn: past every LOD. DH's outermost ones reach well over its radius.
        double all = Math.hypot(y + 64, DhCurvature.radius() * 2 + 2048);
        return (float) (ground + (Math.max(ground, all) - ground) * gone);
    }

    /**
     * How far DH's ground has given way to the planet's mesh at this height (0 to 1). DH has nothing to draw in the
     * orbital level, so its ground dithers out on the way up to it, and the crossing changes nothing in sight.
     */
    public static double handover(double y) {
        double t = Math.clamp((y - (Planet.ORBIT_Y - 1000)) / 850, 0.0, 1.0);
        return t * t * (3 - 2 * t);
    }

    /**
     * How far the planet's mesh is laid out as its flat map (1), as the chunks and DH's ground are, and not as the
     * globe (0). The two agree only on the equator of a map twice as wide as high, so it is the map wherever chunks
     * or DH are drawn, and turns into the globe on the way up to space.
     */
    public static double flat(Planet p, double y) {
        double top = p.spaceY() * Planet.ENTRY_DOWN;
        double t = Math.clamp((y - Planet.ORBIT_Y) / (top - Planet.ORBIT_Y), 0.0, 1.0);
        return 1 - t * t * (3 - 2 * t);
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
