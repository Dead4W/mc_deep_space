package dev.dead4w.deepspace.sable;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.PlanetWrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import dev.dead4w.deepspace.network.ShipExitPayload;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.List;

/** Ships across the planet's seams: same pose on the other side of the map, crew and riders along. */
public final class SableWrap {
    private SableWrap() {}

    // During a wrap the client can unload the old plot before receiving the new pose.
    // Guard against delayed updates from the old pose while destination chunks load.
    private record Crossing(ServerSubLevel ship, Vec3 point, int tick) {}
    private static final java.util.Map<ServerPlayer, Crossing> crossing = new java.util.WeakHashMap<>();

    public static boolean crossing(ServerPlayer player) {
        var arrival = crossing.get(player);
        return arrival != null && player.tickCount <= arrival.tick() && arrival.ship().getLevel() == player.level() && !arrival.ship().isRemoved();
    }

    private static void checkArrival(ServerPlayer player) {
        Crossing arrival = crossing.get(player);
        if (arrival == null) return;
        var ship = arrival.ship();
        int elapsed = player.tickCount - arrival.tick();
        var tracked = Sable.HELPER.getTrackingSubLevel(player);
        if (ship.isRemoved() || player.level() != ship.getLevel() || player.isPassenger() || player.isSpectator()
                || elapsed > 60 || (tracked != null && tracked != ship)) {
            crossing.remove(player);
            return;
        }
        Vec3 world = ship.logicalPose().transformPosition(arrival.point());
        if (elapsed < 0) return;
        if (player.position().distanceToSqr(world) < 16) {
            if (tracked == null) crossing.remove(player);
            else crossing.put(player, new Crossing(ship, ship.logicalPose().transformPositionInverse(player.position()), arrival.tick()));
            return;
        }
        // A late packet can put the player tens of blocks behind the moving deck.
        // Never undo an ordinary step off the ship.
        if (elapsed > 0 && tracked == null) {
            crossing.remove(player);
            return;
        }
        player.teleportTo(world.x, world.y, world.z);
        player.setDeltaMovement(Vec3.ZERO);
        ((dev.ryanhcode.sable.mixinterface.entity.entity_sublevel_collision.EntityMovementExtension) player)
                .sable$setTrackingSubLevel(ship);
        player.connection.send(new ShipExitPayload(ship.getUniqueId(), arrival.point(), Vec3.ZERO));
    }

    public static void tick(ServerLevel level, Planet p) {
        level.players().forEach(SableWrap::checkArrival);
        var c = SubLevelContainer.getContainer(level);
        if (c == null) return;
        for (var s : List.copyOf(c.getAllSubLevels())) {
            if (!(s instanceof ServerSubLevel sub) || sub.isRemoved()) continue;
            Vector3d pos = new Vector3d(sub.logicalPose().position());
            Planet.Crossing cr = p.cross(pos.x, pos.z, 0);
            if (cr == null) continue;
            RigidBodyHandle h = RigidBodyHandle.of(sub);
            if (h == null || !h.isValid()) continue;
            // whoever stands on or near the ship goes with it, kept in the same spot relative to it
            var b = sub.boundingBox();
            AABB box = new AABB(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()).inflate(4);
            List<Entity> riders = level.getEntities((Entity) null, box,
                    e -> !e.isPassenger() && !SableTransfer.aboard(e)
                            && Sable.HELPER.getContaining(level, e.blockPosition()) == null);
            var crew = new java.util.HashMap<ServerPlayer, Vec3>();
            for (var player : level.players()) {
                if (!player.isPassenger() && SableTransfer.aboard(player)
                        && Sable.HELPER.getTrackingSubLevel(player) == sub) {
                    crew.put(player, sub.logicalPose().transformPositionInverse(player.position()));
                    riders.add(player);
                }
            }
            double dx = cr.x() - pos.x, dz = cr.z() - pos.z;
            Quaterniond q = new Quaterniond(sub.logicalPose().orientation());
            if (cr.overPole()) {
                Vector3d v = h.getLinearVelocity(new Vector3d()), w = h.getAngularVelocity(new Vector3d());
                q.premul(new Quaterniond().rotateY(Math.PI));
                h.addLinearAndAngularVelocity(new Vector3d(-2 * v.x, 0, -2 * v.z), new Vector3d(-2 * w.x, 0, -2 * w.z));
            }
            h.teleport(new Vector3d(cr.x(), pos.y, cr.z()), q);
            for (Entity e : riders) {
                if (cr.overPole()) PlanetWrap.moveTo(e, cr.x() - (e.getX() - pos.x), cr.z() - (e.getZ() - pos.z), true);
                else PlanetWrap.moveTo(e, e.getX() + dx, e.getZ() + dz, false);
            }
            crew.forEach((player, point) -> {
                crossing.put(player, new Crossing(sub, point, player.tickCount + 6));
                player.connection.send(new ShipExitPayload(sub.getUniqueId(), point, Vec3.ZERO));
            });
        }
    }
}
