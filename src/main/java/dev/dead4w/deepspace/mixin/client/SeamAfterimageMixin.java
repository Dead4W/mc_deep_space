package dev.dead4w.deepspace.mixin.client;

import com.llamalad7.mixinextras.sugar.Local;
import dev.dead4w.deepspace.client.SeamAfterimage;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** See {@link SeamAfterimage}. */
@Mixin(LevelRenderer.class)
public abstract class SeamAfterimageMixin {
    @Shadow @Nullable private ClientLevel level;
    @Shadow @Nullable private ViewArea viewArea;
    @Shadow @Nullable private SectionRenderDispatcher sectionRenderDispatcher;
    @Shadow @Final private ObjectArrayList<SectionRenderDispatcher.RenderSection> visibleSections;
    @Unique private @Nullable ClientLevel deep_space$seen;
    @Unique private Vec3 deep_space$eye = Vec3.ZERO;

    @Inject(method = "setLevel", at = @At("HEAD"))
    private void deep_space$enter(@Nullable ClientLevel next, CallbackInfo ci) {
        SeamAfterimage.enter(level, next, viewArea, sectionRenderDispatcher);
    }

    @Inject(method = "setupRender", at = @At("HEAD"))
    private void deep_space$jump(Camera camera, Frustum frustum, boolean captured, boolean spectator, CallbackInfo ci) {
        var eye = camera.getPosition();
        if (deep_space$seen == level && level != null && viewArea != null && sectionRenderDispatcher != null)
            SeamAfterimage.jump(level, deep_space$eye, eye, viewArea, sectionRenderDispatcher);
        deep_space$seen = level;
        deep_space$eye = eye;
    }

    @Inject(method = "setupRender", at = @At("TAIL"))
    private void deep_space$update(Camera camera, Frustum frustum, boolean captured, boolean spectator, CallbackInfo ci) {
        if (level != null && viewArea != null) SeamAfterimage.update(level, viewArea, visibleSections);
    }

    @Inject(method = "renderSectionLayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/ShaderInstance;clear()V"))
    private void deep_space$draw(RenderType layer, double x, double y, double z, Matrix4f view, Matrix4f projection,
                                 CallbackInfo ci, @Local ShaderInstance shader) {
        SeamAfterimage.draw(layer, shader, view, x, y, z);
    }
}
