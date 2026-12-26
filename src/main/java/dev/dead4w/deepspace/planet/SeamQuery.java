package dev.dead4w.deepspace.planet;

import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.network.SeamMobsPayload;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

import static dev.dead4w.deepspace.planet.Interior.*;

/** Query resident entities in adjacent coordinate systems without adding duplicates to either level. */
@EventBusSubscriber(modid = DeepSpace.MOD_ID)
public final class SeamQuery {
    private SeamQuery() {}

    /**
     * The map across a seam: a local point plus (dx, dy, dz), x and z turned round first over a pole, is a point of
     * {@code level}. It holds for local x in [from, to): over a pole that is one strip ({@link Planet#STRIP}).
     */
    public record Frame(ServerLevel level, int dx, int dy, int dz, boolean pole, double from, double to) {
        public Vec3 out(Vec3 p) {
            return pole ? new Vec3(dx - p.x, p.y + dy, dz - p.z) : new Vec3(p.x + dx, p.y + dy, p.z + dz);
        }

        public Vec3 in(Vec3 p) {
            return pole ? new Vec3(dx - p.x, p.y - dy, dz - p.z) : new Vec3(p.x - dx, p.y - dy, p.z - dz);
        }

        /** Whether what is seen here, in local coordinates, is seen through this frame and not the next strip's. */
        public boolean holds(double x) {
            return x >= from && x < to;
        }

        public AABB out(AABB b) { return new AABB(out(b.getMinPosition()), out(b.getMaxPosition())); }
        public AABB in(AABB b) { return new AABB(in(b.getMinPosition()), in(b.getMaxPosition())); }
    }

    /** Every coordinate system that continues this one somewhere inside {@code box}. */
    public static void frames(ServerLevel level, AABB box, Consumer<Frame> visitor) {
        Planet planet = Planet.of(level.dimension());
        dimensions(level, planet, box, visitor);
        if (planet == null) return;
        int h = planet.halfC(), q = planet.quarterC();
        // Sable keeps its ship plots far off the map
        if (box.maxX > h + Planet.BAND || box.minX < -h - Planet.BAND) return;
        if (box.maxX >= h) frame(level, -2*h, 0, 0, visitor);
        if (box.minX < -h) frame(level, 2*h, 0, 0, visitor);
        if (box.maxZ >= q || box.minZ < -q) {
            int dz = box.maxZ >= q ? 2*q : -2*q;
            var ends = new int[2];
            for (int x = (int) Math.floor(box.minX / 16); x * 16 <= box.maxX; x = ends[1]) {
                planet.strip(x, ends);
                double middle = (ends[0] + ends[1]) * 8.0;
                int sum = planet.poleX(middle);
                int dx = sum + (int) Math.round(planet.wrapX(sum - middle) - (sum - middle));
                visitor.accept(new Frame(level, dx, 0, dz, true, ends[0] * 16.0, ends[1] * 16.0));
            }
        }
    }

    private static void dimensions(ServerLevel level, @Nullable Planet planet, AABB box, Consumer<Frame> visitor) {
        if (planet == null) {
            if (Space.is(level)) sectors(level, box, visitor);
            return;
        }
        int i = index(level.dimension());
        var server = level.getServer();
        if (i > 0 && box.maxY >= STEP)
            frame(server.getLevel(key(i-1)), 0, i == 1 ? FLOOR-STEP : -STEP, 0, visitor);
        if (i >= 0 && i * STEP < depth() && box.minY < (i == 0 ? FLOOR : 0) + 0.05)
            frame(server.getLevel(key(i+1)), 0, i == 0 ? STEP-FLOOR : STEP, 0, visitor);
        if (i <= 0 && (Planet.isOrbit(level.dimension()) ? box.minY <= Planet.ORBIT_Y : box.maxY >= Planet.ORBIT_Y - 16))
            frame(server.getLevel(Planet.isOrbit(level.dimension()) ? planet.dimension() : planet.orbitDimension()), 0, 0, 0, visitor);
    }

