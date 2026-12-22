package dev.dead4w.deepspace.mixin.client;

import dev.dead4w.deepspace.client.VoidChunksClient;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Tells {@link VoidChunksClient} where the client's chunks are kept around. */
@Mixin(ClientChunkCache.class)
public abstract class VoidChunkCenterMixin {
    @Shadow @Final ClientLevel level;

    @Inject(method = "updateViewCenter", at = @At("RETURN"))
    private void deep_space$center(int x, int z, CallbackInfo ci) {
        VoidChunksClient.center(level, x, z);
    }
}
