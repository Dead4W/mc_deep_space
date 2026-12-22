package dev.dead4w.deepspace.sable;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.planet.Transfer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import dev.dead4w.deepspace.network.ShipExitPayload;
import dev.ryanhcode.sable.mixinterface.entity.entity_sublevel_collision.EntityMovementExtension;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.AABB;
import org.joml.Quaterniond;
import org.joml.Vector3d;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Moves a whole ship to another level (planet ↔ space, PLAN.md 6.3 S3). Sable has no such call: a new sub-level
 * is made in the target level and the blocks (with their block entity data) are moved into its plot, as
 * assembly does; then pose, velocity and whoever was aboard follow.
 */
public final class SableTransfer {
    private static final TagKey<EntityType<?>> RETAIN = TagKey.create(Registries.ENTITY_TYPE,
            ResourceLocation.fromNamespaceAndPath("sable", "retain_in_sub_level"));

    private SableTransfer() {}

    // The deck can cross a boundary before the centre of mass. Only the ship initiates the crossing.
    public static boolean aboard(Entity entity) {
        if (!(entity instanceof ServerPlayer) || entity.isSpectator()) return false;
        var ship = Sable.HELPER.getTrackingSubLevel(entity);
        return ship != null && !ship.isRemoved() && ship.getLevel() == entity.level();
    }

    private static Entity transferringSeat;

    public static boolean transferring(Entity seat) {
        return seat == transferringSeat;
    }

    // A discarded seat may never get a tracker update. Sync the exit immediately, then
    // skip only the matching tracker teleport, which would clear all three velocity axes.
    private static final java.util.Map<Entity, Integer> SYNCED_EXITS = new java.util.WeakHashMap<>();

    public static void markExit(Entity player, Entity seat) {
        SYNCED_EXITS.put(player, seat.getId());
    }

    public static boolean consumeExit(Entity player, Entity seat) {
        return SYNCED_EXITS.remove(player, seat.getId());
    }

    /** Checks every ship of {@code level} against the rule; moves those it sends elsewhere. */
    public static void tick(ServerLevel level, Transfer.Rule rule) {
        var c = SubLevelContainer.getContainer(level);
        if (c == null) return;
        for (var s : List.copyOf(c.getAllSubLevels())) {
            if (!(s instanceof ServerSubLevel sub) || sub.isRemoved()) continue;
            Transfer.Target t = rule.target(sub.logicalPose().position());
            if (t != null) move(level, sub, t);
        }
    }

