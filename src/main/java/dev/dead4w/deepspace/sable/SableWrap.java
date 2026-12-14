package dev.dead4w.deepspace.sable;

import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.PlanetWrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.List;

/** Ships across the planet's seams: same pose on the other side of the map, crew and riders along. */
public final class SableWrap {
    private SableWrap() {}

    public static void tick(ServerLevel level, Planet p) {
        var c = SubLevelContainer.getContainer(level);
        if (c == null) return;
        for (var s : List.copyOf(c.getAllSubLevels())) {
            if (!(s instanceof ServerSubLevel sub) || sub.isRemoved()) continue;
            Vector3d pos = sub.logicalPose().position();
            Planet.Crossing cr = p.cross(pos.x, pos.z, 0);
            if (cr == null) continue;
            RigidBodyHandle h = RigidBodyHandle.of(sub);
            if (h == null || !h.isValid()) continue;
            // whoever stands on or near the ship goes with it, kept in the same spot relative to it
            var b = sub.boundingBox();
            AABB box = new AABB(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()).inflate(4);
            List<Entity> riders = level.getEntities((Entity) null, box, e -> !e.isPassenger());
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
        }
    }
}
