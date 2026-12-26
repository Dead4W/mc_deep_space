package dev.dead4w.deepspace.dh;

import dev.dead4w.deepspace.planet.Planet;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * Distant Horizons' frame on a planet: longitude unwrapped across the x seam. Crossing the seam moves the player by a
 * whole circumference; DH would then rebuild its whole LOD tree around the new place. In this frame the player keeps
 * moving smoothly: DH is given the player's and the camera's x plus {@link #offset()}, a multiple of the
 * circumference, and the chunks it reads near the player are placed at their image beside the player. The terrain
 * is the same there (the generator samples the sphere, so it is periodic in x).
 * <p>
 * A pole crossing turns the map round, which a shift cannot follow: there the frame starts again at the map, and DH reloads.
 * <p>
 * Written on the client thread ({@link #follow}); read from DH's threads, the integrated server's included.
 */
public final class DhFrame {
    private DhFrame() {}

    private static volatile @Nullable ResourceKey<Level> dimension;
    private static volatile int offset;
    /** The player's x in this frame. */
    private static volatile double frameX;
    private static double lastX;

    /** Blocks to add to x for DH; 0 off planets. */
    public static int offset() {
        return offset;
    }

    /** Follows the player at x in dimension {@code dim} (null: no player). Client thread. */
    public static void follow(@Nullable ResourceKey<Level> dim, double x) {
        Planet p = dim == null ? null : Planet.of(dim);
        if (p == null || dim != dimension) {
            dimension = p == null ? null : dim;
            offset = 0;
        } else {
            double c = p.circumference(), dx = x - lastX;
            if (Math.abs(dx) > c / 4) {
                // across the x seam the map jumps by whole circumferences; over a pole by half of one
                long laps = Math.round(dx / c);
                offset = Math.abs(dx - laps * c) < c / 4 ? (int) (offset - laps * c) : 0;
            }
        }
        lastX = x;
        frameX = x + offset;
    }

    /**
     * The min block x at which DH keeps a chunk of {@code level} whose min block x is {@code minX}: its image nearest
     * the player when that is within a quarter of the circumference, else where it is.
     */
    public static int chunkX(ResourceKey<Level> level, int minX) {
        if (level != dimension) return minX;
        Planet p = Planet.of(level);
        if (p == null) return minX;
        int c = p.circumference();
        double player = frameX;
        long laps = Math.round((player - minX) / c);
        if (laps == 0) return minX;
        long x = minX + laps * c;
        return Math.abs(x - player) < c / 4.0 && Math.abs(x) < Integer.MAX_VALUE / 2 ? (int) x : minX;
    }
}
