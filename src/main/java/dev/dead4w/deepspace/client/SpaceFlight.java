package dev.dead4w.deepspace.client;

import dev.dead4w.deepspace.client.ShipFrame;
import dev.dead4w.deepspace.planet.Space;
import dev.dead4w.deepspace.planet.SpaceGravity;
import dev.ryanhcode.sable.api.sublevel.ClientSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

/** Shared inertial travel for creative flight and the suit in space. */
public final class SpaceFlight {
    private SpaceFlight() {}

    private static double previousTime;
    private static int previousTick;
    private static int previousId;

    // Sable can interpolate more or less than a tick while catching up. Use its
    // clock for displacement, without following any particular body's motion.
    private static double elapsed(LocalPlayer p, ShipFrame frame) {
        if (!(SubLevelContainer.getContainer(p.level()) instanceof ClientSubLevelContainer c)) return 1;
        // Once no body is tracked, Sable stops the clock 1.5 ticks past its last update.
        // A stopped clock would freeze the player, so fall back to whole ticks until it runs again.
        var clock = c.getInterpolation();
        double time = clock.isStopped() ? Double.NaN : clock.getTickPointer();
        double dt = time - previousTime;
        boolean consecutive = previousId == p.getId() && previousTick + 1 == p.tickCount;
        previousId = p.getId();
        previousTick = p.tickCount;
        previousTime = time;
        return frame == null && consecutive && ShipFrame.drift(p).lengthSqr() > 0
                && dt >= 0 && dt <= 6 ? dt : 1;
    }

    public static void travel(LocalPlayer p, ShipFrame frame, Vec3 velocity, Vec3 input, double gain, boolean damp) {
        double dt = elapsed(p, frame);
        Vec3 gravity = Vec3.ZERO;
        if (frame == null) {
            var pos = Space.toGlobal(p.level().dimension(), p.getX(), p.getY(), p.getZ());
            var g = SpaceGravity.at(pos, new Vector3d()).div(400);
            gravity = new Vec3(g.x, g.y, g.z);
            // ShipFrame already integrated one tick for creative drift.
            if (p.getAbilities().flying && ShipFrame.drift(p).lengthSqr() > 0) velocity = velocity.subtract(gravity);
        }
        Vec3 acceleration = input.lengthSqr() > 1 ? input.normalize().scale(gain) : input.scale(gain);
        if (damp) {
            // Like the cockpit, brake uncommanded axes at 2/s and counter gravity. Near the ship
            // just left, brake to its velocity instead: it falls in the same field as the player.
            Vec3 ship = frame == null ? ShipFrame.reference(p) : null;
            // Match the ship's own braking too, or the player trails it while it slows. Its measured
            // acceleration already holds gravity, which is added below again.
            Vec3 brake = ship != null ? ship.subtract(velocity).scale(0.1).add(ShipFrame.referenceAcceleration(p))
                    .subtract(gravity) : velocity.scale(-0.1).subtract(gravity);
            for (Vec3 axis : new Vec3[]{FreeLook.forward(), FreeLook.left(), FreeLook.up()}) {
                if (Math.abs(input.dot(axis)) > 0.01) brake = brake.subtract(axis.scale(brake.dot(axis)));
            }
            if (brake.length() > gain) brake = brake.normalize().scale(gain);
            acceleration = acceleration.add(brake);
        }
        Vec3 v = velocity.add(acceleration.add(gravity).scale(dt));
        p.setDeltaMovement(v);
        Vec3 start = p.position();
        p.move(MoverType.SELF, v.scale(dt));
        if (frame == null && dt > 0 && (p.horizontalCollision || p.verticalCollision)) {
            // Vanilla zeroes blocked axes in world coordinates, even for a wall
            // moving with us. Keep the collision-resolved displacement on those axes.
            Vec3 resolved = p.position().subtract(start).scale(1 / dt);
            Vec3 result = p.getDeltaMovement();
            p.setDeltaMovement(result.x == 0 ? resolved.x : result.x,
                    result.y == 0 ? resolved.y : result.y, result.z == 0 ? resolved.z : result.z);
        }
        if (frame != null) frame.afterTravel(p, v);
        p.calculateEntityAnimation(false);
    }
}
