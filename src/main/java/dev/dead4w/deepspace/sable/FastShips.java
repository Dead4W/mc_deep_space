package dev.dead4w.deepspace.sable;

import dev.dead4w.deepspace.planet.SpaceChunks;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import org.joml.Vector3d;

/**
 * A ship flying fast through empty space does not load the chunks it passes. Sable loads them under a ship someone
 * flies, at once and on the main thread, and holds each for a second: at 100 000 blocks/s that was 20 000 chunks of
 * nothing and ticks of 80 ms. The ship is out of such a chunk before the next tick, so nothing in it is ever met.
 */
public final class FastShips {
    private FastShips() {}

    /** Blocks a tick: past the chunks a ship's own ones bring with them, so the next tick's are never loaded ahead. */
    public static final double FAST = 64;

    private static ServerSubLevel last;
    private static long lastTime;
    private static boolean lastAnswer;

    /** No chunks for this ship now. Server thread; worked out once a tick per ship (asked for every chunk under it). */
    public static boolean chunkless(ServerSubLevel ship) {
        long now = ship.getLevel().getGameTime();
        if (ship != last || now != lastTime) {
            last = ship;
            lastTime = now;
            lastAnswer = SpaceChunks.emptyTerrain(ship.getLevel()) && fast(ship) && !carries(ship);
        }
        return lastAnswer;
    }

    public static void clear() {
        last = null;
    }

    private static boolean fast(ServerSubLevel ship) {
        RigidBodyHandle h = RigidBodyHandle.of(ship);
        double perSecond = FAST * 20;
        return h != null && h.isValid() && h.getLinearVelocity(new Vector3d()).lengthSquared() > perSecond * perSecond;
    }

    /** Mobs, items and the like on deck are in the world, not in the ship's plot: without chunks they would be put away. */
    private static boolean carries(ServerSubLevel ship) {
        ServerLevel level = ship.getLevel();
        BoundingBox3dc b = ship.boundingBox();
        AABB now = new AABB(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()).inflate(3);
        // they may not have been carried along yet this tick
        Vector3d back = new Vector3d(ship.lastPose().position()).sub(ship.logicalPose().position());
        return aboard(level, now) || aboard(level, now.move(back.x, back.y, back.z));
    }

    private static boolean aboard(ServerLevel level, AABB box) {
        return !level.getEntities((net.minecraft.world.entity.Entity) null, box,
                e -> !(e instanceof Player) && Sable.HELPER.getContaining(level, e.blockPosition()) == null).isEmpty();
    }
}
