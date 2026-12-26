package dev.dead4w.deepspace.mixin.dh;

import com.seibel.distanthorizons.core.render.RenderParam;
import dev.dead4w.deepspace.client.DhHold;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = RenderParam.class, remap = false)
public abstract class DhHoldDrawMixin {
    // Before its copy for API users is made
    @Inject(method = "update(Lcom/seibel/distanthorizons/api/enums/rendering/EDhApiRenderPass;Lcom/seibel/distanthorizons/core/api/internal/rendering/DhRenderState;)V",
            at = @At(value = "INVOKE", target = "Lcom/seibel/distanthorizons/api/methods/events/sharedParameterObjects/DhApiRenderParam;update(Lcom/seibel/distanthorizons/api/methods/events/sharedParameterObjects/DhApiRenderParam;)V"))
    private void deep_space$hold(CallbackInfo ci) {
        DhHold.draw((RenderParam) (Object) this);
    }
}
