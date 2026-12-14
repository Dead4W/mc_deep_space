package dev.dead4w.deepspace.planet;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import org.joml.Matrix3d;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.Collection;
import java.util.Map;

/**
 * A dimension wrapped onto a sphere (PLAN.md 6.3): x is longitude, looping every {@code circumference} blocks;
 * z is latitude, the poles at z = ±circumference/4 (north = -z). Past a pole the map continues on the other
 * side of the globe: (x, z) → (x + C/2, ∓C/2 - z).
 */
public record Planet(ResourceKey<Level> dimension, int circumference, int seaLevel, int spaceY, Vector3dc center,
                     double gravity, double air, boolean water, double day) {
    /**
     * Blocks per kilometre of the real solar system: the Overworld's radius (166 886) is the Earth's (6 371 km), so
     * 1 block ≈ 38 m, and every distance of the system is real at that scale (PLAN.md 6.3: not shrunk).
     */
    public static final double PER_KM = (1 << 20) / (2 * Math.PI) / 6371.0;
    /** 1 astronomical unit in blocks (≈ 3.92 billion). */
    public static final double AU = 149_597_871 * PER_KM;

    /**
     * The starting planet: 1 AU from the sun, at the centre of sector 3919_0; above y 1200 is space. Centres are
     * global space positions ({@link Space}): the sun at 0. Planets stand still in space and turn about their axis
     * (space +y) once in {@code day} ticks: day and night come from that ({@link Sun}).
     */
    public static final Planet OVERWORLD = new Planet(Level.OVERWORLD, 1 << 20, 63, 1200,
            new Vector3d(3_919_000_000L, 0, 0), 11, 1, true, 24000);
    /**
     * PLAN 3.2: platinum, low gravity (¼ g), vacuum. At the real distance, 384 400 km (10 070 000 blocks); its day is
     * the real 27.3 Earth days. Seen from spawn in the east-north-east, ≈ 36° up, ≈ 0.5° wide (as the real one).
     */
    public static final Planet MOON = new Planet(key("moon"), 1 << 18, 63, 700,
            new Vector3d(3_925_042_000L, 876_000, -8_005_500), 2.75, 0, false, 24000 * 27.32);
    /** PLAN 3.2: uranium, 0.9 g as in SE, thin unbreathable air. 1.524 AU from the sun; its day 1.03 Earth days. */
    public static final Planet MARS = new Planet(key("mars"), 1 << 19, 63, 1000,
            new Vector3d(4_573_000_000L, 0, 3_837_000_000L), 9.9, 0.1, false, 24000 * 1.027);
    private static final Map<ResourceKey<Level>, Planet> ALL = Map.of(Level.OVERWORLD, OVERWORLD, MOON.dimension, MOON,
            MARS.dimension, MARS);

    private static ResourceKey<Level> key(String name) {
        return ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(dev.dead4w.deepspace.DeepSpace.MOD_ID, name));
    }

    public static @Nullable Planet of(ResourceKey<Level> dimension) {
        return ALL.get(dimension);
    }

    public static Collection<Planet> all() {
        return ALL.values();
    }

    /** All planets, the starting one first, then by distance from it. */
    public static java.util.List<Planet> ordered() {
        return java.util.List.of(OVERWORLD, MOON, MARS);
    }

    /** Coming down from space, things appear this far below {@link #spaceY} (so they do not bounce back up). */
    public static final int ENTRY_DROP = 64;

    // ---- the planet's map ↔ space -------------------------------------------------------------------------------

    // ---- turning: the planet's body ↔ space -------------------------------------------------------------------

    /**
     * Day time now (ticks, with the part of a tick on the client), the clock planets turn by: the server's on the
     * server thread, the drawn frame's on the client's render thread.
     */
    private static volatile double serverTime, clientTime;
    private static volatile Thread renderThread;
    /** A server runs in this game (dedicated, or the single player one). */
    private static volatile boolean server;

    public static void serverTime(double t) {
        serverTime = t;
        server = true;
    }

    public static void serverStopped() {
        server = false;
    }

    public static void clientTime(double t) {
        renderThread = Thread.currentThread();
        clientTime = t;
    }

    public static double time() {
        // other threads: the server's when there is one here, else (client of a remote server) the client's
        return Thread.currentThread() == renderThread || !server ? clientTime : serverTime;
    }

    /** Turn of the body now (radians about +y): at day time 0 sunrise at map (0, 0), noon at 6000 (as vanilla). */
    public double angle(double time) {
        return Math.PI / 2 + 2 * Math.PI * (time / day % 1.0);
    }

    /** Body → space directions now. */
    public Matrix3d spin() {
        return new Matrix3d().rotationY(angle(time()));
    }

    /** Speed of the turning, radians per tick (about space +y). */
    public double omega() {
        return 2 * Math.PI / day;
    }

    /** Velocity (blocks/tick) of the ground turning along at global position {@code g}: ω × r. */
    public Vector3d groundVelocity(Vector3dc g) {
        double w = omega();
        return new Vector3d(w * (g.z() - center.z()), 0, -w * (g.x() - center.x()));
    }

    /** Map directions at column (x, z) as space directions now (the body turned). */
    public Matrix3d frame(double x, double z) {
        return spin().mul(bodyFrame(x, z));
    }

    /**
     * Map directions at column (x, z) as directions of the planet's body: the columns are east (+x), up (+y), south
     * (+z). Right-handed like the map, so a ship keeps its shape.
     */
    public Matrix3d bodyFrame(double x, double z) {
        double k = 2 * Math.PI / circumference, lon = k * x, lat = -k * z;
        double cl = Math.cos(lat), sl = Math.sin(lat), co = Math.cos(lon), so = Math.sin(lon);
        return new Matrix3d(
                -so, 0, -co,                 // east
                cl * co, sl, -cl * so,       // up
                sl * co, -cl, -sl * so);     // south
    }

    /** Global space position of map point (x, y, z) now: y counts from sea level at radius R. */
    public Vector3d toSpace(double x, double y, double z) {
        return spin().transform(body(x, y, z)).add(center);
    }

    /** Map point (x, y, z) as a position in the planet's body, from its centre (it does not turn). */
    public Vector3d body(double x, double y, double z) {
        double k = 2 * Math.PI / circumference, lon = k * x, lat = -k * z, cl = Math.cos(lat);
        double r = radius() + y - seaLevel;
        return new Vector3d(cl * Math.cos(lon), Math.sin(lat), -cl * Math.sin(lon)).mul(r);
    }

    /** Map point (x, y, z) of a global space position now. */
    public Vector3d fromSpace(Vector3dc p) {
        Vector3d d = spin().transformTranspose(new Vector3d(p).sub(center));
        double r = d.length();
        d.div(r);
        double k = 2 * Math.PI / circumference;
        double lat = Math.asin(Math.max(-1, Math.min(1, d.y))), lon = Math.atan2(-d.z, d.x);
        return new Vector3d(lon / k, r - radius() + seaLevel, -lat / k);
    }

    /** Height above sea level of a space position, as the map's y. */
    public double altitudeY(Vector3dc p) {
        return p.distance(center) - radius() + seaLevel;
    }

    public double radius() {
        return circumference / (2 * Math.PI);
    }

    public int halfC() {
        return circumference / 2;
    }

    /** The pole lies at |z| = quarter. */
    public int quarterC() {
        return circumference / 4;
    }

    /** Wraps x into [-C/2, C/2). */
    public double wrapX(double x) {
        double c = circumference;
        return x - Math.floor((x + c / 2) / c) * c;
    }

    /** How far past a seam things are carried over; farther away (e.g. Sable's ship plots) is left alone. */
    public static final int BAND = 8192;

    /** Where a point past the x seam or over a pole really is, or null if it is on the map. */
    public record Crossing(double x, double z, boolean overPole) {}

    /**
     * Where a point past the x seam or over a pole really is, or null while it is on the map or less than
     * {@code margin} past the edge (the ground just past an edge is the same as across it, so whoever stands
     * on a ship that has just been carried over is not sent back).
     */
    public @org.jetbrains.annotations.Nullable Crossing cross(double x, double z, double margin) {
        int h = halfC(), q = quarterC();
        boolean pole = false;
        if (z < -q - margin && z >= -q - BAND) {
            x += h;
            z = -2.0 * q - z;
            pole = true;
        } else if (z > q + margin && z <= q + BAND) {
            x += h;
            z = 2.0 * q - z;
            pole = true;
        }
        double wx = x;
        if (pole ? x >= h || x < -h : x >= h + margin && x < h + BAND || x < -h - margin && x >= -h - BAND) wx = wrapX(x);
        return pole || wx != x ? new Crossing(wx, z, pole) : null;
    }

    /** The other side of the nearest seam (x or pole), if (x, z) is within {@code dist} of one; else null. */
    public @org.jetbrains.annotations.Nullable Crossing mirror(double x, double z, double dist) {
        int h = halfC(), q = quarterC();
        if (Math.abs(z) > q - dist && Math.abs(z) <= q) return new Crossing(wrapX(x + h), (z < 0 ? -2.0 * q : 2.0 * q) - z, true);
        if (x > h - dist && x < h) return new Crossing(x - circumference, z, false);
        if (x >= -h && x < -h + dist) return new Crossing(x + circumference, z, false);
        return null;
    }

    // ---- unit sphere normal at a block column, cached per thread (noise asks for the same column many times) ----

    private static final class Cache {
        Planet planet;
        int x = Integer.MIN_VALUE, z = Integer.MIN_VALUE;
        double nx, ny, nz;
    }

    private static final ThreadLocal<Cache> CACHE = ThreadLocal.withInitial(Cache::new);

    /** Unit normal at block column (x, z): (cos φ cos λ, sin φ, -cos φ sin λ), λ = 2πx/C, φ = -2πz/C. */
    public double[] normal(int x, int z, double[] out) {
        Cache c = CACHE.get();
        if (c.planet != this || c.x != x || c.z != z) {
            double k = 2 * Math.PI / circumference;
            double lon = k * x, lat = -k * z;
            double cl = Math.cos(lat);
            c.nx = cl * Math.cos(lon);
            c.ny = Math.sin(lat);
            c.nz = -cl * Math.sin(lon);
            c.planet = this;
            c.x = x;
            c.z = z;
        }
        out[0] = c.nx;
        out[1] = c.ny;
        out[2] = c.nz;
        return out;
    }
}
