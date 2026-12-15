package dev.dead4w.deepspace.mixin.dh;

import com.seibel.distanthorizons.core.util.RenderUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** DH's far clip plane reaches down to its ground high over a planet ({@link dev.dead4w.deepspace.client.HighView}). */
@Mixin(value = RenderUtil.class, remap = false)
public abstract class DhHighViewMixin {
    @Inject(method = "getFarClipPlaneDistanceInBlocks", at = @At("RETURN"), cancellable = true)
    private static void deep_space$highFar(CallbackInfoReturnable<Float> cir) {
        cir.setReturnValue(dev.dead4w.deepspace.client.HighView.far(cir.getReturnValue()));
    }

    /** DH's near clip high up, where its LODs start to dither in: kept above the ground. */
    @Inject(method = "getHeightBasedNearClipOverrideBlockDistance", at = @At("RETURN"), cancellable = true)
    private static void deep_space$highNear(CallbackInfoReturnable<Float> cir) {
        cir.setReturnValue(dev.dead4w.deepspace.client.HighView.near(cir.getReturnValue()));
    }
}
