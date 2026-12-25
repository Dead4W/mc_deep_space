package dev.dead4w.deepspace.planet;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;

import java.util.stream.Stream;

/**
 * Biome by latitude on a planet (PLAN.md 6.3 S6), {@code deep_space:latitude}: {@code polar} beyond {@code polar_latitude}
 * (a wavy edge, so the caps are not perfect circles), {@code main} elsewhere. Used for the Martian ice caps.
 */
public final class LatitudeBiomeSource extends BiomeSource {
    public static final MapCodec<LatitudeBiomeSource> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            ResourceKey.codec(Registries.DIMENSION).fieldOf("planet").forGetter(s -> s.planet),
            Biome.CODEC.fieldOf("main").forGetter(s -> s.main),
            Biome.CODEC.fieldOf("polar").forGetter(s -> s.polar),
            Codec.floatRange(0, 90).fieldOf("polar_latitude").forGetter(s -> s.polarLatitude)).apply(i, LatitudeBiomeSource::new));

    private final ResourceKey<Level> planet;
    private final Holder<Biome> main, polar;
    private final float polarLatitude;

    public LatitudeBiomeSource(ResourceKey<Level> planet, Holder<Biome> main, Holder<Biome> polar, float polarLatitude) {
        this.planet = planet;
        this.main = main;
        this.polar = polar;
        this.polarLatitude = polarLatitude;
    }

    @Override
    protected MapCodec<? extends BiomeSource> codec() {
        return CODEC;
    }

    @Override
    protected Stream<Holder<Biome>> collectPossibleBiomes() {
        return Stream.of(main, polar);
    }

    @Override
    public Holder<Biome> getNoiseBiome(int qx, int qy, int qz, Climate.Sampler sampler) {
        Planet p = Planet.of(planet);
        if (p == null) return main;
        int c = p.circumference();
        double x = QuartPos.toBlock(qx), z = QuartPos.toBlock(qz);
        double lat = Math.abs(Math.toDegrees(p.latitude(z)));
        if (lat > 90) lat = 180 - lat; // past the pole: the same ground from the other side
        double lon = 2 * Math.PI * x / c;
        double edge = polarLatitude + 2.5 * Math.sin(5 * lon + (z < 0 ? 1.3 : 4.1)) + 1.2 * Math.sin(13 * lon + 0.7);
        return lat >= edge ? polar : main;
    }
}
