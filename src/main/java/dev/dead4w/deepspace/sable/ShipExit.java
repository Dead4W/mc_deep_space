package dev.dead4w.deepspace.sable;

import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

public final class ShipExit {
    private ShipExit() {}

    /** The player stands upright in world space even if the cockpit is upside down. */
    public static Vec3 find(ServerPlayer player, Entity seat, ServerSubLevel ship, boolean space) {
        var pose = ship.logicalPose();
        Vec3 origin = Vec3.atCenterOf(seat.blockPosition());
        Vec3 vanilla = pose.transformPositionInverse(player.position());
        if (vanilla.distanceToSqr(origin) < 16 && clear(player, ship, vanilla, space)) return vanilla;

        Vec3 reachable = reachable(player, ship, seat.blockPosition(), space);
        if (reachable != null) return reachable;
        // Search around the seat without requiring a floor in zero gravity.
        for (BlockPos pos : BlockPos.withinManhattan(seat.blockPosition(), 6, 6, 6)) {
            Vec3 feet = Vec3.atBottomCenterOf(pos);
            if (space) feet = feet.add(0, 0.1, 0);
            if (clear(player, ship, feet, space)) return feet;
        }
        return null;
    }

    // Walk out from the seat through open blocks only. The nearest clear block by straight-line
    // distance can lie under the deck, sealed off from the cockpit. Prefer standing on a floor.
    private static Vec3 reachable(ServerPlayer player, ServerSubLevel ship, BlockPos start, boolean space) {
        var level = player.level();
        var queue = new java.util.ArrayDeque<BlockPos>();
        var seen = new java.util.HashSet<BlockPos>();
        Vec3 floating = null;
        int floatingDepth = 0;
        queue.add(start);
        seen.add(start);
        while (!queue.isEmpty() && seen.size() < 4096) {
            BlockPos pos = queue.poll();
            int depth = start.distManhattan(pos);
            if (floating != null && depth > floatingDepth + 2) break;
            if (!pos.equals(start)) {
                Vec3 feet = Vec3.atBottomCenterOf(pos);
                if (space) feet = feet.add(0, 0.1, 0);
                if (clear(player, ship, feet, space)) {
                    BlockPos below = pos.below();
                    if (!level.getBlockState(below).getCollisionShape(level, below).isEmpty()) return feet;
                    if (floating == null) {
                        floating = feet;
                        floatingDepth = depth;
                    }
                }
            }
            for (var dir : net.minecraft.core.Direction.values()) {
                BlockPos next = pos.relative(dir);
                if (start.distManhattan(next) > 6 || !seen.add(next)) continue;
                if (level.getBlockState(next).getCollisionShape(level, next).isEmpty()) queue.add(next);
            }
        }
        return floating;
    }

    private static boolean clear(ServerPlayer player, ServerSubLevel ship, Vec3 point, boolean space) {
        var pose = ship.logicalPose();
        Vec3 world = pose.transformPosition(point);
        AABB box = player.getDimensions(Pose.STANDING).makeBoundingBox(world).deflate(1e-5);
        if (space) box = box.inflate(0.08);
        // Project all eight corners into the plot. Testing only the foot block misses
        // an inclined wall or ceiling cutting through the player's head.
        AABB local = new AABB(point, point);
        for (int i = 0; i < 8; i++) {
            Vec3 corner = pose.transformPositionInverse(new Vec3((i & 1) == 0 ? box.minX : box.maxX,
                    (i & 2) == 0 ? box.minY : box.maxY, (i & 4) == 0 ? box.minZ : box.maxZ));
            local = local.minmax(new AABB(corner, corner));
        }
        return !player.level().getBlockCollisions(player, local).iterator().hasNext()
                && player.level().noCollision(player, box);
    }

    public static Vec3 velocity(ServerSubLevel ship, Vec3 world) {
        var body = RigidBodyHandle.of(ship);
        if (body == null || !body.isValid()) return Vec3.ZERO;
        var offset = new Vector3d(world.x, world.y, world.z).sub(ship.logicalPose().position());
        var v = body.getAngularVelocity(new Vector3d()).cross(offset).add(body.getLinearVelocity(new Vector3d())).div(20);
        return new Vec3(v.x, v.y, v.z);
    }
}
