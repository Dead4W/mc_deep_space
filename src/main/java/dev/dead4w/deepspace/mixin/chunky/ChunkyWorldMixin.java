package dev.dead4w.deepspace.mixin.chunky;

import dev.dead4w.deepspace.planet.SpaceChunks;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;

/** A player or integration can supply a world directly, bypassing the server's world lookup. */
@Pseudo
@Mixin(targets = "org.popcraft.chunky.platform.NeoForgeWorld", remap = false)
public abstract class ChunkyWorldMixin {
    @Shadow @Final private ServerLevel world;

    @Inject(method = "isChunkGenerated", at = @At("HEAD"), cancellable = true)
    private void deep_space$skipCheck(int x, int z, CallbackInfoReturnable<CompletableFuture<Boolean>> cir) {
        if (SpaceChunks.emptyTerrain(world)) cir.setReturnValue(CompletableFuture.completedFuture(true));
    }

    @Inject(method = "getChunkAtAsync", at = @At("HEAD"), cancellable = true)
    private void deep_space$skipLoad(int x, int z, CallbackInfoReturnable<CompletableFuture<Void>> cir) {
        if (SpaceChunks.emptyTerrain(world)) cir.setReturnValue(CompletableFuture.completedFuture(null));
    }
}
