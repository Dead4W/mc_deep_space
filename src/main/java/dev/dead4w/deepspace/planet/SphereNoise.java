package dev.dead4w.deepspace.planet;

import com.mojang.serialization.MapCodec;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.synth.BlendedNoise;
import net.minecraft.world.level.levelgen.synth.ImprovedNoise;
import net.minecraft.world.level.levelgen.synth.PerlinNoise;

/**
 * Makes a noise router seamless on a {@link Planet}: every noise is sampled at the block's point in 3D space,
 * not at its map coordinates. A noise read as N(a·x, b·y, a·z) becomes N(n·(R·a + y·b)), n the unit normal of
 * the column: locally the same scales (sideways a, up b), but one value per point of the globe, so it loops in x
 * and matches across the poles. 2D noises (b = 0) stay 2D (depend on x, z only), so the router's caches work.
 */
public final class SphereNoise implements DensityFunction.Visitor {
    private final Planet planet;
    private final double r;

    public SphereNoise(Planet planet) {
        this.planet = planet;
        this.r = planet.mapRadius();
    }

    @Override
    public DensityFunction apply(DensityFunction f) {
        if (f instanceof DensityFunctions.Noise n) return new Noise(this, n.noise(), n.xzScale(), n.yScale());
        if (f instanceof DensityFunctions.ShiftedNoise s)
            return new Shifted(this, s.shiftX(), s.shiftY(), s.shiftZ(), s.xzScale(), s.yScale(), s.noise());
        if (f instanceof DensityFunctions.ShiftA a) return new Shift(this, a.offsetNoise(), 0);
        if (f instanceof DensityFunctions.ShiftB b) return new Shift(this, b.offsetNoise(), 1);
        if (f instanceof DensityFunctions.Shift s) return new Shift(this, s.offsetNoise(), 2);
        if (f instanceof DensityFunctions.WeirdScaledSampler w) return new Weird(this, w.input(), w.noise(), w.rarityValueMapper());
        if (f instanceof BlendedNoise b) return new Blended(this, b);
        return f;
    }

    /** n·(R·a + y·b) into out. */
    double[] point(DensityFunction.FunctionContext c, double a, double b, double[] out) {
        planet.normal(c.blockX(), c.blockZ(), out);
        double s = r * a + c.blockY() * b;
        out[0] *= s;
        out[1] *= s;
        out[2] *= s;
        return out;
    }

    private static final ThreadLocal<double[]> TMP = ThreadLocal.withInitial(() -> new double[3]);

    private static <T extends DensityFunction> KeyDispatchDataCodec<T> codec(T self) {
        return KeyDispatchDataCodec.of(MapCodec.unit(self));
    }

    record Noise(SphereNoise s, NoiseHolder noise, double xz, double y) implements DensityFunction {
        @Override
        public double compute(FunctionContext c) {
            double[] p = s.point(c, xz, y, TMP.get());
            return noise.getValue(p[0], p[1], p[2]);
        }

        @Override
        public void fillArray(double[] array, ContextProvider ctx) {
            ctx.fillAllDirectly(array, this);
        }

        @Override
        public DensityFunction mapAll(Visitor v) {
            return v.apply(new Noise(s, v.visitNoise(noise), xz, y));
        }

        @Override public double minValue() { return -maxValue(); }
        @Override public double maxValue() { return noise.maxValue(); }
        @Override public KeyDispatchDataCodec<? extends DensityFunction> codec() { return SphereNoise.codec(this); }
    }

    record Shifted(SphereNoise s, DensityFunction sx, DensityFunction sy, DensityFunction sz, double xz, double y,
                   NoiseHolder noise) implements DensityFunction {
        @Override
        public double compute(FunctionContext c) {
            double ox = sx.compute(c), oy = sy.compute(c), oz = sz.compute(c);
            double[] p = s.point(c, xz, y, TMP.get());
            return noise.getValue(p[0] + ox, p[1] + oy, p[2] + oz);
        }

        @Override
        public void fillArray(double[] array, ContextProvider ctx) {
            ctx.fillAllDirectly(array, this);
        }

        @Override
        public DensityFunction mapAll(Visitor v) {
            return v.apply(new Shifted(s, sx.mapAll(v), sy.mapAll(v), sz.mapAll(v), xz, y, v.visitNoise(noise)));
        }

        @Override public double minValue() { return -maxValue(); }
        @Override public double maxValue() { return noise.maxValue(); }
        @Override public KeyDispatchDataCodec<? extends DensityFunction> codec() { return SphereNoise.codec(this); }
    }

