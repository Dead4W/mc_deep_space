package dev.dead4w.deepspace.client;

import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.network.ShipExitPayload;
import dev.dead4w.deepspace.planet.Space;
import dev.dead4w.deepspace.planet.SpaceGravity;
import dev.dead4w.deepspace.network.ShipVelocityPayload;
import dev.dead4w.deepspace.network.ShipResyncPayload;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Vector3d;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.mixinterface.entity.entity_sublevel_collision.EntityMovementExtension;
import dev.ryanhcode.sable.mixinterface.entity.entity_sublevel_collision.LivingEntityMovementExtension;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

/** The local player's free flight relative to a ship after dismounting or changing dimensions. */
@EventBusSubscriber(modid = DeepSpace.MOD_ID, value = Dist.CLIENT)
public final class ShipFrame {
    // A same-level seam can leave the old pose in the interpolation buffer.
    private static boolean ready(Player player, SubLevel ship, ShipExitPayload payload) {
        if (ship == null || ship.isRemoved()) return false;
        if (Space.is(player.level())) return true;
        return ship.logicalPose().transformPosition(payload.point()).distanceToSqr(player.position()) < 1024 * 1024
                && ship.lastPose().transformPosition(payload.point()).distanceToSqr(player.position()) < 1024 * 1024;
    }

    private static ShipFrame active;
    private static Player pilot;
    private static Vec3 drift = Vec3.ZERO;
    private static int dismounted;
    private record Arrival(Player player, ShipExitPayload payload) {}
    private static Arrival pending;
    private static int retries;
    private static ShipFrame missing;
    private static int resyncAt;
    private static boolean requested;

    // A full plot sync creates a new SubLevel instance. Resume only a frame lost
    // while aboard, and account for the player's own movement during the gap.
    private static void recover(Player player) {
        var old = missing;
        if (old == null) return;
        if (player.tickCount > resyncAt + 12 || player.level() != old.ship.getLevel()
                || player.isSpectator()) {
            missing = null;
            return;
        }
        var container = SubLevelContainer.getContainer(player.level());
        var replacement = container == null ? null : container.getSubLevel(old.ship.getUniqueId());
        Vec3 input = player.getDeltaMovement().subtract(drift);
        if (replacement != null && !replacement.isRemoved() && replacement.getPlot().getBoundingBox() != null) {
            var frame = new ShipFrame(replacement, old.point);
            missing = null;
            if (!frame.nearHull(frame.point) || frame.lastWorld.distanceToSqr(player.position()) > 320 * 320) return;
            frame.velocity = drift;
            frame.velocityTick = player.tickCount;
            drift = Vec3.ZERO;
            player.setDeltaMovement(input);
            player.setPos(frame.lastWorld);
            frame.track(player);
            active = frame;
            return;
        }
        if (!requested && player.tickCount >= resyncAt) {
            PacketDistributor.sendToServer(new ShipResyncPayload(old.ship.getUniqueId()));
            requested = true;
        }
        var pose = old.ship.logicalPose();
        old.point = pose.transformPositionInverse(pose.transformPosition(old.point).add(input));
    }

    // The destination plot is normally announced after the dimension change.
    @SubscribeEvent
    static void awaitShip(net.neoforged.neoforge.client.event.ClientTickEvent.Pre event) {
        if (pending == null) return;
        var player = net.minecraft.client.Minecraft.getInstance().player;
        if (player != pending.player() || player.isPassenger() || player.isSpectator() || --retries <= 0) {
            pending = null;
            return;
        }
        var container = SubLevelContainer.getContainer(player.level());
        var ship = container == null ? null : container.getSubLevel(pending.payload().ship());
        if (ready(player, ship, pending.payload())) exit(player, pending.payload());
    }

    /** Creative drag and jetpack damping act on pilot input relative to the initial drift. */
    public static Vec3 drift(Player player) {
        if (pilot != player || player.isPassenger() || !Space.is(player.level())) return Vec3.ZERO;
        return drift;
    }

    public static void clearDrift() {
        missing = null;
        pilot = null;
        drift = Vec3.ZERO;
    }