    private static void sectors(ServerLevel level, AABB box, Consumer<Frame> visitor) {
        int edge = Space.HALF - Space.MARGIN;
        if (box.minX > -edge && box.maxX < edge && box.minZ > -edge && box.maxZ < edge) return;
        if (Math.abs(box.minX) > Space.SECTOR || Math.abs(box.minZ) > Space.SECTOR) return;
        var key = level.dimension();
        var origin = Space.offset(key);
        for (int x = box.minX <= -edge ? -1 : 0; x <= (box.maxX >= edge ? 1 : 0); x++)
            for (int z = box.minZ <= -edge ? -1 : 0; z <= (box.maxZ >= edge ? 1 : 0); z++) {
                if (x == 0 && z == 0) continue;
                var next = Space.sectorOf(Space.frame(key), new org.joml.Vector3d(origin).add(x*Space.SECTOR, 0, z*Space.SECTOR));
                frame(level.getServer().getLevel(next), -x*Space.SECTOR, 0, -z*Space.SECTOR, visitor);
            }
    }

    private static void frame(@Nullable ServerLevel level, int dx, int dy, int dz, Consumer<Frame> visitor) {
        if (level != null) visitor.accept(new Frame(level, dx, dy, dz, false, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY));
    }

    /** Entities across a seam that reach into {@code box}, each with its bounds in local coordinates. */
    public static void visit(ServerLevel level, AABB box, BiConsumer<Entity, AABB> visitor) {
        frames(level, box, f -> scan(f, box, visitor));
    }

    private static void scan(Frame frame, AABB box, BiConsumer<Entity, AABB> visitor) {
        for (var entity : frame.level.getEntities((Entity)null, frame.out(box)))
            if (frame.holds(frame.in(entity.position()).x)) visitor.accept(entity, frame.in(entity.getBoundingBox()));
    }

    /** The frame in which {@code target} is within {@code range} of {@code viewer}, or null if it is no seam away. */
    public static @Nullable Frame between(Entity viewer, Entity target, double range) {
        if (!(viewer.level() instanceof ServerLevel level)) return null;
        if (target.level() == level && Math.abs(target.getX() - viewer.getX()) < NEAR) return null;
        Frame[] found = new Frame[1];
        frames(level, viewer.getBoundingBox().inflate(range), f -> {
            var seen = f.in(target.position());
            if (f.level == target.level() && f.holds(seen.x) && seen.distanceToSqr(viewer.position()) <= range * range) found[0] = f;
        });
        return found[0];
    }

    /** Less than half of the smallest map: no two points this close are nearer across a seam. */
    public static final double NEAR = 8000;

    // ---- what a player sees ----

    private static final WeakHashMap<ServerPlayer, Boolean> VISIBLE = new WeakHashMap<>();

