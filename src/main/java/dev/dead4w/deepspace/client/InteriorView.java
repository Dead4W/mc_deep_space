package dev.dead4w.deepspace.client;

import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.network.InteriorViewPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

@EventBusSubscriber(modid = DeepSpace.MOD_ID, value = Dist.CLIENT)
public final class InteriorView {
    private static ResourceLocation dimension;
    private static final Map<SectionPos, InteriorViewPayload.Section> sections = new HashMap<>();

    public static void receive(InteriorViewPayload payload) {
        if (payload.reset() || !payload.dimension().equals(dimension)) sections.clear();
        dimension = payload.dimension();
        for (var section : payload.sections()) {
            if (section.blocks().isEmpty()) sections.remove(section.origin());
            else sections.put(section.origin(), section);
        }
    }

    @SubscribeEvent
    static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        sections.clear();
        dimension = null;
    }

    @SubscribeEvent
    static void render(RenderLevelStageEvent event) {
        if (sections.isEmpty() || event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || !mc.level.dimension().location().equals(dimension)) return;
        var camera = event.getCamera().getPosition();
        var stack = event.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        for (var section : sections.values()) {
            var origin = section.origin().origin();
            if (!event.getFrustum().isVisible(new AABB(origin).expandTowards(15, 15, 15))) continue;
            for (var surface : section.blocks()) {
                var pos = surface.pos();
                if (!event.getFrustum().isVisible(new AABB(pos))) continue;
                int edge = pos.getY() < mc.level.getMinBuildHeight()
                        ? mc.level.getMinBuildHeight() : mc.level.getMaxBuildHeight() - 1;
                int distance = Math.abs(edge - pos.getY());
                int light = surface.light() & 15;
                if (distance <= 15)
                    light = Math.max(light, mc.level.getMaxLocalRawBrightness(pos.atY(edge)) - distance + 1);
                stack.pushPose();
                stack.translate(pos.getX() - camera.x, pos.getY() - camera.y, pos.getZ() - camera.z);
                mc.getBlockRenderer().renderSingleBlock(surface.state(), stack, buffers,
                        LightTexture.pack(light, surface.light() >>> 4), OverlayTexture.NO_OVERLAY);
                stack.popPose();
            }
        }
        buffers.endBatch();
    }
}
