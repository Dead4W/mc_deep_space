package dev.dead4w.deepspace.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.dead4w.deepspace.planet.SpaceChunks;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Vanilla moves its whole grid of sections (15 000 of them at 12 chunks) along with the camera and works out anew
 * which are in sight. Flying fast that is every frame, half of its time, and in empty space every section is empty
 * (ships draw themselves): there the grid stays behind until the camera is slow again.
 */
@Mixin(LevelRenderer.class)
public abstract class FastFlightSectionsMixin {
    @Shadow @Nullable private ClientLevel level;
    @Shadow private int lastCameraSectionX;
    @Shadow private double prevCamX;

    /** Blocks a second. */
    @Unique
    private static final double deep_space$FAST = 1280;

    @Unique private @Nullable ClientLevel deep_space$in;
    @Unique private Vec3 deep_space$at = Vec3.ZERO;
    /** Nanoseconds the camera counts as fast after it last was. */
    @Unique
    private static final long deep_space$HOLD = 250_000_000;

    @Unique private long deep_space$time, deep_space$fastTime = System.nanoTime() - deep_space$HOLD;
    @Unique private boolean deep_space$fast, deep_space$behind;

    @Inject(method = "setupRender", at = @At("HEAD"))
    private void deep_space$speed(Camera camera, Frustum frustum, boolean captured, boolean spectator, CallbackInfo ci) {
        long now = System.nanoTime();
        Vec3 pos = camera.getPosition();
        double seconds = Math.max(1e-4, (now - deep_space$time) / 1e9);
        boolean same = level != null && level == deep_space$in;
        if (same && pos.distanceTo(deep_space$at) / seconds > deep_space$FAST) deep_space$fastTime = now;
        // a ship's motion comes in steps: a frame or two without any is not a stop
        deep_space$fast = same && now - deep_space$fastTime < deep_space$HOLD && SpaceChunks.emptyTerrain(level);
        deep_space$in = level;
        deep_space$at = pos;
        deep_space$time = now;
        if (deep_space$behind && !deep_space$fast) {
            // catch up even if the camera has stopped within the section it is in
            deep_space$behind = false;
            lastCameraSectionX = Integer.MIN_VALUE;
            prevCamX = Double.MIN_VALUE;
        }
    }

    @WrapOperation(method = "setupRender", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ViewArea;repositionCamera(DD)V"))
    private void deep_space$leaveGrid(ViewArea area, double x, double z, Operation<Void> original) {
        if (deep_space$fast) deep_space$behind = true;
        else original.call(area, x, z);
    }

    @WrapOperation(method = "setupRender", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/SectionOcclusionGraph;invalidate()V"))
    private void deep_space$leaveSight(SectionOcclusionGraph graph, Operation<Void> original) {
        if (deep_space$fast) deep_space$behind = true;
        else original.call(graph);
    }
}
