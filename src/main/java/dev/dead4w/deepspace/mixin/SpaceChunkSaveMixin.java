package dev.dead4w.deepspace.mixin;

import dev.dead4w.deepspace.planet.SpaceChunks;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Empty chunks of space are not written to disk ({@link SpaceChunks}). */
@Mixin(ChunkMap.class)
public abstract class SpaceChunkSaveMixin {
    @Shadow
    @Final
    ServerLevel level;

    @Inject(method = "save(Lnet/minecraft/world/level/chunk/ChunkAccess;)Z", at = @At("HEAD"), cancellable = true)
    private void deep_space$skipEmptySpace(ChunkAccess chunk, CallbackInfoReturnable<Boolean> cir) {
        if (chunk.isUnsaved() && SpaceChunks.skipSave(level, chunk)) {
            chunk.setUnsaved(false);
            cir.setReturnValue(false);
        }
    }
}
