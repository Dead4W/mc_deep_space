package dev.dead4w.deepspace.planet;

import dev.dead4w.deepspace.DeepSpace;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * Space in sectors (PLAN.md 6.3): one level {@code deep_space:space_<x>_<z>} per 1 000 000 × 1 000 000 square of the
 * solar plane, indexed from the sun (sector 0_0 holds it). Inside a sector positions stay within ±500 000 of its
 * centre, so ship physics (Sable's Rapier works in single precision) stays exact to ~3 cm; whatever crosses the
 * edge is carried over to the next sector without a break. y is not cut into sectors.
 *
 * <p><b>Global</b> space positions ({@link Planet#toSpace}, planet centres, asteroids) count from the sun; a
 * sector's own positions are global minus its {@link #offset}. Pure functions of the level's name: the client uses
 * them too.
 */
public final class Space {
    private Space() {}

    public static final int SECTOR = 1_000_000, HALF = SECTOR / 2;
    /** Past the edge by this much before being carried over (and landing this far inside), so nothing bounces. */
    public static final int MARGIN = 64;
    private static final String PREFIX = "space_";
    private static final long NONE = Long.MIN_VALUE;
    private static final Map<ResourceKey<Level>, Long> PARSED = new ConcurrentHashMap<>();

    public static ResourceKey<Level> key(int ix, int iz) {
        return ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath(DeepSpace.MOD_ID, PREFIX + ix + "_" + iz));
    }

    /** The sector holding the sun: always there (a data pack dimension), the template of the others. */
    public static final ResourceKey<Level> SUN = key(0, 0);

    /** Sector of a level as {@code ix << 32 | iz}, or {@link #NONE}. */
    private static long parse(ResourceKey<Level> k) {
        return PARSED.computeIfAbsent(k, key -> {
            ResourceLocation l = key.location();
            if (!l.getNamespace().equals(DeepSpace.MOD_ID) || !l.getPath().startsWith(PREFIX)) return NONE;
            String[] s = l.getPath().substring(PREFIX.length()).split("_");
            if (s.length != 2) return NONE;
            try {
                return pack(Integer.parseInt(s[0]), Integer.parseInt(s[1]));
            } catch (NumberFormatException e) {
                return NONE;
            }
        });
    }

    private static long pack(int ix, int iz) {
        return (long) ix << 32 | (iz & 0xFFFFFFFFL);
    }

    public static boolean is(@Nullable ResourceKey<Level> k) {
        return k != null && parse(k) != NONE;
    }

    public static boolean is(Level level) {
        return is(level.dimension());
    }

    public static int ix(ResourceKey<Level> k) {
        return (int) (parse(k) >> 32);
    }

    public static int iz(ResourceKey<Level> k) {
        return (int) parse(k);
    }

    /** Index of the sector a global coordinate (x or z) falls in. */
    public static int index(double global) {
        return (int) Math.floor((global + HALF) / SECTOR);
    }

    /** The sector a global position falls in. */
    public static ResourceKey<Level> sectorOf(Vector3dc global) {
        return key(index(global.x()), index(global.z()));
    }

    /** Global position of a sector's centre; null for a level that is not space. */
    public static @Nullable Vector3d offset(ResourceKey<Level> k) {
        long s = parse(k);
        return s == NONE ? null : new Vector3d((double) (int) (s >> 32) * SECTOR, 0, (double) (int) s * SECTOR);
    }

    /** Global position of a sector position ({@code local} unchanged if the level is not space). */
    public static Vector3d toGlobal(ResourceKey<Level> k, Vector3dc local) {
        Vector3d o = offset(k);
        return o == null ? new Vector3d(local) : o.add(local);
    }

    public static Vector3d toGlobal(ResourceKey<Level> k, double x, double y, double z) {
        return toGlobal(k, new Vector3d(x, y, z));
    }

    /** Position in sector {@code k} of a global position. */
    public static Vector3d toLocal(ResourceKey<Level> k, Vector3dc global) {
        Vector3d o = offset(k);
        return o == null ? new Vector3d(global) : new Vector3d(global).sub(o);
    }

    /** Past the sector's edge (by more than {@link #MARGIN}): belongs to the next sector. */
    public static boolean outside(double localX, double localZ) {
        return Math.abs(localX) > HALF + MARGIN || Math.abs(localZ) > HALF + MARGIN;
    }
}