    public static boolean ignoreDescent(Player player, boolean down) {
        if (!down) dismounted = -10;
        return down && pilot == player && player.tickCount - dismounted < 5;
    }

    @SubscribeEvent
    static void loggedOut(ClientPlayerNetworkEvent.LoggingOut event) {
        active = null;
        pending = null;
        clearDrift();
    }

    private final SubLevel ship;
    private Vec3 point;
    private Vec3 lastWorld;
    private Vec3 velocity;
    private int velocityTick;
    private boolean walking;

    // Pose differences at large sector coordinates are quantized by the physics engine.
    // Cache the rigid body's velocity only while aboard. Never follow thrust after departure.
    public static void velocity(Player player, ShipVelocityPayload sample) {
        if (player == pilot && active != null && active.ship.getUniqueId().equals(sample.ship())) {
            active.velocity = sample.velocity();
            active.velocityTick = player.tickCount;
        }
    }
    private boolean moving;
    private static final double HULL_MARGIN = 2;

    public static boolean movingRelativeTo(Entity entity, SubLevel ship) {
        return entity == pilot && active != null && active.ship == ship && active.moving;
    }

    private ShipFrame(SubLevel ship, Vec3 point) {
        this.ship = ship;
        this.point = point;
        lastWorld = ship.logicalPose().transformPosition(point);
    }

    public static void exit(Player player, ShipExitPayload exit) {
        active = null;
        pending = null;
        clearDrift();
        if (player.isPassenger()) return;
        pilot = player;
        dismounted = player.tickCount;
        player.setDeltaMovement(exit.velocity());
        ((LivingEntityMovementExtension) player).sable$getInheritedVelocity().zero();
        var container = SubLevelContainer.getContainer(player.level());
        var ship = container == null ? null : container.getSubLevel(exit.ship());
        if (!ready(player, ship, exit)) {
            DeepSpace.LOG.info("Ship {} unavailable on exit, continuing at {}", exit.ship(), exit.velocity());
            pending = new Arrival(player, exit);
            retries = 60;
            drift = exit.velocity();
            ((EntityMovementExtension) player).sable$setTrackingSubLevel(null);
            return;
        }
        // While Sable transports the player, their own velocity is relative to the hull.
        player.setDeltaMovement(Vec3.ZERO);
        var frame = new ShipFrame(ship, exit.point());
        player.setPos(frame.lastWorld);
        frame.track(player);
        active = frame;
        frame.velocity = exit.velocity();
        frame.velocityTick = player.tickCount;
        if (Space.is(player.level()) || player.getAbilities().flying) player.setOnGround(false);
    }

    private void track(Player player) {
        ((EntityMovementExtension) player).sable$setTrackingSubLevel(ship);
        ((LivingEntityMovementExtension) player).sable$getInheritedVelocity().zero();
    }

