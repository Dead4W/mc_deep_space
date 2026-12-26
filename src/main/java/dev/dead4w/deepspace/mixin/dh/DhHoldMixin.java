package dev.dead4w.deepspace.mixin.dh;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.seibel.distanthorizons.core.level.ClientLevelModule;
import com.seibel.distanthorizons.core.pos.blockPos.DhBlockPos2D;
import com.seibel.distanthorizons.core.render.QuadTree.LodQuadTree;
import dev.dead4w.deepspace.client.DhHold;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The far ground from before a pole stays until there is new ({@link DhHold}). */
@Mixin(value = ClientLevelModule.class, remap = false)
public abstract class DhHoldMixin {
    @WrapWithCondition(method = "clientTick", at = @At(value = "INVOKE",
            target = "Lcom/seibel/distanthorizons/core/render/QuadTree/LodQuadTree;tryTick(Lcom/seibel/distanthorizons/core/pos/blockPos/DhBlockPos2D;)V"))
    private boolean deep_space$hold(LodQuadTree tree, DhBlockPos2D at) {
        return DhHold.tick((ClientLevelModule) (Object) this, tree);
    }

    @Inject(method = {"close", "stopRenderer"}, at = @At("HEAD"))
    private void deep_space$closed(CallbackInfo ci) {
        DhHold.closed((ClientLevelModule) (Object) this);
    }
}
