package dev.dead4w.deepspace.client;

import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.network.ShipExitPayload;
import dev.dead4w.deepspace.planet.Space;
import dev.dead4w.deepspace.planet.SpaceGravity;
import dev.dead4w.deepspace.network.ShipVelocityPayload;
import dev.dead4w.deepspace.network.PlayerMotionPayload;
import dev.dead4w.deepspace.network.ShipRenamedPayload;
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
        departed = null;
    }

    private static java.util.UUID departed;
    private static Vec3 departedVelocity;
    private static int departedTick;
    private static Vec3 departedAcceleration = Vec3.ZERO;
    private static Vec3 baseVelocity;
    private static int baseTick;

    /** Updates may pause this long (a lag spike) before dampeners give the departed ship up. */
    private static final int REFERENCE_TICKS = 100;

    /**
     * Velocity (blocks/tick) of the ship the player last flew off, at the player's position, while the server
     * still sends it: suit dampeners brake relative to it, as SE's do to the grid one leaves. Through a pause in
     * updates it goes on with the ship's last acceleration. Null once the server stopped sending it.
     */
    public static Vec3 reference(Player player) {
        if (departed == null || departedVelocity == null || player != pilot || player.isPassenger()
                || !Space.is(player.level())) return null;
        int age = player.tickCount - departedTick;
        if (age > REFERENCE_TICKS) return null;
        return age <= 1 ? departedVelocity : departedVelocity.add(departedAcceleration.scale(age - 1));
    }

    /** The departed ship's acceleration (blocks/tick²) while {@link #reference} is known, else zero. */
    public static Vec3 referenceAcceleration(Player player) {
        return reference(player) == null ? Vec3.ZERO : departedAcceleration;
    }

    public static boolean ignoreDescent(Player player, boolean down) {
        if (!down) dismounted = -10;
        return down && pilot == player && player.tickCount - dismounted < 5;
    }

    @SubscribeEvent
    static void loggedOut(ClientPlayerNetworkEvent.LoggingOut event) {
        active = null;
        pending = null;
        placedShip = null;
        clearDrift();
    }

    private static net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> crossedFrom;
    private static Vec3 crossedPosition, crossedBefore, crossedVelocity;
    private static boolean arriving;

    /** Whether the player is in a new level but not yet put in its place there. */
    public static boolean arriving() { return arriving; }
    public static void arrived() { arriving = false; }

    /**
     * A move into another level makes a new local player. From one space level to the next the flight goes on: the
     * player stays the pilot and keeps the ship they flew off (its timers moved onto the new player's clock).
     */
    @SubscribeEvent
    static void cloned(ClientPlayerNetworkEvent.Clone event) {
        var old = event.getOldPlayer();
        var next = event.getNewPlayer();
        crossedFrom = old.level().dimension();
        arriving = SeamlessTransition.between(next.level().dimension(), crossedFrom);
        crossedPosition = old.position();
        crossedBefore = new Vec3(old.xo, old.yo, old.zo);
        crossedVelocity = old.getDeltaMovement();
        if (pilot == old && Space.is(old.level()) && Space.is(next.level())) {
            int shift = next.tickCount - old.tickCount;
            pilot = next;
            dismounted += shift;
            departedTick += shift;
            baseTick += shift;
            crossedTick = clientTicks;
        }
    }

    /** {@link PlayerMotionPayload}: the velocity after a move into another level, or the player's own kept. */
    public static void motion(Player player, PlayerMotionPayload payload) {
        arriving = false;
        var from = crossedFrom;
        crossedFrom = null;
        if (payload.own() && from != null) {
            var before = crossedBefore.add(payload.shift());
            player.setPos(crossedPosition.add(payload.shift()));
            // and is drawn on the way from where it was a tick ago
            player.xo = player.xOld = before.x;
            player.yo = player.yOld = before.y;
            player.zo = player.zOld = before.z;
            player.setDeltaMovement(crossedVelocity);
            return;
        }
        player.setDeltaMovement(payload.x(), payload.y(), payload.z());
    }

    /** {@link ShipRenamedPayload}: the ship flown off crossed into another level. */
    public static void renamed(ShipRenamedPayload payload) {
        if (!payload.from().equals(departed)) return;
        departed = payload.to();
        if (relation != null) relation = relation.add(Vec3.atLowerCornerOf(payload.shift()));
    }

    // Where the player was against the ship flown off (its plot coordinates), how fast they moved against it
    // (world axes), and when (client ticks).
    private static Vec3 relation, relativeVelocity;
    private static int relationTick;
    private static int clientTicks;
    // Only the move into the next level (and the stalls around it) jumps the player against the ship.
    private static final int HOLD_TICKS = 60;
    private static int crossedTick = Integer.MIN_VALUE / 2;

    /**
     * Keep the player where they were against the departed ship across a discontinuity. A server catching up after a
     * stall shows the ship many ticks further at once; a client loading a level skips ticks of its own flight; a
     * sector crossing does both. Matching velocities does not undo either. Within a tick the player's own steering
     * moves them only a fraction of a block against the hull, so a larger jump is not theirs: it is taken back.
     */
    @SubscribeEvent
    static void holdThroughJumps(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
        clientTicks++;
        var player = net.minecraft.client.Minecraft.getInstance().player;
        if (player == null || player != pilot || departed == null || active != null || player.isPassenger()
                || player.isSpectator() || !Space.is(player.level())) {
            relation = null;
            return;
        }
        var container = SubLevelContainer.getContainer(player.level());
        Vec3 reference = reference(player);
        if (container == null || reference == null
                || !(container.getSubLevel(departed) instanceof ClientSubLevel ship) || ship.isRemoved()
                || container instanceof dev.ryanhcode.sable.api.sublevel.ClientSubLevelContainer c && c.getInterpolation().isStopped()) {
            // The ship is in another level for a moment, or its updates paused: keep the last relation.
            return;
        }
        var pose = ship.logicalPose();
        if (relation != null && relativeVelocity != null) {
            int ticks = Math.max(1, clientTicks - relationTick);
            Vec3 expected = pose.transformPosition(relation).add(relativeVelocity.scale(ticks));
            double off = expected.distanceTo(player.position());
            // A bump into the hull changes the relative motion by at most its speed.
            if (clientTicks - crossedTick <= HOLD_TICKS && off > 4 + 2 * relativeVelocity.length() * ticks) {
                DeepSpace.LOG.info("Holding place against ship {} through a jump of {} blocks ({} ticks)",
                        departed, String.format(java.util.Locale.ROOT, "%.1f", off), ticks);
                player.setPos(expected);
                player.setDeltaMovement(reference.add(relativeVelocity));
            }
        }
        relation = pose.transformPositionInverse(player.position());
        relativeVelocity = player.getDeltaMovement().subtract(reference);
        relationTick = clientTicks;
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
        if (player == pilot && sample.ship().equals(departed)) {
            departedVelocity = sample.velocity();
            departedTick = player.tickCount;
            // Physics skips a step now and then, so measure the ship's acceleration over a second.
            if (baseVelocity == null || departedTick < baseTick) {
                baseVelocity = departedVelocity;
                baseTick = departedTick;
            } else if (departedTick - baseTick >= 20) {
                departedAcceleration = departedVelocity.subtract(baseVelocity).scale(1.0 / (departedTick - baseTick));
                baseVelocity = departedVelocity;
                baseTick = departedTick;
            }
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
        // Held aboard by the server (ShipBoardingClient): it places the player itself once it has the ship.
        if (ShipBoardingClient.holding()) return;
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

    /**
     * {@link ShipBoardingClient}: the server put the player at {@code point} of {@code ship}, which the client now
     * has. They stand still on it; in space they fly relative to it from here, as after leaving a seat.
     */
    public static void board(Player player, SubLevel ship, Vec3 point) {
        active = null;
        pending = null;
        clearDrift();
        placedShip = ship.getUniqueId();
        placedTick = clientTicks;
        player.setDeltaMovement(Vec3.ZERO);
        ((LivingEntityMovementExtension) player).sable$getInheritedVelocity().zero();
        var frame = new ShipFrame(ship, point);
        player.setPos(frame.lastWorld);
        frame.track(player);
        if (!Space.is(player.level())) return;
        pilot = player;
        dismounted = player.tickCount;
        frame.velocity = Vec3.ZERO; // the server's samples follow (ShipVelocityPayload)
        frame.velocityTick = player.tickCount;
        active = frame;
        player.setOnGround(false);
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
            if (rejoin(player)) return beforeTravel(player, flying);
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
        return nearHull(ship, local, HULL_MARGIN);
    }

    private static boolean nearHull(SubLevel ship, Vec3 local, double margin) {
        var box = ship.getPlot().getBoundingBox();
        return box != null && local.x >= box.minX() - margin && local.x <= box.maxX() + 1 + margin
                && local.y >= box.minY() - margin && local.y <= box.maxY() + 1 + margin
                && local.z >= box.minZ() - margin && local.z <= box.maxZ() + 1 + margin;
    }

    /** Closer than this to a hull, a player flying in space flies relative to it (leaving takes {@link #HULL_MARGIN}). */
    private static final double JOIN_MARGIN = 1;

    /**
     * A player flying free in space who reaches a ship's hull flies relative to it again, as after leaving its
     * seat. Otherwise Sable resolves the contact as if the hull stood still, and at the speeds of space the player
     * is stopped dead against it while the ship flies on.
     */
    private static boolean rejoin(Player player) {
        if (pilot != null && player != pilot || player.isPassenger() || player.isSpectator() || !Space.is(player.level()))
            return false;
        var container = SubLevelContainer.getContainer(player.level());
        if (container == null) return false;
        for (SubLevel ship : container.getAllSubLevels()) {
            if (!(ship instanceof ClientSubLevel client) || ship.isRemoved()) continue;
            // The hull has already moved this tick; the player not yet.
            Vec3 local = ship.lastPose().transformPositionInverse(player.position());
            if (!nearHull(ship, local, JOIN_MARGIN)) continue;
            boolean placed = placedAboard(ship);
            Vec3 velocity = ship.getUniqueId().equals(departed) ? reference(player) : null;
            if (velocity == null) velocity = snapshotVelocity(client, local);
            if (velocity == null && placed) velocity = Vec3.ZERO; // the server's samples follow
            if (velocity == null) continue;
            pilot = player;
            var frame = new ShipFrame(ship, local);
            frame.velocity = velocity;
            frame.velocityTick = player.tickCount;
            // In the frame the player's own velocity is relative to the hull. One just put on the deck stands still
            // on it, whatever the ship's speed.
            player.setDeltaMovement(placed ? Vec3.ZERO : player.getDeltaMovement().subtract(velocity));
            drift = Vec3.ZERO;
            frame.track(player);
            active = frame;
            relation = null;
            DeepSpace.LOG.info("Rejoining ship {} at local position {}, relative motion {}",
                    ship.getUniqueId(), local, player.getDeltaMovement());
            return true;
        }
        return false;
    }

    // The ship the server just put the player on (board): they stand still on it, whatever its speed. Taken as world
    // motion, a ship flying at speed would leave them behind on the first tick.
    private static java.util.UUID placedShip;
    private static int placedTick;
    private static final int PLACED_TICKS = 20;

    private static boolean placedAboard(SubLevel ship) {
        return ship.getUniqueId().equals(placedShip) && clientTicks - placedTick <= PLACED_TICKS;
    }

    /** A hull point's velocity (blocks/tick) over the ship's last two snapshots, or null without them. */
    private static Vec3 snapshotVelocity(ClientSubLevel ship, Vec3 local) {
        var snapshots = ship.getInterpolator().buffer;
        synchronized (snapshots) {
            if (snapshots.size() < 2) return null;
            var end = snapshots.getLast();
            var start = snapshots.get(snapshots.size() - 2);
            int ticks = end.gameTick() - start.gameTick();
            if (ticks <= 0) return null;
            return end.pose().transformPosition(local).subtract(start.pose().transformPosition(local)).scale(1.0 / ticks);
        }
    }

    private void detach(Player player, Vec3 inherited) {
        active = null;
        ((EntityMovementExtension) player).sable$setTrackingSubLevel(null);
        ((LivingEntityMovementExtension) player).sable$getInheritedVelocity().zero();
        if (Space.is(player.level())) {
            drift = inherited;
            departed = ship.getUniqueId();
            departedVelocity = inherited;
            departedTick = player.tickCount;
            departedAcceleration = Vec3.ZERO;
            baseVelocity = null;
        }
        player.setDeltaMovement(player.getDeltaMovement().add(inherited));
        DeepSpace.LOG.info("Detached from {} with velocity {} blocks/tick, player motion {}",
                ship.getUniqueId(), inherited, player.getDeltaMovement());
    }
}
