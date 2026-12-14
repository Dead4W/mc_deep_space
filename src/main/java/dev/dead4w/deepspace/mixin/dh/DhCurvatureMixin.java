package dev.dead4w.deepspace.mixin.dh;

import com.seibel.distanthorizons.core.config.Config;
import com.seibel.distanthorizons.core.config.eventHandlers.WorldCurvatureConfigEventHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * DH rounds any curvature ratio between 1 and 49 up to 50; our planets need more curvature than that (the Overworld
 * is 1/38 of the Earth: {@link dev.dead4w.deepspace.client.DhCurvature}). Ratios from 1 up are left as set.
 */
@Mixin(value = WorldCurvatureConfigEventHandler.class, remap = false)
public abstract class DhCurvatureMixin {
    @Inject(method = "onConfigValueSet", at = @At("HEAD"), cancellable = true)
    private void deep_space$keepSmallRatio(CallbackInfo ci) {
        Integer v = Config.Client.Advanced.Graphics.Experimental.earthCurveRatio.get();
        if (v != null && v != 0) ci.cancel();
    }
}
