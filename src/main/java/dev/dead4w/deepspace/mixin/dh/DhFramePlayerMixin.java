package dev.dead4w.deepspace.mixin.dh;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.seibel.distanthorizons.common.wrappers.minecraft.MinecraftClientWrapper_neoforge;
import com.seibel.distanthorizons.core.pos.DhChunkPos;
import com.seibel.distanthorizons.core.pos.blockPos.DhBlockPos;
import com.seibel.distanthorizons.core.pos.blockPos.DhBlockPosMutable;
import dev.dead4w.deepspace.client.DhFrameClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** DH sees the player in its own frame ({@link dev.dead4w.deepspace.dh.DhFrame}), so a seam crossing is no jump. */
@Mixin(value = MinecraftClientWrapper_neoforge.class, remap = false)
public abstract class DhFramePlayerMixin {
    @ModifyReturnValue(method = "getPlayerBlockPos", at = @At("RETURN"))
    private DhBlockPos deep_space$frameBlock(DhBlockPos pos) {
        int o = DhFrameClient.offset();
        return o == 0 || pos == null ? pos : new DhBlockPos(pos.getX() + o, pos.getY(), pos.getZ());
    }

    @ModifyReturnValue(method = "getPlayerChunkPos", at = @At("RETURN"))
    private DhChunkPos deep_space$frameChunk(DhChunkPos pos) {
        int o = DhFrameClient.offset();
        return o == 0 || pos == null ? pos : new DhChunkPos(pos.getX() + (o >> 4), pos.getZ());
    }

    @Inject(method = "getPlayerBlockPosMutable", at = @At("RETURN"))
    private void deep_space$frameMutable(DhBlockPosMutable pos, CallbackInfo ci) {
        int o = DhFrameClient.offset();
        if (o != 0) pos.setX(pos.getX() + o);
    }
}
