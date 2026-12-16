package dev.dead4w.deepspace.client;

import com.mojang.math.Axis;
import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.SeamView;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** Draw the tracked entity itself, with its current animation and equipment, in the local patch. */
@EventBusSubscriber(modid = DeepSpace.MOD_ID, value = Dist.CLIENT)
public final class SeamEntities {
    private SeamEntities() {}

    @SubscribeEvent
    static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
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
                x += (1 - t) * (entity.xOld - entity.getX());
                z += (1 - t) * (entity.zOld - entity.getZ()) * (image.overPole() ? -1 : 1);
            }
            double y = Mth.lerp(t, entity.yOld, entity.getY()) - eye.y;
            if (!entity.shouldRenderAtSqrDistance(x*x + y*y + z*z)) continue;
            poses.pushPose();
            poses.translate(x, y, z);
            if (image.overPole()) poses.mulPose(Axis.YP.rotationDegrees(180));
            dispatcher.render(entity, 0, 0, 0, Mth.rotLerp(t, entity.yRotO, entity.getYRot()), t, poses,
                    buffers, dispatcher.getPackedLightCoords(entity, t));
            poses.popPose();
        }
    }
}
