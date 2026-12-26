package dev.dead4w.deepspace.planet;

import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/** Local Y increases outwards. A section on either side of a cut is present in both levels. */
public final class Interior {
    private static final String PREFIX = "generic_earth_";
    public static final int FLOOR = -64;
    public static final int STEP = 352;
    public static final int BAND = 16;
    private static final Planet EARTH = Planet.OVERWORLD;

    private Interior() {}

    public static int index(ResourceKey<Level> key) {
        if (key == Level.OVERWORLD) return 0;
        var id = key.location();
        String path = id.getPath();
        if (!id.getNamespace().equals(DeepSpace.MOD_ID) || !path.startsWith(PREFIX)) return -1;
        try {
            int i = Integer.parseInt(path, PREFIX.length(), path.length(), 10);
            return i > 0 && i <= 475 && path.charAt(PREFIX.length()) >= '1' && path.charAt(PREFIX.length()) <= '9' ? i : -1;
        } catch (NumberFormatException ex) {
            return -1;
        }
    }

    static ResourceKey<Level> key(int i) {
        return i == 0 ? Level.OVERWORLD : ResourceKey.create(Registries.DIMENSION, DeepSpace.id(PREFIX + i));
    }

    // Round the radius to a pair of sections so the final two overlap bands never intersect.
    static int depth() {
        return 32 * (int)Math.round((EARTH.mapRadius() - EARTH.seaLevel() + FLOOR) / 32);
    }

    /** Heights just below the floor of the surface level. It has no blocks there: reads and edits go to layer one. */
    public static boolean under(Level level, int y) {
        return y < FLOOR && y >= FLOOR - BAND && level.dimension() == Level.OVERWORLD;
    }

    /** Whether a move between two layers is the plain step from one to the other: not when rock raised it, {@link #landing}. */
    static boolean level(Level from, Level to, net.minecraft.world.phys.Vec3 shift) {
        int a = index(from.dimension()), b = index(to.dimension());
        if (a < 0 || b < 0 || Math.abs(a - b) != 1) return false;
        int step = Math.min(a, b) == 0 ? STEP - FLOOR : STEP;
        return shift.distanceToSqr(0, b > a ? step : -step, 0) < 1e-6;
    }

    /** How deep blocks can be read in this level. */
    public static int lowest(Level level, int floor) {
        return level.dimension() == Level.OVERWORLD ? floor - BAND : floor;
    }

    private static BlockPos below(BlockPos pos) {
        return pos.above(STEP - FLOOR);
    }

    private static @Nullable ServerLevel resident(ServerLevel surface, BlockPos pos) {
        var lower = surface.getServer().getLevel(key(1));
        if (lower == null) return null;
        var real = SeamView.canonical(lower, pos);
        if (real == null) real = pos;
        return lower.getChunkSource().getChunkNow(real.getX() >> 4, real.getZ() >> 4) == null ? null : lower;
    }

    /** The block {@link #under} the surface level. Never loads a chunk: until it is there the rock is whole. */
    public static BlockState read(ServerLevel surface, BlockPos pos) {
        var lower = resident(surface, pos);
        return lower == null ? Blocks.DEEPSLATE.defaultBlockState() : lower.getBlockState(below(pos));
    }

    public static @Nullable net.minecraft.world.level.block.entity.BlockEntity entity(ServerLevel surface, BlockPos pos) {
        var lower = resident(surface, pos);
        return lower == null ? null : lower.getBlockEntity(below(pos));
    }

    public static boolean write(ServerLevel surface, BlockPos pos, BlockState state, int flags, int depth) {
        var lower = resident(surface, pos);
        return lower != null && lower.setBlock(below(pos), state, flags, depth);
    }

    /** Where feet at height y (of layer one) stand: not inside rock that the client did not know of. */
    private static double landing(ServerLevel lower, double x, double y, double z) {
        var pos = BlockPos.containing(x, y, z);
        var real = SeamView.canonical(lower, pos);
        if (real == null) real = pos;
        LevelChunk chunk = lower.getChunkSource().getChunkNow(real.getX() >> 4, real.getZ() >> 4);
        if (chunk == null) return STEP;
        while (pos.getY() < STEP && chunk.getBlockState(real).isCollisionShapeFullBlock(lower, real)) {
            pos = pos.above();
            real = real.above();
            y = pos.getY();
        }
        return y;
    }

    static Transfer.Rule rule(ServerLevel level, int i) {
        int core = i * STEP - depth();
        return p -> {
            if (i > 0 && p.y() >= STEP + 0.05)
                return new Transfer.Target(SpaceSectors.level(level.getServer(), key(i - 1)),
                        new Vector3d(p).sub(0, i == 1 ? STEP - FLOOR : STEP, 0), new Quaterniond());
            if (i == 0) {
                if (p.y() >= FLOOR) return null;
                var lower = SpaceSectors.level(level.getServer(), key(1));
                return new Transfer.Target(lower,
                        new Vector3d(p.x(), landing(lower, p.x(), p.y() + STEP - FLOOR, p.z()), p.z()), new Quaterniond());
            }
            if (p.y() >= Math.max(core, 0)) return null;
            if (core < 0)
                return new Transfer.Target(SpaceSectors.level(level.getServer(), key(i + 1)),
                        new Vector3d(p).add(0, STEP, 0), new Quaterniond());
            return new Transfer.Target(level, new Vector3d(EARTH.wrapX(p.x() + EARTH.halfC()),
                    2 * core - p.y(), -p.z()), new Quaterniond().rotationX(Math.PI));
        };
    }

    private static final ThreadLocal<Boolean> COPYING = ThreadLocal.withInitial(() -> false);

    public static void mirror(ServerLevel level, BlockPos pos) {
        if (level.dimension() == Level.OVERWORLD && pos.getY() >= FLOOR + BAND) return;
        int i = index(level.dimension());
        if (i < 0 || COPYING.get() || Math.abs((long)pos.getX()) > 10000000) return;
        int y = pos.getY();
        if (i == 1 && y >= STEP - BAND && y < STEP) return;
        int core = i * STEP - depth();
        BlockPos target;
        int next;
        if (i > 0 && y >= STEP - BAND) {
            next = i - 1;
            target = pos.below(i == 1 ? STEP - FLOOR : STEP);
        } else if (i == 0 || core < 0 && y < BAND && y >= -BAND) {
            next = i + 1;
            target = pos.above(i == 0 ? STEP - FLOOR : STEP);
        } else if (core >= 0 && y >= core - BAND && y < core + BAND) {
            next = i;
            target = new BlockPos((int)EARTH.wrapX(pos.getX() + EARTH.halfC()), 2 * core - 1 - y, -1 - pos.getZ());

        } else return;
        COPYING.set(true);
        try {
            var state = level.getBlockState(pos);
            if (next == i) state = state.mirror(Mirror.LEFT_RIGHT);
            SpaceSectors.level(level.getServer(), key(next)).setBlock(target, state, 2 | 16);
        } finally {
            COPYING.remove();
        }
    }
}
