package dev.dead4w.deepspace.mixin.client;

import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Vanilla's far clip plane reaches down to the ground high over a planet ({@link dev.dead4w.deepspace.client.HighView}). */
@Mixin(GameRenderer.class)
public abstract class HighViewMixin {
    @Inject(method = "getDepthFar", at = @At("RETURN"), cancellable = true)
    private void deep_space$highFar(CallbackInfoReturnable<Float> cir) {
        cir.setReturnValue(dev.dead4w.deepspace.client.HighView.far(cir.getReturnValue()));
    }
}