    /**
     * The domain-warp offsets (shift_a / shift_b / shift): offset noise at a quarter scale ×4. A and B read the
     * same noise with swapped axes to get two unrelated warps; here the 3D point's axes are rotated instead.
     */
    record Shift(SphereNoise s, NoiseHolder offset, int kind) implements DensityFunction {
        @Override
        public double compute(FunctionContext c) {
            double[] p = s.point(c, 0.25, kind == 2 ? 0.25 : 0, TMP.get());
            return switch (kind) {
                case 0 -> offset.getValue(p[0], p[1], p[2]) * 4;
                case 1 -> offset.getValue(p[2], p[0], p[1]) * 4;
                default -> offset.getValue(p[1], p[2], p[0]) * 4;
            };
        }

        @Override
        public void fillArray(double[] array, ContextProvider ctx) {
            ctx.fillAllDirectly(array, this);
        }

        @Override
        public DensityFunction mapAll(Visitor v) {
            return v.apply(new Shift(s, v.visitNoise(offset), kind));
        }

        @Override public double minValue() { return -maxValue(); }
        @Override public double maxValue() { return offset.maxValue() * 4; }
        @Override public KeyDispatchDataCodec<? extends DensityFunction> codec() { return SphereNoise.codec(this); }
    }

    /** Cave tunnels: noise at block / rarity(input). */
    record Weird(SphereNoise s, DensityFunction input, NoiseHolder noise,
                 DensityFunctions.WeirdScaledSampler.RarityValueMapper mapper) implements DensityFunction {
        @Override
        public double compute(FunctionContext c) {
            double k = mapper.mapper.get(input.compute(c));
            double[] p = s.point(c, 1 / k, 1 / k, TMP.get());
            return k * Math.abs(noise.getValue(p[0], p[1], p[2]));
        }

        @Override
        public void fillArray(double[] array, ContextProvider ctx) {
            ctx.fillAllDirectly(array, this);
        }

        @Override
        public DensityFunction mapAll(Visitor v) {
            return v.apply(new Weird(s, input.mapAll(v), v.visitNoise(noise), mapper));
        }

        @Override public double minValue() { return 0; }
        @Override public double maxValue() { return 4 * noise.maxValue(); }
        @Override public KeyDispatchDataCodec<? extends DensityFunction> codec() { return SphereNoise.codec(this); }
    }

    /** The overworld's base 3D noise; the same octave sums as {@link BlendedNoise#compute}, without the y-smear. */
    record Blended(SphereNoise s, BlendedNoise b) implements DensityFunction.SimpleFunction {
        @Override
        public double compute(FunctionContext c) {
            double[] q = s.point(c, b.xzMultiplier, b.yMultiplier, new double[3]);
            double[] m = s.point(c, b.xzMultiplier / b.xzFactor, b.yMultiplier / b.yFactor, TMP.get());
            double main = 0, k = 1;
            for (int i = 0; i < 8; i++) {
                ImprovedNoise o = b.mainNoise.getOctaveNoise(i);
                if (o != null) main += o.noise(PerlinNoise.wrap(m[0] * k), PerlinNoise.wrap(m[1] * k), PerlinNoise.wrap(m[2] * k)) / k;
                k /= 2;
            }
            double t = (main / 10 + 1) / 2;
            boolean onlyMax = t >= 1, onlyMin = t <= 0;
            double min = 0, max = 0;
            k = 1;
            for (int j = 0; j < 16; j++) {
                double x = PerlinNoise.wrap(q[0] * k), y = PerlinNoise.wrap(q[1] * k), z = PerlinNoise.wrap(q[2] * k);
                if (!onlyMax) {
                    ImprovedNoise o = b.minLimitNoise.getOctaveNoise(j);
                    if (o != null) min += o.noise(x, y, z) / k;
                }
                if (!onlyMin) {
                    ImprovedNoise o = b.maxLimitNoise.getOctaveNoise(j);
                    if (o != null) max += o.noise(x, y, z) / k;
                }
                k /= 2;
            }
            return Mth.clampedLerp(min / 512, max / 512, t) / 128;
        }

        @Override public double minValue() { return -b.maxValue; }
        @Override public double maxValue() { return b.maxValue; }
        @Override public KeyDispatchDataCodec<? extends DensityFunction> codec() { return SphereNoise.codec(this); }
    }
}
