package dev.dead4w.deepspace.mixin.dh;

import com.seibel.distanthorizons.common.wrappers.chunk.ChunkWrapper_neoforge;
import com.seibel.distanthorizons.core.pos.DhChunkPos;
import com.seibel.distanthorizons.core.wrapperInterfaces.world.ILevelWrapper;
import dev.dead4w.deepspace.dh.DhFrame;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A chunk DH reads goes into its LODs at its image beside the player ({@link DhFrame}). Its blocks are read with
 * the position masked to the chunk, so only the position DH files it under and its light sources move.
 */
@Mixin(value = ChunkWrapper_neoforge.class, remap = false)
public abstract class DhFrameChunkMixin {
    @Shadow @Final @Mutable private DhChunkPos chunkPos;
    @Shadow @Final private ChunkAccess chunk;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void deep_space$frame(ChunkAccess chunk, ILevelWrapper level, CallbackInfo ci) {
        if (!(level.getWrappedMcObject() instanceof Level mc)) return;
        int x = DhFrame.chunkX(mc.dimension(), chunkPos.getMinBlockX());
        if (x != chunkPos.getMinBlockX()) chunkPos = new DhChunkPos(x >> 4, chunkPos.getZ());
    }

    @ModifyArg(method = "lambda$getWorldBlockLightPosList$2", at = @At(value = "INVOKE",
            target = "Lcom/seibel/distanthorizons/core/pos/blockPos/DhBlockPos;<init>(III)V"), index = 0)
    private int deep_space$frameLight(int x) {
        return x + chunkPos.getMinBlockX() - chunk.getPos().getMinBlockX();
    }
}
