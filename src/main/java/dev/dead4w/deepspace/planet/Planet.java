package dev.dead4w.deepspace.planet;

import dev.dead4w.deepspace.DeepSpaceConfig;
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
 * z is latitude, the poles at z = ±mapHeight/2 (north = -z). Past a pole the map continues on the other
 * side of the globe: (x, z) → (x + C/2, ±mapHeight - z).
 * <p>
 * The bodies move as the real ones, on the world's clock (a day is 24000 ticks; day 0 is J2000): the Overworld and
 * Mars go round the sun ({@link Orbit}, Kepler's laws), the Moon round the Overworld; each spins about its tilted
 * axis (the Overworld's 23.4°: the seasons), the Moon showing the Overworld always the same face. Orbital distances
 * and the Sun's radius use {@link #PER_KM}. Planet map dimensions come from the common config.
 */
public final class Planet {
    private final ResourceKey<Level> dimension, orbitDimension;
    private final String name;
    private final int seaLevel, spaceY;
    private volatile DeepSpaceConfig.MapSize dimensions;
    private final double gravity, air, day;
    private final boolean water;
    private final @Nullable Planet parent;
    private final Orbit orbit;
    /** Spin axis (north pole) as ecliptic longitude/latitude, radians; for the Moon its tilt from the ecliptic pole. */
    private final double poleLon, poleLat;
    /** Turns with its orbit, one face to the parent (the Moon); else by its solar day {@link #day}. */
    private final boolean locked;
    /** Sphere of influence: within it, space is this body's ({@link Space}). */
    private final double soi;

    private Planet(ResourceKey<Level> dimension, String name, int seaLevel, @Nullable Planet parent,
                   Orbit orbit, double massRatio, double poleLonDeg, double poleLatDeg, boolean locked, double gravity,
                   double air, boolean water, double day) {
        this.dimension = dimension;
        this.orbitDimension = key("orbit_" + name);
        this.name = name;
        this.seaLevel = seaLevel;
        // space begins SPACE_Y blocks up under 1 g, proportionally lower under weaker gravity
        this.spaceY = (int) Math.round(SPACE_Y * gravity / SpaceGravity.G0);
        this.parent = parent;
        this.orbit = orbit;
        this.soi = orbit.a() * Math.pow(massRatio, 0.4);
        this.poleLon = Math.toRadians(poleLonDeg);
        this.poleLat = Math.toRadians(poleLatDeg);
        this.locked = locked;
        this.gravity = gravity;
        this.air = air;
        this.water = water;
        this.day = day;
    }

    /**
     * Blocks per kilometre of the real solar system: 1 block ≈ 38 m, and every distance of the system (orbits, the
     * sun's size) is real at that scale (PLAN.md 6.3: not shrunk).
     */
    public static final double PER_KM = (1 << 20) / (2 * Math.PI) / 6371.0;
    /**
     * The globe radius in space is this many times the radius derived from the configured width. A planet's map,
     * ground and air and everything in it, is its space self scaled down by SIZE: map point (x, y, z) is in space at
     * SIZE × (map radius + height) in the direction of (x, z), so one vertical map block is SIZE blocks of space, and
     * from height h over the map the planet looks as from SIZE·h over its globe. Free entity speeds scale at the crossing. Ships retain their speed.
     */
    public static final double SIZE = 3;
    /** 1 astronomical unit in blocks (≈ 3.92 billion). */
    public static final double AU = 149_597_871 * PER_KM;
    /**
     * Under 1 g a planet's map gives way to space above this height; under weaker gravity proportionally lower
     * ({@link #spaceY}: the Moon ≈ 4 960, Mars ≈ 11 380). The air is gone long before (a few thousand blocks up,
     * {@link Air}): above ORBIT_Y the same map continues in an empty level.
     */
    public static final int ORBIT_Y = 3_000;
    public static final int SPACE_Y = 30_000;

    /**
     * The starting planet, the Earth (6 371 km, 1 g): its orbit (the Earth-Moon barycentre's, J2000), axis tilted
     * 23.44° towards ecliptic longitude 90° (summer in the north when the sun stands there), day 24000 ticks.
     */
    public static final Planet OVERWORLD = new Planet(Level.OVERWORLD, "earth", 63, null,
            Orbit.of(1.00000261 * AU, 0.01671123, 0, 0, 0, 102.93768193, 0, 100.46457166, 365.256363),
            3.003e-6, 90, 90 - 23.4393, false, SpaceGravity.G0, 1, true, 24000);
    /**
     * PLAN 3.2: platinum, the real gravity (0.165 g), vacuum. The real Moon (1 737.4 km) on its real orbit round the Earth:
     * 384 400 km, tilted 5.1° (so eclipses come only near its nodes, which go round in 18.6 years), turning once a
     * month with it. Its axis follows Cassini's laws (1.5° from the ecliptic pole, opposite the orbit's).
     */
    public static final Planet MOON = new Planet(key("moon"), "moon", 63, OVERWORLD,
            Orbit.moon(PER_KM),
            0.0123, 0, 90 - 1.5427, true, 0.1654 * SpaceGravity.G0, 0, false, 24000 * 29.530589);
    /** PLAN 3.2: uranium, the real gravity (0.38 g), thin unbreathable air. The real Mars (3 389.5 km, axis 25.2°), sol 1.0275 days. */
    public static final Planet MARS = new Planet(key("mars"), "mars", 63, null,
            Orbit.of(1.52371034 * AU, 0.09339410, 1.84969142, 49.55953891, 0, -23.94362959, 0, -4.55343205, 686.97985),
            3.227e-7, 352.9, 63.28, false, 0.3794 * SpaceGravity.G0, 0.1, false, 24000 * 1.0274912);
    private static final Map<ResourceKey<Level>, Planet> ALL = Map.of(Level.OVERWORLD, OVERWORLD, MOON.dimension, MOON,
            MARS.dimension, MARS);

    private static final Map<ResourceKey<Level>, Planet> ORBITS = Map.of(OVERWORLD.orbitDimension, OVERWORLD,
            MOON.orbitDimension, MOON, MARS.orbitDimension, MARS);

    public ResourceKey<Level> orbitDimension() { return orbitDimension; }

    public static boolean isOrbit(ResourceKey<Level> dimension) { return ORBITS.containsKey(dimension); }

    private static ResourceKey<Level> key(String name) {
        return ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(dev.dead4w.deepspace.DeepSpace.MOD_ID, name));
    }

    public static @Nullable Planet of(ResourceKey<Level> dimension) {
        if (Interior.index(dimension) > 0) return OVERWORLD;
        return ALL.getOrDefault(dimension, ORBITS.get(dimension));
    }

    public static @Nullable Planet named(String name) {
        for (Planet p : ALL.values()) if (p.name.equals(name)) return p;
        return null;
    }

    public static Collection<Planet> all() {
        return ALL.values();
    }

    /** The bodies going round {@code parent} (null: the sun). */
    public static java.util.List<Planet> children(@Nullable Planet parent) {
        java.util.List<Planet> out = new java.util.ArrayList<>();
        for (Planet p : ordered()) if (p.parent == parent) out.add(p);
        return out;
    }

    /** This body is {@code p} or goes round it (directly or not). */
    public boolean within(@Nullable Planet p) {
        if (p == null) return true;
        for (Planet q = this; q != null; q = q.parent) if (q == p) return true;
        return false;
    }

    /** All planets, the starting one first, then by distance from it. */
    public static java.util.List<Planet> ordered() {
        return java.util.List.of(OVERWORLD, MOON, MARS);
    }

    public ResourceKey<Level> dimension() { return dimension; }
    /** Short name, used in the names of its space ({@link Space}). */
    public String name() { return name; }
    // A config reload must never move seams underneath loaded chunks or baked meshes.
    private DeepSpaceConfig.MapSize dimensions() {
        var size = dimensions;
        if (size == null) {
            if (!DeepSpaceConfig.SPEC.isLoaded()) return DeepSpaceConfig.mapSize(name);
            dimensions = size = DeepSpaceConfig.mapSize(name);
        }
        return size;
    }

    public int circumference() { return dimensions().width(); }
    public int mapHeight() { return dimensions().height(); }
    public double latitude(double z) { return -Math.PI * z / mapHeight(); }
    public int seaLevel() { return seaLevel; }
    public int spaceY() { return spaceY; }
    public double gravity() { return gravity; }
    public double air() { return air; }
    public boolean water() { return water; }
    /** Solar day, ticks (sunrise to sunrise at one place). */
    public double day() { return day; }
    /** What it goes round: null for the sun. */
    public @Nullable Planet parent() { return parent; }
    public Orbit orbit() { return orbit; }
    /** Radius of its sphere of influence (Laplace's: a · (m/M)^0.4), blocks. */
    public double soi() { return soi; }

    @Override
    public String toString() {
        return name;
    }

    /**
     * Crossing at {@link #spaceY}, things appear a margin past it, so they do not bounce back: going up, in space at
     * this share of it (as map height); coming down, on the map at {@link #ENTRY_DOWN} of it.
     */
    public static final double ENTRY_UP = 1.2, ENTRY_DOWN = 0.8;

    // ---- where it is -------------------------------------------------------------------------------------------

    /** Day time → days since day 0 (J2000). */
    public static double days(double time) {
        return time / 24000.0;
    }

    private record Snap(double time, Vector3d center) {}

    /** The last centre worked out, per thread (the server and the render thread ask at their own times). */
    private final ThreadLocal<Snap> snap = new ThreadLocal<>();

    /** Global space position of its centre now (from the sun). */
    public Vector3d center() {
        return centerAt(time());
    }

    /** Global space position of its centre at day time {@code time}. */
    public Vector3d centerAt(double time) {
        Snap s = snap.get();
        if (s == null || s.time != time) {
            Vector3d c = orbit.position(days(time));
            if (parent != null) c.add(parent.centerAt(time));
            snap.set(s = new Snap(time, c));
        }
        return new Vector3d(s.center);
    }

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

    /**
     * Turn of the body about its own axis now (radians). A planet keeps its solar day: the mean sun stands at
     * noon over map x = 0 at day time 6000 (sunrise at 0, as vanilla), so it turns a little faster than once a day
     * against the stars. The Moon turns with its orbit, its map x = 0 facing the Overworld.
     */
    public double angle(double time) {
        double d = days(time), lon = orbit.meanLongitude(d);
        return locked ? lon + Math.PI : lon + Math.PI / 2 + 2 * Math.PI * (time / day % 1.0);
    }

    /** Body → space directions of its axis' tilt on day {@code d}: body +y → the north pole. */
    public Matrix3d tilt(double d) {
        double lon = poleLon, lat = poleLat;
        if (locked) lon = orbit.node(d) + Math.PI / 2; // Cassini: the pole across the ecliptic pole from the orbit's
        Vector3d pole = Orbit.direction(lon, lat);
        Vector3d axis = new Vector3d(0, 1, 0).cross(pole);
        double s = axis.length();
        if (s < 1e-12) return new Matrix3d();
        return new Matrix3d().rotation(Math.atan2(s, pole.y), axis.div(s));
    }

    /** Body → space directions now. */
    public Matrix3d spin() {
        return spinAt(time());
    }

    /** Body → space directions at day time {@code t}. */
    public Matrix3d spinAt(double t) {
        return tilt(days(t)).mul(new Matrix3d().rotationY(angle(t)));
    }

    /** Speed of the turning, radians per tick. */
    public double omega() {
        return locked ? orbit.rate() / 24000 : 2 * Math.PI / day + orbit.rate() / 24000;
    }

    /** The turning as a vector in space (radians per tick): along the north pole. */
    public Vector3d omegaVec() {
        return tilt(days(time())).transform(new Vector3d(0, omega(), 0));
    }

    /** Velocity (blocks/tick) of the ground turning along at global position {@code g}: ω × r. */
    public Vector3d groundVelocity(Vector3dc g) {
        return omegaVec().cross(new Vector3d(g).sub(center()));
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
        double k = 2 * Math.PI / circumference(), lon = k * x, lat = latitude(z);
        double cl = Math.cos(lat), sl = Math.sin(lat), co = Math.cos(lon), so = Math.sin(lon);
        return new Matrix3d(
                -so, 0, -co,                 // east
                cl * co, sl, -cl * so,       // up
                sl * co, -cl, -sl * so);     // south
    }

    /** Global space position of map point (x, y, z) now: y counts from sea level ({@link #spaceRadius}). */
    public Vector3d toSpace(double x, double y, double z) {
        return spin().transform(body(x, y, z)).add(center());
    }

    /** Map point (x, y, z) as a position in the planet's body, from its centre (it does not turn), in space blocks. */
    public Vector3d body(double x, double y, double z) {
        double k = 2 * Math.PI / circumference(), lon = k * x, lat = latitude(z), cl = Math.cos(lat);
        return new Vector3d(cl * Math.cos(lon), Math.sin(lat), -cl * Math.sin(lon)).mul(spaceRadius(y));
    }

    /** Distance from the centre in space of map height {@code y}: the map's radius plus the height, times {@link #SIZE}. */
    public double spaceRadius(double y) {
        return SIZE * (mapRadius() + y - seaLevel);
    }

    /** Map point (x, y, z) of a global space position now. */
    public Vector3d fromSpace(Vector3dc p) {
        return fromSpaceAt(p, time());
    }

    /** Map point (x, y, z) of a global space position at day time {@code t}. */
    public Vector3d fromSpaceAt(Vector3dc p, double t) {
        Vector3d d = spinAt(t).transformTranspose(new Vector3d(p).sub(centerAt(t)));
        double r = d.length();
        d.div(r);
        double k = 2 * Math.PI / circumference();
        double lat = Math.asin(Math.max(-1, Math.min(1, d.y))), lon = Math.atan2(-d.z, d.x);
        return new Vector3d(lon / k, mapY(r), -lat * mapHeight() / Math.PI);
    }

    /** The map's y of a distance {@code r} (space blocks) from the centre. */
    public double mapY(double r) {
        return r / SIZE - mapRadius() + seaLevel;
    }

    /** Height above sea level of a space position, as the map's y. */
    public double altitudeY(Vector3dc p) {
        return mapY(p.distance(center()));
    }

    /** Radius of the globe in space (sea level), blocks: {@link #SIZE} times the map's. */
    public double radius() {
        return SIZE * mapRadius();
    }

    /** Radius of the map's sphere (sea level): its circumference / 2π. Terrain, world generation and DH use this. */
    public double mapRadius() {
        return circumference() / (2 * Math.PI);
    }

    public int halfC() {
        return circumference() / 2;
    }

    /** Distance from the equator to a pole. Retain the original method name for integrations. */
    public int quarterC() {
        return mapHeight() / 2;
    }

    /** Wraps x into [-C/2, C/2). */
    public double wrapX(double x) {
        double c = circumference();
        return x - Math.floor((x + c / 2) / c) * c;
    }

    /** How far past a seam things are carried over; farther away (e.g. Sable's ship plots) is left alone. */
    public static final int BAND = 8192;

    /**
     * The widest strip, in chunks. Over a pole the ground goes on half a circumference away, reflected in z: left
     * and right would be swapped there. So the map is joined in strips, each turned about its own middle instead.
     * A strip is off by its width at most, which near a pole is little ground; only at the end of a strip does what
     * was built on the other side not go on.
     */
    public static final int STRIP = 64;

    /** The first chunk x of strip {@code j}, from 0 to half the circumference. Both halves of the map are cut alike. */
    private int strip(int j) {
        return (int) ((long) j * (halfC() / 16) / strips());
    }

    private int strips() {
        int half = halfC() / 16;
        // narrower on a small map: the sky turns by a strip's share of the circumference
        int width = Math.min(STRIP, Math.max(1, half / 48));
        return (half + width - 1) / width;
    }

    /** The ends of the strip chunk column x is in, chunks: [from, to). */
    public int[] strip(int chunkX, int[] out) {
        int half = halfC() / 16, u = Math.floorMod(chunkX, half);
        int j = (int) (((long) (u + 1) * strips() - 1) / half);
        out[0] = chunkX - u + strip(j);
        out[1] = chunkX - u + strip(j + 1);
        return out;
    }

    /** Over a pole x becomes {@code poleX(x) - x}, not yet wrapped (blocks). */
    public int poleX(double x) {
        int[] ends = strip((int) Math.floor(x / 16), new int[2]);
        return (ends[0] + ends[1]) * 16 + halfC();
    }

    /** The block column that column (x, z) is, up to one map beyond a pole: the same ground, turned ({@link #STRIP}). */
    public long column(int x, int z) {
        int q = quarterC();
        if (z >= -q && z < q) return net.minecraft.world.level.ChunkPos.asLong(x, z);
        return net.minecraft.world.level.ChunkPos.asLong(poleX(x) - 1 - x, (z < 0 ? -2 : 2) * q - 1 - z);
    }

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
            x = poleX(x) - x;
            z = -2.0 * q - z;
            pole = true;
        } else if (z > q + margin && z <= q + BAND) {
            x = poleX(x) - x;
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
        if (Math.abs(z) > q - dist && Math.abs(z) <= q) return new Crossing(wrapX(poleX(x) - x), (z < 0 ? -2.0 * q : 2.0 * q) - z, true);
        if (x > h - dist && x < h) return new Crossing(x - circumference(), z, false);
        if (x >= -h && x < -h + dist) return new Crossing(x + circumference(), z, false);
        return null;
    }

    // ---- unit sphere normal at a block column, cached per thread (noise asks for the same column many times) ----

    private static final class Cache {
        Planet planet;
        int x = Integer.MIN_VALUE, z = Integer.MIN_VALUE;
        double nx, ny, nz;
    }

    private static final ThreadLocal<Cache> CACHE = ThreadLocal.withInitial(Cache::new);

    /** Unit normal at block column (x, z): (cos φ cos λ, sin φ, -cos φ sin λ), λ = 2πx/C, φ = -πz/H. */
    public double[] normal(int x, int z, double[] out) {
        Cache c = CACHE.get();
        if (c.planet != this || c.x != x || c.z != z) {
            double k = 2 * Math.PI / circumference();
            double lon = k * x, lat = latitude(z);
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
