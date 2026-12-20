package dev.dead4w.deepspace.mixin.sable;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.ClientHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

// Sable redirects the same hook at priority 2000.
@Mixin(value = LevelRenderer.class, priority = 2100)
public abstract class SableBlockEntityCullingMixin {
    // GeckoLib renderers such as the SE Core engines use the global block entity render pass.
    @Redirect(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/client/ClientHooks;isBlockEntityRendererVisible(Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderDispatcher;Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/client/renderer/culling/Frustum;)Z"),
            require = 0)
    private <T extends BlockEntity> boolean deep_space$checkRenderedBounds(
            BlockEntityRenderDispatcher dispatcher, T blockEntity, Frustum frustum) {
        ClientSubLevel ship = Sable.HELPER.getContainingClient(blockEntity);
        if (ship == null) return ClientHooks.isBlockEntityRendererVisible(dispatcher, blockEntity, frustum);

        BlockEntityRenderer<T> renderer = dispatcher.getRenderer(blockEntity);
        if (renderer == null) return false;

        AABB bounds = renderer.getRenderBoundingBox(blockEntity);
        if (bounds.isInfinite()) return true;
        BoundingBox3d worldBounds = new BoundingBox3d(bounds);
        worldBounds.transform(ship.renderPose(), worldBounds);
        return frustum.isVisible(worldBounds.toMojang());
    }
}
