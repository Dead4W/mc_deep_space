package dev.dead4w.deepspace.planet;

import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Mirror;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/** Local Y increases outwards. A section on either side of a cut is present in both levels. */
public final class Interior {
    private static final String PREFIX = "generic_earth_";
    static final int FLOOR = -64;
    static final int STEP = 352;
    private static final int BAND = 16;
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

    static Transfer.Rule rule(ServerLevel level, int i) {
        int core = i * STEP - depth();
        return p -> {
            if (i > 0 && p.y() >= STEP + 0.05)
                return new Transfer.Target(SpaceSectors.level(level.getServer(), key(i - 1)),
                        new Vector3d(p).sub(0, i == 1 ? STEP - FLOOR : STEP, 0), new Quaterniond());
            if (i == 0) {
                if (p.y() >= FLOOR) return null;
                // The Overworld has no lower overlap. Land on the first diggable block.
                return new Transfer.Target(SpaceSectors.level(level.getServer(), key(1)),
                        new Vector3d(p.x(), STEP, p.z()), new Quaterniond());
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
