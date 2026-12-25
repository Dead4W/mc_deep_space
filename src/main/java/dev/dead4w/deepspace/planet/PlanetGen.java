package dev.dead4w.deepspace.planet;

import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.NoiseRouter;

/** Glue between the chunk map (knows the dimension) and the random state (builds the noise router). */
public final class PlanetGen {
    /** Set while a level's {@code RandomState} is being created. */
    public static final ThreadLocal<ResourceKey<Level>> BUILDING = new ThreadLocal<>();

    private PlanetGen() {}

    public static NoiseRouter wrap(NoiseRouter router) {
        ResourceKey<Level> dim = BUILDING.get();
        Planet planet = dim == null ? null : Planet.of(dim);
        if (planet == null || Planet.isOrbit(dim) || Boolean.getBoolean("deep_space.flatWorld")) return router; // flag: perf comparison
        DeepSpace.LOG.info("Planet generation for {}: map {} x {} blocks", dim.location(), planet.circumference(), planet.mapHeight());
        return router.mapAll(new SphereNoise(planet));
    }
}
