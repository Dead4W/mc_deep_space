package dev.dead4w.deepspace.api;

import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

/**
 * What other mods plug into Deep Space. Set these during mod construction or common setup.
 */
public final class DeepSpaceHooks {
    private DeepSpaceHooks() {}

    /** Extra gravity at a point of a level (blocks/s², world frame), e.g. artificial gravity generators. */
    @FunctionalInterface
    public interface GravitySource {
        /** Adds the gravity at {@code pos} to {@code out}. */
        void add(Level level, Vector3dc pos, Vector3d out);

        /** Whether the level has any field at all (cheap check before {@link #add}). */
        default boolean any(Level level) {
            return true;
        }
    }

    /**
     * One kind of ore vein in asteroids: chosen with {@code weight} among all; a {@code thin} ore fills only the
     * core of its veins.
     */
    public record AsteroidOre(int weight, Supplier<BlockState> block, boolean thin) {}

    private static final List<GravitySource> GRAVITY = new CopyOnWriteArrayList<>();
    private static final List<AsteroidOre> ORES = new CopyOnWriteArrayList<>(List.of(
            new AsteroidOre(30, Blocks.IRON_ORE::defaultBlockState, false),
            new AsteroidOre(20, Blocks.PACKED_ICE::defaultBlockState, false)));

    public static void addGravitySource(GravitySource s) {
        GRAVITY.add(s);
    }

    /** Extra (non-planet) gravity at {@code pos}, or null if there is none in the level. */
    public static Vector3d extraGravity(Level level, Vector3dc pos) {
        Vector3d out = null;
        for (GravitySource s : GRAVITY)
            if (s.any(level)) s.add(level, pos, out == null ? out = new Vector3d() : out);
        return out;
    }

    /** Adds an ore to asteroid veins (iron 30 and ice 20 are there from the start). */
    public static void addAsteroidOre(AsteroidOre ore) {
        ORES.add(ore);
    }

    public static List<AsteroidOre> asteroidOres() {
        return ORES;
    }
}
