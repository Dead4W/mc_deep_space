package dev.dead4w.deepspace.planet;

import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import org.joml.Matrix3d;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * The sun (PLAN.md 6.3): a real body at the origin of global space (sector 0_0 of its space), of the real radius at
 * the system's scale. Planets go round it and turn under it ({@link Planet#spin}), so the time of day depends on
 * longitude (east is ahead), the sun stands low near the poles and climbs and sinks with the seasons, and the sky
 * seen from the ground matches space. At map x = 0 of the Overworld mean local time is vanilla time. The server's
 * own clock (mobs, beds) stays vanilla's.
 */
public final class Sun {
    private Sun() {}

    /** Vanilla's time of day (0 noon, 0.25 sunset, 0.5 midnight, 0.75 sunrise) from the day time, as DimensionType does. */
    public static double vanillaTimeOfDay(double dayTime) {
        double d = Mth.frac(dayTime / 24000.0 - 0.25);
        double e = 0.5 - Math.cos(d * Math.PI) / 2.0;
        return (d * 2.0 + e) / 3.0;
    }

    /** Radius in blocks (695 700 km at {@link Planet#PER_KM}: ≈ 18.2 million). Its centre is global (0, 0, 0). */
    public static final double RADIUS = 695_700 * Planet.PER_KM;
    /** Surface gravity, blocks/s² (28 g as the real one); falls off as the planets' ({@link SpaceGravity}). */
    public static final double GRAVITY = 28 * SpaceGravity.G0;

    /** Unit direction to the sun from a global space position. */
    public static Vector3d dirFrom(Vector3dc global) {
        Vector3d d = new Vector3d(global).negate();
        double l = d.length();
        return l < 1 ? new Vector3d(0, 1, 0) : d.div(l);
    }

    /** Angular radius of the sun seen from a global position, radians. */
    public static double angularRadius(Vector3dc global) {
        double d = global.length();
        return d <= RADIUS ? Math.PI / 2 : Math.asin(RADIUS / d);
    }

    /**
     * Share of the sun's disc seen from a global position: less while another body stands in front of it (a solar
     * eclipse). {@code home}, the planet one stands on, is left out (below its horizon is night, not an eclipse).
     */
    public static double visible(Vector3dc eye, @org.jetbrains.annotations.Nullable Planet home) {
        double d = eye.length();
        if (d <= RADIUS) return 1;
        double rs = Math.asin(RADIUS / d), cov = 0;
        Vector3d sun = dirFrom(eye);
        for (Planet p : Planet.all()) {
            if (p == home) continue;
            Vector3d to = p.center().sub(eye);
            double dp = to.length();
            if (dp >= d || dp <= p.radius()) continue;
            double rb = Math.asin(p.radius() / dp);
            double sep = Math.atan2(new Vector3d(to).cross(sun).length(), to.dot(sun));
            cov = Math.max(cov, covered(rs, rb, sep));
        }
        return 1 - cov;
    }

    /** Share of a disc of angular radius {@code rs} hidden by one of radius {@code rb} whose centre is {@code s} away. */
    public static double covered(double rs, double rb, double s) {
        if (s >= rs + rb) return 0;
        if (s <= Math.abs(rs - rb)) return rb >= rs ? 1 : rb * rb / (rs * rs);
        double a = Math.acos(Mth.clamp((s * s + rs * rs - rb * rb) / (2 * s * rs), -1, 1));
        double b = Math.acos(Mth.clamp((s * s + rb * rb - rs * rs) / (2 * s * rb), -1, 1));
        double area = rs * rs * a + rb * rb * b
                - 0.5 * Math.sqrt(Math.max(0, (-s + rs + rb) * (s + rs - rb) * (s - rs + rb) * (s + rs + rb)));
        return Mth.clamp(area / (Math.PI * rs * rs), 0, 1);
    }

    /** The day time of a level (all dimensions share the Overworld's clock; fixed-time ones too). */
    public static double dayTime(Level level, float partialTick) {
        return level.getLevelData().getDayTime(); // the level's own clock, not a local one (LocalSky)
    }

    /** The sun in map directions (east, up, south) at column (x, z) of a planet, now. */
    public static Vector3d local(Planet p, double x, double z) {
        Matrix3d f = p.frame(x, z).transpose();
        return f.transform(dirFrom(p.center()));
    }

    /**
     * The sun's height at a world position, as sin(elevation): 1 straight above, ≤ 0 below the horizon. In space the
     * sun is always out (1); off planets, vanilla's.
     */
    public static double height(Level level, double x, double z) {
        Planet p = Planet.of(level.dimension());
        if (p != null) return local(p, x, z).y;
        if (dev.dead4w.deepspace.planet.Space.is(level.dimension())) return 1;
        return Math.cos(level.getSunAngle(1f));
    }

    /**
     * Vanilla time of day whose sun has the same height as {@code local} (and is on the same east/west side): lets
     * vanilla sky colour, light and stars follow the local sun.
     */
    public static float equivalentTimeOfDay(Vector3d local) {
        double theta = Math.acos(Mth.clamp(local.y, -1, 1));
        if (local.x > 0) theta = 2 * Math.PI - theta; // sun in the east: morning
        return (float) (theta / (2 * Math.PI));
    }

    /**
     * Vanilla's sky darkness (0 day … 11 night) for the local sun at a world position: what light-dependent things
     * (monster spawning, burning undead, phantoms) use instead of the level-wide value on planets.
     */
    public static int skyDarken(Level level, double x, double z) {
        double rain = 1.0 - level.getRainLevel(1.0F) * 5.0F / 16.0;
        double thunder = 1.0 - level.getThunderLevel(1.0F) * 5.0F / 16.0;
        double d = 0.5 + 2.0 * Mth.clamp(height(level, x, z), -0.25, 0.25);
        return (int) ((1.0 - d * rain * thunder) * 11.0);
    }

    /** Day at this place (as vanilla's {@code isDay}, but for the local sun). */
    public static boolean isDay(Level level, double x, double z) {
        if (level.dimensionType().hasFixedTime()) return false;
        return Planet.of(level.dimension()) == null ? level.isDay() : skyDarken(level, x, z) < 4;
    }
}
