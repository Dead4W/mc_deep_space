package dev.dead4w.deepspace.planet;

import dev.dead4w.deepspace.api.DeepSpaceHooks;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Asteroid fields in space (PLAN.md 3.2, 6.3 S6). Space is cut into cubes of {@link #CELL} blocks; a cube holds at
 * most one asteroid, more likely inside a field (a large-scale noise over x/z) and near the plane y = 0, never within
 * a planet's pull. An asteroid is a lumpy ball of rock (or ice) with veins of Fe, Ni, Co, ice and a little Pt.
 * Everything is a pure function of the seed. The world of space holds no blocks: an asteroid becomes a Sable
 * sub-level when a player first comes near ({@link SpaceAsteroids}).
 */
public final class Asteroids {
    private Asteroids() {}

    static final int CELL = 96, MAX_R = 30;
    /** Fields: cells of this many asteroid cubes. */
    private static final double FIELD_SCALE = 48;

    /**
     * The band of y asteroids lie in. Not the level's build height: space's level is low (its blocks are only
     * sub-levels' plots; a tall level costs the client a render section per 16 blocks of height in view), while
     * sub-levels and entities stand at any y.
     */
    public static final int MIN_Y = -2032, MAX_Y = 2031;

    /** No asteroid within this distance of a sector's edge (it would be cut by the edge: {@link Space}). */
    static final int EDGE = 10_000;

    /** Centre in global space positions (long: the system is billions of blocks across). */
    public record Asteroid(long x, int y, long z, double r, long seed, BlockState body, BlockState[] ores, boolean[] thin) {
        /** Half-size of the box the asteroid fits in. */
        public int reach() {
            return (int) Math.ceil(r * 1.3);
        }
    }

    /** Asteroids whose centres lie within {@code range} of (x, y, z). */
    public static java.util.List<Asteroid> within(long seed, long x, int y, long z, int range, int minY, int maxY) {
        java.util.List<Asteroid> out = new java.util.ArrayList<>();
        long r2 = (long) range * range;
        for (long cx = Math.floorDiv(x - range, CELL); cx <= Math.floorDiv(x + range, CELL); cx++)
            for (long cz = Math.floorDiv(z - range, CELL); cz <= Math.floorDiv(z + range, CELL); cz++)
                for (int cy = Math.floorDiv(Math.max(minY, y - range), CELL); cy <= Math.floorDiv(Math.min(maxY, y + range), CELL); cy++) {
                    Asteroid a = at(seed, cx, cy, cz, minY, maxY);
                    if (a == null) continue;
                    long dx = a.x - x, dy = a.y - y, dz = a.z - z;
                    if (dx * dx + dy * dy + dz * dz <= r2) out.add(a);
                }
        return out;
    }

    /** Chance of an asteroid in a cube centred at (x, y, z). */
    static double density(long seed, double x, double y, double z) {
        for (Planet p : Planet.all())
            if (p.center().distance(x, y, z) < SpaceGravity.reach(p) + 4000) return 0;
        if (new org.joml.Vector3d(x, y, z).length() < Sun.RADIUS * 2) return 0;
        double n = noise2(seed ^ 0xA57E401DL, x / (CELL * FIELD_SCALE), z / (CELL * FIELD_SCALE));
        double field = Mth.clamp((n - 0.5) / 0.35, 0, 1);
        return field * 0.55 * Math.exp(-(y / 900) * (y / 900));
    }

    public static Asteroid at(long seed, long cx, int cy, long cz, int minY, int maxY) {
        double centreX = (cx + 0.5) * CELL, centreY = (cy + 0.5) * CELL, centreZ = (cz + 0.5) * CELL;
        RandomSource rnd = RandomSource.create(mix(seed ^ cx * 0x632BE59BD9B4E019L ^ cy * 0x9E3779B97F4A7C15L ^ cz * 0x85157AF5L));
        if (rnd.nextDouble() >= density(seed, centreX, centreY, centreZ)) return null;
        double r = 5 + (MAX_R - 5) * Math.pow(rnd.nextDouble(), 2.2);
        int m = (int) Math.ceil(r * 1.3);
        long x = cx * CELL + m + rnd.nextInt(Math.max(1, CELL - 2 * m));
        int y = cy * CELL + m + rnd.nextInt(Math.max(1, CELL - 2 * m));
        long z = cz * CELL + m + rnd.nextInt(Math.max(1, CELL - 2 * m));
        if (y - m < minY || y + m > maxY) return null;
        if (nearEdge(x, m) || nearEdge(z, m)) return null;
        double kind = rnd.nextDouble();
        BlockState body = kind < 0.65 ? Blocks.STONE.defaultBlockState()
                : kind < 0.82 ? Blocks.ANDESITE.defaultBlockState() : Blocks.PACKED_ICE.defaultBlockState();
        var kinds = DeepSpaceHooks.asteroidOres();
        var o1 = kinds.get(ore(rnd)); var o2 = kinds.get(ore(rnd));
        BlockState[] ores = {o1.block().get(), o2.block().get()};
        return new Asteroid(x, y, z, r, rnd.nextLong(), body, ores, new boolean[]{o1.thin(), o2.thin()});
    }

    /** Within {@link #EDGE} of a sector's edge (x or z, global), with the asteroid's half-size. */
    static boolean nearEdge(long g, int m) {
        long local = g - (long) Space.index(g) * Space.SECTOR;
        return Math.abs(local) + m > Space.HALF - EDGE;
    }

    /** One of {@link DeepSpaceHooks#asteroidOres()} by weight (thin ores: {@link #stateAt}). */
    private static int ore(RandomSource rnd) {
        var ores = DeepSpaceHooks.asteroidOres();
        int total = 0;
        for (var o : ores) total += o.weight();
        int w = rnd.nextInt(Math.max(1, total));
        for (int i = 0; i < ores.size(); i++) {
            w -= ores.get(i).weight();
            if (w < 0) return i;
        }
        return 0;
    }

    /** The block of the asteroid at (x, y, z) in space, or null outside it (box: {@link Asteroid#reach()}). */
    public static BlockState stateAt(Asteroid a, long x, int y, long z) {
        double dx = x - a.x, dy = y - a.y, dz = z - a.z;
        double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
        // lumpy outline: radius 0.7..1.3 of r, smooth over about half the radius
        double lump = a.r * 0.45;
        double edge = a.r * (0.7 + 0.6 * noise3(a.seed, x / lump, y / lump, z / lump));
        if (d > edge) return null;
        BlockState s = a.body;
        double vein = noise3(a.seed ^ 0x0BE5L, x / 4.0, y / 4.0, z / 4.0);
        if (vein > 0.66) {
            int k = noise3(a.seed ^ 0x51DEL, x / 9.0, y / 9.0, z / 9.0) < 0.5 ? 0 : 1;
            if (vein > 0.76 || !a.thin[k]) s = a.ores[k];
        }
        return s;
    }

    /** The cube an asteroid is in, as one number (a key for {@link SpaceAsteroids}). */
    public static long cell(Asteroid a) {
        // x and z 28 bits each (±13 billion blocks), y 8 bits (space is 4064 high)
        long cx = Math.floorDiv(a.x, CELL), cy = Math.floorDiv(a.y, CELL), cz = Math.floorDiv(a.z, CELL);
        return (cx & 0xFFFFFFFL) << 36 | (cy & 0xFFL) << 28 | (cz & 0xFFFFFFFL);
    }

    /** Asteroids within {@code radius} blocks of (x, z) in the plane band around y: "x y z r", nearest first (debug). */
    public static java.util.List<String> near(long seed, long x, int y, long z, int radius, int minY, int maxY) {
        java.util.List<Asteroid> found = new java.util.ArrayList<>();
        for (long cx = Math.floorDiv(x - radius, CELL); cx <= Math.floorDiv(x + radius, CELL); cx++)
            for (long cz = Math.floorDiv(z - radius, CELL); cz <= Math.floorDiv(z + radius, CELL); cz++)
                for (int cy = Math.floorDiv(minY, CELL); cy <= Math.floorDiv(maxY, CELL); cy++) {
                    Asteroid a = at(seed, cx, cy, cz, minY, maxY);
                    if (a != null) found.add(a);
                }
        found.sort(java.util.Comparator.comparingDouble(a -> (double) (a.x - x) * (a.x - x) + (double) (a.y - y) * (a.y - y) + (double) (a.z - z) * (a.z - z)));
        java.util.List<String> out = new java.util.ArrayList<>();
        out.add(found.size() + " asteroids; field density here " + String.format("%.2f", density(seed, x, y, z)));
        for (Asteroid a : found.subList(0, Math.min(8, found.size())))
            out.add(a.x + " " + a.y + " " + a.z + " r" + Math.round(a.r) + " " + net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(a.body.getBlock()).getPath()
                    + " + " + net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(a.ores[0].getBlock()).getPath()
                    + "/" + net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(a.ores[1].getBlock()).getPath());
        return out;
    }

    /** The nearest field (density > 0.2) to (x, z) at y 0, searching outward on a grid (debug). */
    public static String nearestField(long seed, long x, long z) {
        for (int r = 0; r < 400_000; r += 2000)
            for (int i = 0; i < Math.max(1, r / 500); i++) {
                double a = 2 * Math.PI * i / Math.max(1, r / 500);
                long px = x + (long) (r * Math.cos(a)), pz = z + (long) (r * Math.sin(a));
                if (density(seed, px, 0, pz) > 0.2) return "field at " + px + " 0 " + pz;
            }
        return "no field within 400 000";
    }

    // ---- small value noise (seeded lattice, smooth) ----------------------------------------------------------------

    static long mix(long z) {
        z = (z ^ (z >>> 33)) * 0xFF51AFD7ED558CCDL;
        z = (z ^ (z >>> 33)) * 0xC4CEB9FE1A85EC53L;
        return z ^ (z >>> 33);
    }

    private static double lattice(long seed, long x, long y, long z) {
        return (mix(seed ^ x * 0x632BE59BD9B4E019L ^ y * 0x9E3779B97F4A7C15L ^ z * 0x85157AF5L) >>> 11) * 0x1.0p-53;
    }

    private static double fade(double t) {
        return t * t * (3 - 2 * t);
    }

    static double noise3(long seed, double x, double y, double z) {
        long ix = (long) Math.floor(x), iy = (long) Math.floor(y), iz = (long) Math.floor(z);
        double fx = fade(x - ix), fy = fade(y - iy), fz = fade(z - iz);
        double r = 0;
        for (int i = 0; i < 8; i++) {
            int a = i & 1, b = (i >> 1) & 1, c = (i >> 2) & 1;
            double w = (a == 1 ? fx : 1 - fx) * (b == 1 ? fy : 1 - fy) * (c == 1 ? fz : 1 - fz);
            r += w * lattice(seed, ix + a, iy + b, iz + c);
        }
        return r;
    }

    static double noise2(long seed, double x, double z) {
        return noise3(seed, x, 0, z);
    }
}