    public static ShipFrame beforeTravel(Player player, boolean flying) {
        if (player.isPassenger() || player != pilot) clearDrift();
        recover(player);
        var frame = active;
        if (frame == null) {
            // Creative flight applies drag to input. Its inherited velocity must still
            // fall in the same planetary field as the ship. Jetpack travel handles its own gravity.
            if (player == pilot && player.getAbilities().flying && Space.is(player.level()) && !player.isSpectator()) {
                var pos = Space.toGlobal(player.level().dimension(), player.getX(), player.getY(), player.getZ());
                var a = SpaceGravity.at(pos, new Vector3d()).div(400);
                drift = drift.add(a.x, a.y, a.z);
                player.setDeltaMovement(player.getDeltaMovement().add(a.x, a.y, a.z));
            }
            return null;
        }
        if (player != pilot || player.isPassenger() || player.isRemoved() || player.isSpectator() || frame.ship.isRemoved()
                || player.level() != frame.ship.getLevel()) {
            DeepSpace.LOG.info("Ending relative flight on {}: passenger={}, removed={}, same level={}",
                    frame.ship.getUniqueId(), player.isPassenger(), frame.ship.isRemoved(), player.level() == frame.ship.getLevel());
            if (player == pilot && !player.isRemoved() && !player.isSpectator() && frame.ship.isRemoved()
                    && player.level() == frame.ship.getLevel() && Space.is(player.level())) {
                // A normal replacement may already be in flight. Allow it to arrive first.
                missing = frame;
                requested = false;
                resyncAt = player.tickCount + 4;
                frame.detach(player, frame.velocity);
            } else active = null;
            return null;
        }
        // While walking, let Sable move the player and remember their new deck position
        // so toggling creative flight starts at the feet, not back at the cockpit.
        boolean onShip = Sable.HELPER.getTrackingSubLevel(player) == frame.ship;
        if (!flying) {
            frame.walking = true;
            if (!onShip) active = null;
            else {
                frame.lastWorld = player.position();
                frame.point = frame.ship.logicalPose().transformPositionInverse(frame.lastWorld);
            }
            return null;
        }
        if (frame.walking && onShip) {
            frame.point = frame.ship.lastPose().transformPositionInverse(player.position());
            frame.lastWorld = player.position();
        }
        frame.walking = false;
        Vec3 carried = frame.ship.logicalPose().transformPosition(frame.point);
        if (player.position().distanceToSqr(frame.lastWorld) > 4 && player.position().distanceToSqr(carried) > 4
                && player.position().distanceToSqr(frame.ship.lastPose().transformPosition(frame.point)) > 4) {
            DeepSpace.LOG.info("Ending relative flight on {} after external move from {} to {}",
                    frame.ship.getUniqueId(), frame.lastWorld, player.position());
            active = null;
            return null;
        }
        // Carry the last collision-resolved local position exactly once, even when
        // the client sees several server updates or none during this tick.
        frame.moving = true;
        player.setPos(carried);
        frame.track(player);
        player.setOnGround(false);
        return frame;
    }

    // Interpolation may pause or catch up by several ticks at once. Sample the
    // same hull point at server tick times so rotation contributes exactly once.
    private Vec3 departureVelocity() {
        if (Space.is(ship.getLevel()) && pilot.tickCount - velocityTick <= 4) return velocity;
        if (ship instanceof ClientSubLevel client && Space.is(ship.getLevel())) {
            var snapshots = client.getInterpolator().buffer;
            synchronized (snapshots) {
                if (snapshots.size() >= 2) {
                    var end = snapshots.getLast();
                    var start = snapshots.get(snapshots.size() - 2);
                    int ticks = end.gameTick() - start.gameTick();
                    if (ticks > 0) {
                        return end.pose().transformPosition(point)
                                .subtract(start.pose().transformPosition(point)).scale(1.0 / ticks);
                    }
                }
            }
        }
        return lastWorld.subtract(ship.lastPose().transformPosition(point));
    }

    /** Commit the collision-resolved input, including flight without floor contact. */
    public void afterTravel(Player player, Vec3 relative) {
        moving = false;
        point = ship.logicalPose().transformPositionInverse(player.position());
        lastWorld = player.position();
        if (!nearHull(point)) {
            DeepSpace.LOG.info("Leaving ship {} at local position {}, input {}", ship.getUniqueId(), point, relative);
            detach(player, departureVelocity());
            return;
        }
        track(player);
        player.setOnGround(false);
    }

    private boolean nearHull(Vec3 local) {
        var box = ship.getPlot().getBoundingBox();
        return box != null && local.x >= box.minX() - HULL_MARGIN && local.x <= box.maxX() + 1 + HULL_MARGIN
                && local.y >= box.minY() - HULL_MARGIN && local.y <= box.maxY() + 1 + HULL_MARGIN
                && local.z >= box.minZ() - HULL_MARGIN && local.z <= box.maxZ() + 1 + HULL_MARGIN;
    }

    private void detach(Player player, Vec3 inherited) {
        active = null;
        ((EntityMovementExtension) player).sable$setTrackingSubLevel(null);
        ((LivingEntityMovementExtension) player).sable$getInheritedVelocity().zero();
        if (Space.is(player.level())) drift = inherited;
        player.setDeltaMovement(player.getDeltaMovement().add(inherited));
        DeepSpace.LOG.info("Detached from {} with velocity {} blocks/tick, player motion {}",
                ship.getUniqueId(), inherited, player.getDeltaMovement());
    }
}
