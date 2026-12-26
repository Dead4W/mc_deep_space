package dev.dead4w.deepspace.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.server.network.PlayerChunkSender;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * In single player vanilla sends every pending chunk at once: a stall right after a seam. Send them as over a network,
 * the nearest first and as many a tick as the client says it can take.
 */
@Mixin(PlayerChunkSender.class)
public abstract class SeamChunkFlowMixin {
    @ModifyExpressionValue(method = "collectChunksToSend", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
            target = "Lnet/minecraft/server/network/PlayerChunkSender;memoryConnection:Z"))
    private boolean deep_space$pace(boolean local) {
        return false;
    }
}
