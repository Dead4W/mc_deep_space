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
 * Space in frames and sectors (PLAN.md 6.3).
 * <p>
 * <b>Frames.</b> The bodies move fast (the Moon ≈ 100 blocks/tick round the Overworld, the Overworld ≈ 2 800 round
 * the sun), so space is cut as in KSP: within a body's sphere of influence ({@link Planet#soi}) space is that body's,
 * from its centre and not turning, and the body stands still in it; the others go round. Outside every sphere it is
 * the sun's. Crossing into another sphere a thing keeps its position and its velocity as it was in the frame it left
 * (not physical, but whoever comes from afar can land).
 * <p>
 * <b>Sectors.</b> Each frame is cut into levels of 1 000 000 × 1 000 000 blocks: {@code deep_space:space_<x>_<z>}
 * for the sun's (sector 0_0 holds the sun) and {@code deep_space:space_<body>_<x>_<z>} for a body's (0_0 holds the
 * body). Inside a sector positions stay within ±500 000 of its centre, so ship physics (Sable's Rapier works in single
 * precision) stays exact to ~3 cm; whatever crosses the edge is carried over to the next sector without a break.
 * y is not cut into sectors.
 * <p>
 * <b>Global</b> positions ({@link Planet#toSpace}, planet centres, asteroids) count from the sun now; a sector's own
 * positions are global minus its {@link #offset} (the frame's body where it is now, plus the sector's place). Pure
 * functions of the level's name and the clock: the client uses them too.
 */
public final class Space {
    private Space() {}

    public static final int SECTOR = 1_000_000, HALF = SECTOR / 2;
    /** Past the edge by this much before being carried over (and landing this far inside), so nothing bounces. */
    public static final int MARGIN = 64;
    /** A sphere of influence one is in is left only this much past its edge (so nothing goes back and forth). */
    static final double KEEP = 1.02;
    private static final String PREFIX = "space_";

    /** A sector: the frame's body (null: the sun's) and its place. */
    public record Sector(@Nullable Planet frame, int ix, int iz) {}

    private static final Sector NONE = new Sector(null, Integer.MIN_VALUE, Integer.MIN_VALUE);
    private static final Map<ResourceKey<Level>, Sector> PARSED = new ConcurrentHashMap<>();

    public static ResourceKey<Level> key(@Nullable Planet frame, int ix, int iz) {
        String path = PREFIX + (frame == null ? "" : frame.name() + "_") + ix + "_" + iz;
        return ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath(DeepSpace.MOD_ID, path));
    }

    /** A sector of the sun's space. */
    public static ResourceKey<Level> key(int ix, int iz) {
        return key(null, ix, iz);
    }

    /** The sector holding the sun: always there (a data pack dimension), the template of the others. */
    public static final ResourceKey<Level> SUN = key(0, 0);

    private static Sector parse(ResourceKey<Level> k) {
        return PARSED.computeIfAbsent(k, key -> {
            ResourceLocation l = key.location();
            if (!l.getNamespace().equals(DeepSpace.MOD_ID) || !l.getPath().startsWith(PREFIX)) return NONE;
            String[] s = l.getPath().substring(PREFIX.length()).split("_");
            Planet frame = null;
            if (s.length == 3) {
                frame = Planet.named(s[0]);
                if (frame == null) return NONE;
            } else if (s.length != 2) return NONE;
            try {
                return new Sector(frame, Integer.parseInt(s[s.length - 2]), Integer.parseInt(s[s.length - 1]));
            } catch (NumberFormatException e) {
                return NONE;
            }
        });
    }

    public static boolean is(@Nullable ResourceKey<Level> k) {
        return k != null && parse(k) != NONE;
    }

    public static boolean is(Level level) {
        return is(level.dimension());
    }

    /** The body whose space a sector is (null: the sun's, or not space). */
    public static @Nullable Planet frame(ResourceKey<Level> k) {
        return parse(k).frame();
    }

    public static int ix(ResourceKey<Level> k) {
        return parse(k).ix();
    }

    public static int iz(ResourceKey<Level> k) {
        return parse(k).iz();
    }

    /** Index of the sector a coordinate (x or z, from the frame's centre) falls in. */
    public static int index(double local) {
        return (int) Math.floor((local + HALF) / SECTOR);
    }

    /** Global position of a frame's centre now: its body, or the sun. */
    public static Vector3d origin(@Nullable Planet frame) {
        return frame == null ? new Vector3d() : frame.center();
    }

    /** The sector of frame {@code frame} a global position falls in. */
    public static ResourceKey<Level> sectorOf(@Nullable Planet frame, Vector3dc global) {
        Vector3d d = new Vector3d(global).sub(origin(frame));
        return key(frame, index(d.x), index(d.z));
    }

    /** Global position of a sector's centre now; null for a level that is not space. */
    public static @Nullable Vector3d offset(ResourceKey<Level> k) {
        Sector s = parse(k);
        return s == NONE ? null : origin(s.frame()).add((double) s.ix() * SECTOR, 0, (double) s.iz() * SECTOR);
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

    /**
     * Whose space a global position is in, for something now in {@code now}'s: the innermost sphere of influence
     * holding it. The spheres {@code now} is in are left only a little past their edge ({@link #KEEP}).
     */
    public static @Nullable Planet frameAt(Vector3dc global, @Nullable Planet now) {
        return frameAt(global, now, Planet.time());
    }

    /** {@link #frameAt(Vector3dc, Planet)} at day time {@code time} (the bodies where they are then). */
    public static @Nullable Planet frameAt(Vector3dc global, @Nullable Planet now, double time) {
        Planet f = null;
        outer:
        while (true) {
            for (Planet c : Planet.children(f)) {
                double r = c.soi() * (now != null && now.within(c) ? KEEP : 1);
                if (c.centerAt(time).distanceSquared(global) < r * r) {
                    f = c;
                    continue outer;
                }
            }
            return f;
        }
    }
}
