package dev.dead4w.deepspace.planet;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * How far the making of the planets' maps has come (at server start, {@link PlanetTiles}): read by the loading
 * screen of a single player game (the server runs in the same game) and logged on a dedicated server.
 */
public final class GenProgress {
    private GenProgress() {}

    private record Count(AtomicInteger done, int total) {}

    private static final Map<ResourceKey<Level>, Count> PLANETS = new ConcurrentHashMap<>();
    /** The maps are all made (or were on disk). */
    private static volatile boolean finished;

    static void begin(Planet p, int total) {
        PLANETS.put(p.dimension(), new Count(new AtomicInteger(), total));
    }

    static void step(Planet p) {
        Count c = PLANETS.get(p.dimension());
        if (c != null) c.done.incrementAndGet();
    }

    static void finish() {
        finished = true;
    }

    static void reset() {
        PLANETS.clear();
        finished = false;
    }

    /** {done, total} tiles of a planet's map, or null before it is begun. */
    public static int @Nullable [] of(Planet p) {
        Count c = PLANETS.get(p.dimension());
        return c == null ? null : new int[]{c.done.get(), c.total};
    }

    public static boolean finished() {
        return finished;
    }
}