    @SubscribeEvent
    static void send(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer viewer)) return;
        var level = viewer.serverLevel();
        var samples = new ArrayList<SeamMobsPayload.Sample>();
        int range = Math.min(64, level.getServer().getPlayerList().getViewDistance() * 16);
        var box = viewer.getBoundingBox().inflate(range);
        if (viewer.tickCount % 10 == 0 && Planet.of(level.dimension()) != null) prepare(level, viewer);
        // The tracker itself carries entities across the seams of one map (SeamEntityMixin).
        dimensions(level, Planet.of(level.dimension()), box, frame -> scan(frame, box, (entity, bounds) -> {
            if (samples.size() >= 128 || !entity.broadcastToPlayer(viewer) || entity.isInvisibleTo(viewer) || entity.isSpectator()
                    || !(entity instanceof LivingEntity || entity instanceof Projectile || entity instanceof ItemEntity || entity instanceof ExperienceOrb
                            || entity instanceof VehicleEntity)) return;
            var pos = frame.in(entity.position());
            var pose = new ClientboundAddEntityPacket(entity.getId(), entity.getUUID(), pos.x, pos.y, pos.z,
                    entity.getXRot(), entity.getYRot(), entity.getType(), 0, entity.getDeltaMovement(), entity.getYHeadRot());
            var values = entity.getEntityData().getNonDefaultValues();
            var gear = new ArrayList<SeamMobsPayload.Gear>();
            int hurt = 0, death = 0;
            if (entity instanceof LivingEntity living) {
                hurt = living.hurtTime;
                death = living.deathTime;
                for (var slot : EquipmentSlot.values()) {
                    var stack = living.getItemBySlot(slot);
                    if (!stack.isEmpty()) gear.add(new SeamMobsPayload.Gear(slot.ordinal(), stack.copy()));
                }
            }
            samples.add(new SeamMobsPayload.Sample(pose,
                    new ClientboundSetEntityDataPacket(entity.getId(), values == null ? List.of() : values), gear, hurt, death));
        }));
        if (samples.isEmpty()) {
            if (VISIBLE.remove(viewer) == null) return;
        } else VISIBLE.put(viewer, true);
        PacketDistributor.sendToPlayer(viewer, new SeamMobsPayload(level.dimension().location(), samples));
    }

    private static final TicketType<ChunkPos> NEXT =
            TicketType.create("deep_space_next", Comparator.comparingLong(ChunkPos::toLong), 30);

    /** Near the end of a level the next one lives as if the player were there, and is ready to be sent when they are. */
    private static void prepare(ServerLevel level, ServerPlayer viewer) {
        boolean interior = index(level.dimension()) >= 0;
        dimensions(level, Planet.of(level.dimension()), viewer.getBoundingBox().inflate(48), frame -> {
            var chunk = new ChunkPos(BlockPos.containing(frame.out(viewer.position())));
            // Orbit is empty, and from it the ground is far below: only the crossing itself needs chunks there.
            int radius = interior && index(frame.level.dimension()) >= 0 ? Math.min(level.getServer().getPlayerList().getViewDistance(), 10) + 1 : 3;
            frame.level.getChunkSource().addRegionTicket(NEXT, chunk, radius, chunk);
            frame.level.resetEmptyTime(); // or its entities stand still once it has had no player for 15 seconds
        });
    }

    // ---- hits and clicks ----

    public static EntityHitResult hit(EntityHitResult vanilla, ServerLevel server, Entity projectile,
            Vec3 start, Vec3 end, AABB search, Predicate<Entity> filter, float margin) {
        // Vanilla returns the entity origin. Compare actual entry distances on the block-clipped ray.
        class Closest {
            EntityHitResult hit = vanilla;
            double distance = vanilla == null ? Double.MAX_VALUE : vanilla.getEntity().getBoundingBox()
                    .inflate(margin).clip(start, end).map(start::distanceToSqr).orElse(Double.MAX_VALUE);

            void test(Entity entity, AABB box) {
                if (entity == projectile || !filter.test(entity)) return;
                var point = box.inflate(margin).clip(start, end);
                if (point.isEmpty()) return;
                double d = start.distanceToSqr(point.get());
                if (d < distance) {
                    distance = d;
                    hit = new EntityHitResult(entity, point.get());
                }
            }
        }
        var closest = new Closest();
        visit(server, search, closest::test);
        return closest.hit;
    }

    /** Whether a block given in the coordinates across a seam is within reach here. */
    public static boolean reaches(ServerLevel level, Player player, BlockPos pos, double range) {
        boolean[] near = new boolean[1];
        frames(level, player.getBoundingBox().inflate(range), frame ->
                near[0] |= frame.holds(frame.in(pos.getCenter()).x) && frame.in(new AABB(pos)).distanceToSqr(player.getEyePosition()) < range * range);
        return near[0];
    }

    /** An entity of the next level that a player here can see and click. Ids are unique over all levels. */
    public static @Nullable Entity find(ServerPlayer player, int id) {
        Entity[] found = new Entity[1];
        frames(player.serverLevel(), player.getBoundingBox().inflate(16), f -> {
            if (found[0] == null && f.level != player.level()) found[0] = f.level.getEntity(id);
        });
        return found[0];
    }

    /**
     * Runs {@code action} with {@code target} standing where {@code viewer} sees it, so that everything vanilla works
     * out from the two positions (reach, aim, knockback, paths) comes out as on open ground. Only the fields change: the entity
     * stays in its own section and level storage.
     */
    public static void borrow(Entity target, Frame frame, @Nullable ServerLevel level, Runnable action) {
        var home = target.level;
        var outer = away;
        var position = target.position;
        var block = target.blockPosition;
        var box = target.bb;
        var shifted = frame.in(position);
        target.position = shifted;
        target.blockPosition = BlockPos.containing(shifted);
        target.bb = frame.in(box);
        if (level != null) {
            target.level = level;
            away = new Away(target, frame, home);
        }
        try {
            action.run();
        } finally {
            away = outer;
            if (level != null && target.level == level) target.level = home;
            if (target.position == shifted) {
                target.position = position;
                target.blockPosition = block;
                target.bb = box;
            } else {
                var moved = frame.out(target.position);
                target.position = position;
                target.blockPosition = block;
                target.setPos(moved);
            }
        }
    }

    private record Away(Entity entity, Frame frame, net.minecraft.world.level.Level home) {}
    /** The entity lent to another level now, if any (server thread). */
    private static @Nullable Away away;

    /** Runs {@code action} with the entity back in its own level, if it is lent to another one. */
    public static boolean atHome(Entity entity, java.util.function.BooleanSupplier action) {
        var lent = away;
        if (lent == null || lent.entity != entity) return action.getAsBoolean();
        var level = entity.level;
        var position = entity.position;
        var block = entity.blockPosition;
        var box = entity.bb;
        away = null;
        entity.level = lent.home;
        var own = entity.position = lent.frame.out(position);
        entity.blockPosition = BlockPos.containing(own);
        entity.bb = lent.frame.out(box);
        try {
            return action.getAsBoolean();
        } finally {
            away = lent;
            if (entity.level == lent.home) entity.level = level;
            boolean still = entity.position == own;
            entity.position = still ? position : lent.frame.in(entity.position);
            entity.blockPosition = still ? block : BlockPos.containing(entity.position);
            entity.bb = still ? box : lent.frame.in(entity.bb);
        }
    }

    // ---- mobs ----

    private static final Set<Mob> CHASING = Collections.newSetFromMap(new WeakHashMap<>());

    /** A mob's thinking for one tick, its target (if across a seam) in the mob's own coordinates. */
    public static void think(Mob mob, Runnable ai) {
        if (!(mob.level() instanceof ServerLevel level)) {
            ai.run();
            return;
        }
        var target = mob.getTarget();
        if (target == null && (mob.tickCount + mob.getId()) % 10 == 0) target = notice(mob, level);
        if (target == null) {
            ai.run();
            return;
        }
        double range = Math.max(16, mob.getAttributeValue(Attributes.FOLLOW_RANGE));
        var frame = between(mob, target, range);
        // Vanilla's target goal does not run for a target found here: let go of it as that goal would
        if ((frame != null || CHASING.contains(mob)) && (!target.isAlive() || !mob.canAttack(target)
                || frame == null && (target.level() != level || mob.distanceToSqr(target) > range * range))) {
            CHASING.remove(mob);
            mob.setTarget(null);
            frame = null;
        }
        if (frame == null) ai.run();
        else borrow(target, frame, frame.level == level ? null : level, ai);
    }

    /** The mob made in the next level goes on with what it was doing. */
    static void follow(Mob before, Mob after) {
        var target = before.getTarget();
        if (target == null || !target.isAlive()) return;
        after.setTarget(target);
        CHASING.add(after);
    }

    private static @Nullable LivingEntity notice(Mob mob, ServerLevel level) {
        NearestAttackableTargetGoal<?> hunt = null;
        for (var goal : mob.targetSelector.getAvailableGoals())
            if (goal.getGoal() instanceof NearestAttackableTargetGoal<?> g
                    && (g.targetType == Player.class || g.targetType == ServerPlayer.class)) hunt = g;
        if (hunt == null) return null;
        var conditions = hunt.targetConditions;
        double range = mob.getAttributeValue(Attributes.FOLLOW_RANGE);
        frames(level, mob.getBoundingBox().inflate(range), frame -> {
            for (var player : frame.level.players()) {
                if (mob.getTarget() != null) return;
                var seen = frame.in(player.position());
                if (!frame.holds(seen.x) || seen.distanceToSqr(mob.position()) > range * range) continue;
                borrow(player, frame, frame.level == level ? null : level, () -> {
                    if (conditions.test(mob, player)) mob.setTarget(player);
                });
            }
        });
        if (mob.getTarget() != null) CHASING.add(mob);
        return mob.getTarget();
    }

    // ---- sounds, particles, explosions ----

    /** Sends to the players across a seam what those within {@code radius} on this side were sent. */
    public static void echo(ServerLevel level, @Nullable Entity except, Vec3 at, double radius, Function<Frame, Packet<?>> packet) {
        frames(level, new AABB(at, at).inflate(radius), frame -> {
            Packet<?> made = null;
            for (var player : frame.level.players()) {
                var seen = frame.in(player.position());
                if (player == except || !frame.holds(seen.x) || seen.distanceToSqr(at) >= radius * radius) continue;
                if (made == null) made = packet.apply(frame);
                if (made == null) return;
                player.connection.send(made);
            }
        });
    }
}
