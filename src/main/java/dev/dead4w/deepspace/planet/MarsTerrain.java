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
 * Martian ground (PLAN.md 6.3 S6), density function {@code deep_space:mars_terrain}: a height field on the sphere, like
 * {@link MoonTerrain}. Smooth dune-covered lowlands against rough old highlands; long canyon systems with stepped
 * walls; rare huge shield volcanoes (gentle slopes, a crater on top); worn-down impact craters. The ice caps are a
 * biome ({@link LatitudeBiomeSource}).
 */
public record MarsTerrain(DensityFunction.NoiseHolder noise, ResourceKey<Level> planet) implements DensityFunction {
    public static final MapCodec<MarsTerrain> MAP_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            DensityFunction.NoiseHolder.CODEC.fieldOf("noise").forGetter(MarsTerrain::noise),
            ResourceKey.codec(Registries.DIMENSION).fieldOf("planet").forGetter(MarsTerrain::planet)).apply(i, MarsTerrain::new));
    public static final KeyDispatchDataCodec<MarsTerrain> CODEC = KeyDispatchDataCodec.of(MAP_CODEC);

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
        return visitor.apply(new MarsTerrain(visitor.visitNoise(noise), planet));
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

    private static final class Column {
        MarsTerrain owner;
        int x = Integer.MIN_VALUE, z = Integer.MIN_VALUE;
        double h;
    }

    private static final ThreadLocal<Column> LAST = ThreadLocal.withInitial(Column::new);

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

    private static double smooth(double e0, double e1, double v) {
        double t = Mth.clamp((v - e0) / (e1 - e0), 0, 1);
        return t * t * (3 - 2 * t);
    }

    /** Flat ledges with steep risers every {@code step} blocks (canyon walls). */
    private static double terrace(double d, double step) {
        double f = d / step, i = Math.floor(f);
        return (i + smooth(0.65, 1, f - i)) * step;
    }

    private double compute(int bx, int bz) {
        Planet p = Planet.of(planet);
        if (p == null) return 63;
        double[] n = p.normal(bx, bz, new double[3]);
        double r = p.mapRadius();
        double x = n[0] * r, y = n[1] * r, z = n[2] * r;

        // lowlands (smooth, dunes) and highlands (rough, old)
        double low = smooth(0.08, -0.22, fbm(x, y, z, 30000, 2, 2.3));
        double h = 74 - 30 * low;
        h += (1 - 0.6 * low) * 15 * fbm(x, y, z, 1800, 4, 5.1);
        h += low * 3.5 * (1 - Math.abs(noise(x, y, z, 48, 9.7)));                   // dunes
        h += 2 * noise(x, y, z, 90, 13.3);

        // canyons: where a warped noise crosses zero, in regions picked by a wide mask
        double wx = 1500 * noise(x, y, z, 7000, 21.1), wz = 1500 * noise(x, y, z, 7000, 27.9);
        double ridge = 1 - Math.abs(fbm(x + wx, y, z + wz, 9000, 2, 31.7));
        double mask = smooth(0.05, 0.3, noise(x, y, z, 25000, 41.3));
        if (mask > 0 && ridge > 0.9) {
            double depth = 100 * smooth(0.9, 0.975, ridge) * mask;
            h -= terrace(depth, 14);
        }

        h += volcanoes(x, y, z, r);
        h += MoonTerrain.craters(x, y, z, r, 1400, 90, 350, 0.55, 20, 0.2, 0.8);
        h += MoonTerrain.craters(x, y, z, r, 300, 18, 80, 0.5, 21, 0.2, 0.7);
        return Math.min(h, 310);
    }

    /** Shield volcanoes: a few, 3–7 km across their base, up to ~230 high, with a crater (caldera) on top. */
    private double volcanoes(double x, double y, double z, double radius) {
        double cell = 40000;
        long ix = (long) Math.floor(x / cell), iy = (long) Math.floor(y / cell), iz = (long) Math.floor(z / cell);
        double sum = 0;
        for (long cx = ix - 1; cx <= ix + 1; cx++)
            for (long cy = iy - 1; cy <= iy + 1; cy++)
                for (long cz = iz - 1; cz <= iz + 1; cz++) {
                    long seed = MoonTerrain.mix(cx * 0x632BE59BD9B4E019L ^ cy * 0x9E3779B97F4A7C15L ^ cz * 0x85157AF5L ^ 0x7A1CA40L);
                    if (MoonTerrain.unit(seed) >= 0.6) continue;
                    double px = (cx + MoonTerrain.unit(seed + 1)) * cell, py = (cy + MoonTerrain.unit(seed + 2)) * cell,
                            pz = (cz + MoonTerrain.unit(seed + 3)) * cell;
                    double len = Math.sqrt(px * px + py * py + pz * pz);
                    if (Math.abs(len - radius) > cell / 4) continue;
                    double k = radius / len;
                    px *= k;
                    py *= k;
                    pz *= k;
                    double vr = 3000 + 4000 * MoonTerrain.unit(seed + 4);
                    double dx = x - px, dy = y - py, dz = z - pz;
                    double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
                    if (d >= vr) continue;
                    double t = d / vr, top = Math.min(0.035 * vr, 230);
                    double v = top * Math.pow(1 - t, 1.6);
                    // lava-flow ridges down the flanks
                    v *= 1 + 0.06 * noise(x, y, z, 220, 51.1) * (1 - t);
                    if (t < 0.07) v -= top * 0.22 * Math.pow(1 - t / 0.07, 0.5); // caldera
                    sum += v;
                }
        return sum;
    }
}