    public static boolean move(ServerLevel from, ServerSubLevel src, Transfer.Target t) {
        ServerLevel to = t.level();
        var dstContainer = SubLevelContainer.getContainer(to);
        if (dstContainer == null) return false;
        List<BlockPos> blocks = blocksOf(from, src);
        if (blocks.isEmpty() || blocks.size() > MAX_BLOCKS) return false;

        Vector3d srcPos = new Vector3d(src.logicalPose().position());
        Quaterniond turn = new Quaterniond(t.turn()).normalize();
        Quaterniond q = new Quaterniond(turn).mul(src.logicalPose().orientation());
        RigidBodyHandle h = RigidBodyHandle.of(src);
        if (h == null || !h.isValid()) return false;
        Vector3d linear = h.getLinearVelocity(new Vector3d());
        Vector3d angular = h.getAngularVelocity(new Vector3d());
        // The ship keeps its block dimensions and rates in both directions. Rotate
        // both vectors with the hull, without adding the rotating map's velocity.
        Vector3d v = turn.transform(new Vector3d(linear));
        Vector3d w = turn.transform(new Vector3d(angular));

        // who is aboard: everything in the ship's box (found before the blocks leave)
        var b = src.boundingBox();
        List<Entity> riders = from.getEntities((Entity) null,
                new AABB(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()).inflate(3),
                e -> !e.isPassenger() && Sable.HELPER.getContaining(from, e.blockPosition()) == null);

        // Tracked players can lag behind the world box at high speeds. Snapshot their
        // plot coordinates before moving blocks changes the source centre of mass.
        var crew = new java.util.HashMap<ServerPlayer, Vec3>();
        for (ServerPlayer player : from.players()) {
            if (!player.isPassenger() && !player.isSpectator() && Sable.HELPER.getTrackingSubLevel(player) == src) {
                crew.put(player, src.logicalPose().transformPositionInverse(player.position()));
            }
        }
        riders.removeIf(e -> crew.containsKey(e) || aboard(e));

        // Retained seats live in plot coordinates even when their passengers are in world space.
        // A world AABB can miss them or Sable can include them through a projected query.
        List<Entity> seats = new java.util.ArrayList<>();
        for (Entity e : from.getAllEntities()) {
            // Others that live there (an armor stand, the body of a player who is offline) move the same way.
            if ((e.isVehicle() || e instanceof net.minecraft.world.entity.LivingEntity) && !e.isPassenger() && e.getType().is(RETAIN)
                    && Sable.HELPER.getContaining(from, e.blockPosition()) == src) seats.add(e);
        }

        Pose3d pose = new Pose3d();
        pose.position().set(t.pos());
        pose.orientation().set(q);
        ServerSubLevel dst = (ServerSubLevel) dstContainer.allocateNewSubLevel(pose);
        if (src.getName() != null) dst.setName(src.getName());
        var plot = dst.getPlot();
        plot.newEmptyChunk(plot.getCenterChunk());
        BlockPos srcAnchor = src.getPlot().getCenterBlock(), dstAnchor = plot.getCenterBlock();
        var transform = new SubLevelAssemblyHelper.AssemblyTransform(srcAnchor, dstAnchor, 0, Rotation.NONE, to);
        // Sable makes the plot chunks only when moving within one level
        Set<ChunkPos> chunks = new HashSet<>();
        for (BlockPos p : blocks) chunks.add(new ChunkPos(transform.apply(p)));
        for (ChunkPos cp : chunks) if (plot.getChunkHolder(plot.toLocal(cp)) == null) plot.newEmptyChunk(cp);
        // Removing the cockpit can eject the pilot. Keep the original mount links.
        var mounts = seats.stream().map(seat -> new Mount(seat, List.copyOf(seat.getPassengers()),
                seat.position().add(dstAnchor.getX() - srcAnchor.getX(), dstAnchor.getY() - srcAnchor.getY(),
                        dstAnchor.getZ() - srcAnchor.getZ()))).toList();
        for (Entity seat : seats) {
            transferringSeat = seat;
            try {
                seat.ejectPassengers();
            } finally {
                transferringSeat = null;
            }
        }
        SubLevelAssemblyHelper.moveBlocks(from, transform, blocks);

        var pipeline = dstContainer.physicsSystem().getPipeline();
        dst.logicalPose().position().set(t.pos());
        dst.logicalPose().orientation().set(q);
        pipeline.teleport(dst, dst.logicalPose().position(), dst.logicalPose().orientation());
        RigidBodyHandle dh = RigidBodyHandle.of(dst);
        if (dh != null && dh.isValid()) {
            // Sable adds a delta. Account for any motion already present after assembly.
            dh.addLinearAndAngularVelocity(v.sub(dh.getLinearVelocity(new Vector3d())),
                    w.sub(dh.getAngularVelocity(new Vector3d())));
            DeepSpace.LOG.info("Ship motion {} -> {}: {} -> {} blocks/s, {} -> {} rad/s",
                    from.dimension().location(), to.dimension().location(),
                    linear.length(), dh.getLinearVelocity(new Vector3d()).length(),
                    angular.length(), dh.getAngularVelocity(new Vector3d()).length());
        } else {
            DeepSpace.LOG.warn("Ship arrived without a valid physics handle in {}", to.dimension().location());
        }
        dst.updateLastPose();

        ShipProximity.moved(src, dst, dstAnchor.subtract(srcAnchor));
        ShipPoints.migrate(from, src, to, dst, dstAnchor.subtract(srcAnchor));
        for (Mount mount : mounts) mount.transfer(dst, t);
        crew.forEach((player, local) -> {
            Vec3 point = local.add(dstAnchor.getX() - srcAnchor.getX(), dstAnchor.getY() - srcAnchor.getY(),
                    dstAnchor.getZ() - srcAnchor.getZ());
            Vec3 world = dst.logicalPose().transformPosition(point);
            Transfer.teleport(player, to, new Vector3d(world.x, world.y, world.z), turn, new Vector3d(), 0);
            if (player.level() != to) return;
            ((EntityMovementExtension) player).sable$setTrackingSubLevel(dst);
            player.connection.send(new ShipExitPayload(dst.getUniqueId(), point, ShipExit.velocity(dst, world)));
            ShipBoarding.moved(player, dst, point);
        });
        for (Entity e : riders) {
            Vector3d off = turn.transform(new Vector3d(e.getX(), e.getY(), e.getZ()).sub(srcPos));
            Transfer.teleport(e, to, new Vector3d(t.pos()).add(off), turn);
        }
        DeepSpace.LOG.info("Ship of {} blocks moved {} {} -> {} {}", blocks.size(), from.dimension().location(),
                fmt(srcPos), to.dimension().location(), fmt(t.pos()));
        return true;
    }

    private record Mount(Entity seat, List<Entity> passengers, Vec3 plotPos) {
        void transfer(ServerSubLevel dst, Transfer.Target t) {
            Entity moved = seat.changeDimension(new DimensionTransition(t.level(), plotPos, Vec3.ZERO,
                    seat.getYRot(), seat.getXRot(), DimensionTransition.DO_NOTHING));
            Vector3d world = dst.logicalPose().transformPosition(new Vector3d(plotPos.x, plotPos.y, plotPos.z));
            for (Entity passenger : passengers) {
                // The ship already carries the frame velocity. The seated rider has no independent motion.
                Transfer.teleport(passenger, t.level(), world, t.turn(), new Vector3d(), 0);
                Entity rider = t.level().getEntity(passenger.getUUID());
                if (moved == null || rider == null || !rider.startRiding(moved, true)) {
                    DeepSpace.LOG.warn("Could not remount {} on {} after ship transfer", passenger.getUUID(), seat.getType());
                }
            }
        }
    }

    private static String fmt(Vector3d p) {
        return String.format(java.util.Locale.ROOT, "(%.1f %.1f %.1f)", p.x, p.y, p.z);
    }

    /** Largest ship moved between levels, in blocks. */
    static final int MAX_BLOCKS = 32768;

    /** The non-air blocks of a sub-level's plot (stops past {@link #MAX_BLOCKS}). */
    static List<BlockPos> blocksOf(ServerLevel level, ServerSubLevel s) {
        List<BlockPos> out = new java.util.ArrayList<>();
        var box = s.getPlot().getBoundingBox();
        if (box == null) return out;
        for (BlockPos p : BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ())) {
            if (!level.getBlockState(p).isAir()) out.add(p.immutable());
            if (out.size() > MAX_BLOCKS) break;
        }
        return out;
    }
}
