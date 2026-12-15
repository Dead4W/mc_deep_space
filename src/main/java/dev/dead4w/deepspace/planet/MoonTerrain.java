package dev.dead4w.deepspace.planet;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.DensityFunction;

/**
 * Lunar ground (PLAN.md 6.3 S6), density function {@code deep_space:moon_terrain}: a height field worked out on the
 * sphere itself, so it has no seams and goes over the poles. Dark low "seas" (maria) and rough highlands from noise,
 * and impact craters at four sizes — bowl, raised rim, flat floor and central peak for the big ones. Craters are
 * scattered in 3D cells around the globe (a cell's point is used only if it lies near the surface), so they are spread
 * evenly over the sphere, not stretched near the poles.
 * <p>
 * Density = (height − y) / 16, clamped: solid below the ground, air above.
 */
public record MoonTerrain(DensityFunction.NoiseHolder noise, ResourceKey<Level> planet) implements DensityFunction {
    public static final MapCodec<MoonTerrain> MAP_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            DensityFunction.NoiseHolder.CODEC.fieldOf("noise").forGetter(MoonTerrain::noise),
            ResourceKey.codec(Registries.DIMENSION).fieldOf("planet").forGetter(MoonTerrain::planet)).apply(i, MoonTerrain::new));
    public static final KeyDispatchDataCodec<MoonTerrain> CODEC = KeyDispatchDataCodec.of(MAP_CODEC);

    /** Crater sizes: 3D cell size, radius range, share of cells that have one. */
    private static final double[][] CRATERS = {
            {4000, 350, 1100, 0.9},
            {1000, 70, 280, 0.95},
            {240, 16, 70, 1.0},
            {60, 4, 15, 0.8},
    };

    @Override
    public double compute(FunctionContext ctx) {
        return Mth.clamp((height(ctx.blockX(), ctx.blockZ()) - ctx.blockY()) / 16.0, -1, 1);
    }

    @Override
    public void fillArray(double[] values, ContextProvider provider) {
        provider.fillAllDirectly(values, this);
    }

    @Override
    public DensityFunction mapAll(Visitor visitor) {
        return visitor.apply(new MoonTerrain(visitor.visitNoise(noise), planet));
    }

    @Override
    public double minValue() {
        return -1;
    }

    @Override
    public double maxValue() {
        return 1;
    }

    @Override
    public KeyDispatchDataCodec<? extends DensityFunction> codec() {
        return CODEC;
    }

    // ---- the height field ------------------------------------------------------------------------------------------

    private static final class Column {
        MoonTerrain owner;
        int x = Integer.MIN_VALUE, z = Integer.MIN_VALUE;
        double h;
    }

    private static final ThreadLocal<Column> LAST = ThreadLocal.withInitial(Column::new);

    /** Ground height at a block column (cached: generation asks for the same column at every y). */
    public double height(int x, int z) {
        Column c = LAST.get();
        if (c.owner != this || c.x != x || c.z != z) {
            c.owner = this;
            c.x = x;
            c.z = z;
            c.h = compute(x, z);
        }
        return c.h;
    }

    private double noise(double x, double y, double z, double scale, double offset) {
        return noise.getValue(x / scale + offset, y / scale + offset * 0.7, z / scale - offset * 1.3);
    }

    private double fbm(double x, double y, double z, double scale, int octaves, double offset) {
        double sum = 0, amp = 1, norm = 0;
        for (int i = 0; i < octaves; i++) {
            sum += amp * noise(x, y, z, scale, offset + i * 17.3);
            norm += amp;
            amp *= 0.5;
            scale *= 0.5;
        }
        return sum / norm;
    }

    private double compute(int bx, int bz) {
        Planet p = Planet.of(planet);
        if (p == null) return 63;
        double[] n = p.normal(bx, bz, new double[3]);
        double r = p.mapRadius();
        double x = n[0] * r, y = n[1] * r, z = n[2] * r;

        // maria: wide smooth lowlands; highlands: rough
        double sea = Mth.clamp((-0.12 - fbm(x, y, z, 9000, 2, 3.1)) / 0.25, 0, 1);
        sea = sea * sea * (3 - 2 * sea);
        double h = 66 - 26 * sea;
        h += (1 - 0.75 * sea) * 16 * fbm(x, y, z, 1400, 4, 7.7);
        h += 2.5 * noise(x, y, z, 70, 11.9);

        for (int level = 0; level < CRATERS.length; level++) {
            double[] k = CRATERS[level];
            h += craters(x, y, z, r, k[0], k[1], k[2], k[3], level, 0.45, 1 - 0.4 * sea);
        }
        return h;
    }

    /** Sum of the crater shapes of one size around surface point (x, y, z). */
    /**
     * Sum of the crater shapes of one size around surface point (x, y, z) of a sphere of {@code radius}; craters
     * are {@code minAge}..1 deep (old ones shallower), all scaled by {@code scale}. Shared with {@link MarsTerrain}.
     */
    static double craters(double x, double y, double z, double radius, double cell, double rMin, double rMax,
                          double chance, int level, double minAge, double scale) {
        long ix = (long) Math.floor(x / cell), iy = (long) Math.floor(y / cell), iz = (long) Math.floor(z / cell);
        double sum = 0;
        for (long cx = ix - 1; cx <= ix + 1; cx++)
            for (long cy = iy - 1; cy <= iy + 1; cy++)
                for (long cz = iz - 1; cz <= iz + 1; cz++) {
                    long seed = mix(cx * 0x632BE59BD9B4E019L ^ cy * 0x9E3779B97F4A7C15L ^ cz * 0x85157AF5L ^ (level + 1) * 0x51AF5L);
                    if (unit(seed) >= chance) continue;
                    double px = (cx + unit(seed + 1)) * cell, py = (cy + unit(seed + 2)) * cell, pz = (cz + unit(seed + 3)) * cell;
                    double len = Math.sqrt(px * px + py * py + pz * pz);
                    // only points near the surface (then a crater reaching here, ≤ 0.7 cell wide, is always in the 3×3×3 cells)
                    if (Math.abs(len - radius) > cell / 4) continue;
                    double k = radius / len;
                    px *= k;
                    py *= k;
                    pz *= k;
                    double cr = rMin + (rMax - rMin) * Math.pow(unit(seed + 4), 1.6);
                    double dx = x - px, dy = y - py, dz = z - pz;
                    double d2 = dx * dx + dy * dy + dz * dz;
                    if (d2 > 4 * cr * cr) continue;
                    double age = minAge + (1 - minAge) * unit(seed + 5); // old craters are shallower
                    sum += profile(Math.sqrt(d2) / cr, cr, age) * scale;
                }
        return sum;
    }

    /** Crater height change at t = distance / radius: bowl inside, rim at the edge, fading out to 2 radii. */
    static double profile(double t, double r, double age) {
        double depth = Math.min(0.2 * r, 90) * age, rim = Math.min(0.05 * r, 22) * age;
        if (t >= 2) return 0;
        if (t >= 1) {
            double u = 1 - (t - 1);
            return rim * u * u * u;
        }
        double f = -depth * (1 - t * t) + rim * t * t * t * t;
        if (r > 150) {
            f = Math.max(f, -depth * 0.75);                         // flat floor
            double peak = Math.max(0, 1 - t / 0.18);
            f += depth * 0.45 * peak * peak;                        // central peak
        }
        return f;
    }

    static long mix(long z) {
        z = (z ^ (z >>> 33)) * 0xFF51AFD7ED558CCDL;
        z = (z ^ (z >>> 33)) * 0xC4CEB9FE1A85EC53L;
        return z ^ (z >>> 33);
    }

    static double unit(long seed) {
        return (mix(seed) >>> 11) * 0x1.0p-53;
    }
}
