package dev.dead4w.deepspace.client;

import com.mojang.math.Axis;
import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.network.SeamMobsPayload;
import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.SeamView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;

/** Draw the tracked entity itself, with its current animation and equipment, in the local patch. */
@EventBusSubscriber(modid = DeepSpace.MOD_ID, value = Dist.CLIENT)
public final class SeamEntities {
    private SeamEntities() {}

    private static Map<Integer, Entity> across = Map.of();

    /** An entity of the next level as it is seen from this one. */
    public static @Nullable Entity across(int id) {
        return across.get(id);
    }

    @SubscribeEvent
    static void unload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) across = Map.of();
    }

    /** Entities of the level just left, where they are seen from this one, until the server has sent them here. */
    private static final Map<Integer, Entity> LEFT = new HashMap<>();
    private static int leftUntil;

    static void leave(ClientLevel from, int dy) {
        var mc = Minecraft.getInstance();
        LEFT.clear();
        leftUntil = 40;
        for (var entity : from.entitiesForRendering())
            if (entity != mc.player && !entity.isRemoved() && Math.abs(entity.getY() - mc.player.getY()) < 64) LEFT.put(entity.getId(), entity);
        for (var entity : across.values()) LEFT.putIfAbsent(entity.getId(), entity);
        for (var entity : LEFT.values()) {
            entity.yo += dy;
            entity.yOld += dy;
            entity.setPosRaw(entity.getX(), entity.getY() + dy, entity.getZ());
        }
    }

    @SubscribeEvent
    static void tick(ClientTickEvent.Post event) {
        if (leftUntil > 0 && --leftUntil == 0) LEFT.clear();
        // they stand still for these few ticks
        for (var entity : LEFT.values()) entity.setOldPosAndRot();
    }

    public static void receive(SeamMobsPayload packet) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || !packet.dimension().equals(mc.level.dimension().location())) return;
        var next = new HashMap<Integer, Entity>();
        for (var sample : packet.samples()) {
            var pose = sample.pose();
            var entity = across.get(pose.getId());
            var left = LEFT.remove(pose.getId());
            if (entity == null || entity.level() != mc.level || !entity.getUUID().equals(pose.getUUID())) {
                if (pose.getType() == EntityType.PLAYER) {
                    var info = mc.getConnection().getPlayerInfo(pose.getUUID());
                    if (info == null) continue;
                    entity = new RemotePlayer(mc.level, info.getProfile());
                } else entity = pose.getType().create(mc.level);
                if (entity == null) continue;
                entity.setUUID(pose.getUUID());
                entity.setId(pose.getId());
                entity.moveTo(pose.getX(), pose.getY(), pose.getZ(), pose.getYRot(), pose.getXRot());
                if (left instanceof LivingEntity shown && entity instanceof LivingEntity living) stride(shown, living);
            }
            entity.setOldPosAndRot();
            if (entity instanceof LivingEntity living) {
                living.yBodyRotO = living.yBodyRot;
                living.yHeadRotO = living.yHeadRot;
            }
            entity.setPos(pose.getX(), pose.getY(), pose.getZ());
            entity.setYRot(pose.getYRot());
            entity.setYHeadRot(pose.getYHeadRot());
            entity.setYBodyRot(pose.getYRot());
            entity.setXRot(pose.getXRot());
            entity.getEntityData().assignValues(sample.data().packedItems());
            entity.setDeltaMovement(pose.getXa(), pose.getYa(), pose.getZa());
            entity.tickCount++;
            if (entity instanceof LivingEntity living) {
                for (var slot : EquipmentSlot.values()) living.setItemSlot(slot, ItemStack.EMPTY);
                for (var gear : sample.gear()) living.setItemSlot(EquipmentSlot.values()[gear.slot()], gear.stack());
                living.hurtTime = sample.hurt();
                living.hurtDuration = 10;
                living.deathTime = sample.death();
                living.calculateEntityAnimation(false);
            }
            next.put(entity.getId(), entity);
        }
        across = next;
    }

    /** An entity that comes over (or goes) keeps its stride: only the object behind it changes. */
    @SubscribeEvent
    static void join(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() || !(event.getEntity() instanceof LivingEntity real)) return;
        for (var shown : java.util.stream.Stream.concat(across.values().stream(), LEFT.values().stream()).toList())
            if (shown.getUUID().equals(real.getUUID()) && shown instanceof LivingEntity living) stride(living, real);
    }

    private static void stride(LivingEntity from, LivingEntity to) {
        to.walkAnimation = from.walkAnimation;
        to.yBodyRot = from.yBodyRot;
        to.yBodyRotO = from.yBodyRotO;
        to.tickCount = from.tickCount;
    }

    private static boolean resident(Minecraft mc, Entity entity) {
        if (mc.level.getEntity(entity.getId()) != null) return true;
        // it has just come over: its old snapshot is not a second one
        for (var near : mc.level.getEntities(entity, entity.getBoundingBox().inflate(4)))
            if (near.getUUID().equals(entity.getUUID())) return true;
        return false;
    }

    /** The nearest entity under the crosshair, counting those drawn across a seam where they are drawn. */
    public static @Nullable EntityHitResult pick(@Nullable EntityHitResult vanilla, Entity shooter, Vec3 start, Vec3 end,
                                                 Predicate<Entity> filter, double limit) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || shooter.level() != mc.level) return vanilla;
        var best = new Object() {
            EntityHitResult hit = vanilla;
            double distance = vanilla == null ? limit : vanilla.getLocation().distanceToSqr(start);

            void test(Entity entity, AABB box) {
                box = box.inflate(entity.getPickRadius());
                var point = box.contains(start) ? start : box.clip(start, end).orElse(null);
                if (point == null || point.distanceToSqr(start) >= distance || !filter.test(entity)) return;
                distance = point.distanceToSqr(start);
                hit = new EntityHitResult(entity, point);
            }
        };
        for (var entity : across.values())
            if (entity.level() == mc.level && !resident(mc, entity)) best.test(entity, entity.getBoundingBox());
        Planet p = Planet.of(mc.level.dimension());
        if (p == null || Math.abs(start.x) < p.halfC() - 64 && Math.abs(start.z) < p.quarterC() - 64) return best.hit;
        for (var entity : mc.level.entitiesForRendering()) {
            if (entity == shooter) continue;
            var image = SeamView.image(p, entity.getX(), entity.getZ(), start.x, start.z);
            if (image != null) best.test(entity, entity.getDimensions(entity.getPose())
                    .makeBoundingBox(image.x(), entity.getY(), image.z()));
        }
        return best.hit;
    }

    /**
     * Turns the headings themselves, by +180 and then back. Turning the pose instead would also turn what faces the
     * camera (names, thrown items, a fishing hook) away from it, and the fishing line with it.
     */
    private static void turn(Entity entity, int by) {
        entity.setYRot(entity.getYRot() + by);
        entity.yRotO += by;
        if (!(entity instanceof LivingEntity living)) return;
        living.yBodyRot += by;
        living.yBodyRotO += by;
        living.yHeadRot += by;
        living.yHeadRotO += by;
    }

    @SubscribeEvent
    static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        var renderer = mc.getEntityRenderDispatcher();
        LEFT.values().removeIf(entity -> resident(mc, entity));
        for (var entity : LEFT.isEmpty() ? across.values() : java.util.stream.Stream.concat(across.values().stream(), LEFT.values().stream()).toList()) {
            if (resident(mc, entity)) continue;
            float t = event.getPartialTick().getGameTimeDeltaPartialTick(false);
            var delta = entity.getPosition(t).subtract(event.getCamera().getPosition());
            if (!entity.shouldRenderAtSqrDistance(delta.lengthSqr())) continue;
            renderer.render(entity, delta.x, delta.y, delta.z, Mth.rotLerp(t, entity.yRotO, entity.getYRot()), t,
                    event.getPoseStack(), mc.renderBuffers().bufferSource(), renderer.getPackedLightCoords(entity, t));
        }
        Planet p = Planet.of(mc.level.dimension());
        if (p == null) return;
        var eye = event.getCamera().getPosition();
        int range = (mc.options.getEffectiveRenderDistance() + 2) * 16;
        if (Math.abs(eye.x) < p.halfC() - range && Math.abs(eye.z) < p.quarterC() - range) return;
        var dispatcher = mc.getEntityRenderDispatcher();
        var poses = event.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        for (var entity : mc.level.entitiesForRendering()) {
            if (entity == event.getCamera().getEntity() || entity.isRemoved()) continue;
            var image = SeamView.image(p, entity.getX(), entity.getZ(), eye.x, eye.z);
            if (image == null) continue;
            float t = event.getPartialTick().getGameTimeDeltaPartialTick(!mc.level.tickRateManager().isEntityFrozen(entity));
            double x = image.x() - eye.x, z = image.z() - eye.z;
            if (Math.abs(entity.xOld - entity.getX()) < range) {
                float way = image.overPole() ? t - 1 : 1 - t;
                x += way * (entity.xOld - entity.getX());
                z += way * (entity.zOld - entity.getZ());
            }
            double y = Mth.lerp(t, entity.yOld, entity.getY()) - eye.y;
            if (!entity.shouldRenderAtSqrDistance(x*x + y*y + z*z)) continue;
            poses.pushPose();
            poses.translate(x, y, z);
            boolean hung = entity instanceof HangingEntity; // drawn by the side it hangs on, not by its yaw
            if (image.overPole()) {
                // The far side is drawn turned round, so a heading is too.
                if (hung) poses.mulPose(Axis.YP.rotationDegrees(180));
                else turn(entity, 180);
            }
            dispatcher.render(entity, 0, 0, 0, Mth.rotLerp(t, entity.yRotO, entity.getYRot()), t, poses,
                    buffers, dispatcher.getPackedLightCoords(entity, t));
            if (image.overPole() && !hung) turn(entity, -180);
            poses.popPose();
        }
    }
}
