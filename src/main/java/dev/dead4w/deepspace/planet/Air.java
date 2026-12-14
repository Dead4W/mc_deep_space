package dev.dead4w.deepspace.planet;

import net.minecraft.world.level.Level;

/**
 * Air by height on planets: e^(-(y - sea) / 400) of the sea-level atmosphere, at most 1.3, fading out over the last
 * 300 blocks below {@link Planet#spaceY}. The same curve is given to Sable ({@code dimension_physics}), so ships,
 * propellers and balloons all feel the same air.
 */
public final class Air {
    private Air() {}

    /** Share of the sea-level atmosphere left at height {@code y} of {@code level} (1 off planets). */
    public static double thinning(Level level, double y) {
        Planet p = Planet.of(level.dimension());
        return p == null ? 1 : thinning(p, y);
    }

    public static double thinning(Planet p, double y) {
        double f = Math.min(1.3, Math.exp(-(y - p.seaLevel()) / 400.0));
        double fade = (p.spaceY() - y) / 300.0;
        return fade <= 0 ? 0 : f * Math.min(1, fade);
    }

    /** Air density at height {@code y}: the planet's sea-level air times {@link #thinning}; 0 in space, 1 elsewhere. */
    public static double density(Level level, double y) {
        if (Space.is(level)) return 0;
        Planet p = Planet.of(level.dimension());
        return p == null ? 1 : p.air() * thinning(p, y);
    }
}
