package dev.dead4w.deepspace.dh;

import dev.dead4w.deepspace.planet.MarsTerrain;
import dev.dead4w.deepspace.planet.MoonTerrain;
import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.PlanetTiles;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;

/**
 * The surface of a planet straight from its terrain functions, without generating chunks (the idea of Instant
 * Horizons, done for our sphere-wrapped planets): the height of the ground and the biome on it at any (x, z).
 * <ul>
 * <li>Moon and Mars: their height field ({@link MoonTerrain}, {@link MarsTerrain}) is the ground: one call.</li>
 * <li>Earth: the climate's {@code depth} gives a first guess (as {@code PlanetTiles}), then the router's
 * {@code finalDensity} is walked from there in steps of 8 to the first air above ground and halved down to the block.
 * Overhangs and caves open to the sky are missed: the top of the ground is what a far view needs.</li>
 * </ul>
 * Thread-safe: the same pure calls world generation makes.
 */
public final class LodSampler {
    final ServerLevel level;
    final Planet planet;
    final int minY, maxY, sea;
    final boolean water;
    private final DensityFunction density;
    private final DensityFunction terrain;
    private final BiomeSource source;
    private final Climate.Sampler sampler;

    public LodSampler(ServerLevel level, Planet planet) {
        this.level = level;
        this.planet = planet;
        var chunks = level.getChunkSource();
        var rs = chunks.randomState();
        this.density = rs.router().finalDensity();
        this.source = chunks.getGenerator().getBiomeSource();
        this.sampler = rs.sampler();
        this.minY = level.getMinBuildHeight();
        this.maxY = level.getMaxBuildHeight();
        int seaLevel = planet.seaLevel();
        boolean fluid = planet.water();
        if (chunks.getGenerator() instanceof NoiseBasedChunkGenerator g) {
            seaLevel = g.generatorSettings().value().seaLevel();
            fluid &= !g.generatorSettings().value().defaultFluid().isAir();
        }
        this.sea = seaLevel;
        this.water = fluid;
        // our terrain function, wherever other mods' wrappers put it in the tree
        DensityFunction[] found = new DensityFunction[1];
        rs.router().initialDensityWithoutJaggedness().mapAll(f -> {
            if (f instanceof MoonTerrain || f instanceof MarsTerrain) found[0] = f;
            return f;
        });
        this.terrain = found[0];
    }

    /** Whether the ground is one cheap call ({@link #height}): then every column is sampled, no upsampling. */
    public boolean analytic() {
        return terrain != null;
    }

    /** The y of the top solid block of the ground at (x, z). */
    public int height(int x, int z) {
        long real = planet.column(x, z);
        x = ChunkPos.getX(real);
        z = ChunkPos.getZ(real);
        if (terrain instanceof MoonTerrain t) return clampY((int) Math.ceil(t.height(x, z)) - 1);
        if (terrain instanceof MarsTerrain t) return clampY((int) Math.ceil(t.height(x, z)) - 1);
        return refine(x, z, guess(x, z));
    }

    /** First guess from the climate: depth 0 is the base height, 1 is 128 blocks below it. */
    private int guess(int x, int z) {
        if (source instanceof MultiNoiseBiomeSource) {
            return clampY(PlanetTiles.baseHeight(sampler, QuartPos.fromBlock(x), sea, QuartPos.fromBlock(z)));
        }
        return sea;
    }

    private boolean solid(int x, int y, int z) {
        return density.compute(new DensityFunction.SinglePointContext(x, y, z)) > 0;
    }

    /** How far above found air we look for more ground (a cave or a gap under an overhang, not the sky). */
    private static final int ABOVE = 40;

    /**
     * From the guess, the top solid block: up in steps of 8 to air (or down to ground), then halved to the block.
     * Air found while climbing may be a cave: if there is ground again within {@link #ABOVE}, the climb goes on.
     */
    private int refine(int x, int z, int y) {
        int lo, hi; // lo solid, hi air
        if (solid(x, y, z)) {
            lo = y;
            hi = y + 8;
            while (true) {
                while (hi < maxY && solid(x, hi, z)) {
                    lo = hi;
                    hi += 8;
                }
                if (hi >= maxY) {
                    hi = maxY; // exclusive air sentinel, refine the last partial step
                    break;
                }
                int again = -1;
                for (int k = hi + 8; k <= hi + ABOVE && k < maxY; k += 8)
                    if (solid(x, k, z)) {
                        again = k;
                        break;
                    }
                if (again < 0) break;
                lo = again;
                hi = again + 8;
            }
        } else {
            hi = y;
            lo = y - 8;
            while (lo > minY && !solid(x, lo, z)) {
                hi = lo;
                lo -= 8;
            }
            lo = Math.max(lo, minY);
        }
        while (hi - lo > 1) {
            int mid = lo + (hi - lo) / 2; // both heights can be negative
            if (solid(x, mid, z)) lo = mid;
            else hi = mid;
        }
        return lo;
    }

    /** The biome at the surface (y): at least sea level, so an ocean floor reads as ocean, not as a cave biome. */
    public Holder<Biome> biome(int x, int y, int z) {
        long real = planet.column(x, z);
        x = ChunkPos.getX(real);
        z = ChunkPos.getZ(real);
        return source.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(Math.max(y, sea)), QuartPos.fromBlock(z), sampler);
    }

    private int clampY(int y) {
        return Math.max(minY, Math.min(maxY - 1, y));
    }
}
