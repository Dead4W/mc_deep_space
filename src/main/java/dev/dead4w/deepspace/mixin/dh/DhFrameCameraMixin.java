package dev.dead4w.deepspace.mixin.dh;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.seibel.distanthorizons.common.wrappers.minecraft.MinecraftRenderWrapper_neoforge;
import com.seibel.distanthorizons.core.util.math.DhVec3d;
import dev.dead4w.deepspace.client.DhFrameClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** DH draws from the camera in its own frame ({@link dev.dead4w.deepspace.dh.DhFrame}). */
@Mixin(value = MinecraftRenderWrapper_neoforge.class, remap = false)
public abstract class DhFrameCameraMixin {
    @ModifyReturnValue(method = "getCameraExactPosition", at = @At("RETURN"))
    private DhVec3d deep_space$frame(DhVec3d camera) {
        int o = DhFrameClient.offset();
        if (o == 0 || camera == null) return camera;
        DhVec3d moved = camera.copy();
        moved.x += o;
        return moved;
    }
}
