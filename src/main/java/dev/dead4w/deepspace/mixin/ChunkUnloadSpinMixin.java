package dev.dead4w.deepspace.mixin;

import net.minecraft.server.level.ChunkMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Queue;
import java.util.function.BooleanSupplier;

/**
 * Each queued unload runs at most once a tick. A chunk on its way out that a neighbour's generation still holds puts
 * its unload straight back in the queue, and vanilla polls the queue for as long as the tick has time left: during
 * heavy generation the server thread spun on that for the rest of every tick, so chunks waiting on the main thread
 * (made full, handed to the player or to a pregenerator) waited too. Those unloads come again next tick instead.
 */
@Mixin(ChunkMap.class)
public abstract class ChunkUnloadSpinMixin {
    @Shadow @Final private Queue<Runnable> unloadQueue;

    @Unique
    private int deep_space$unloadsLeft;

    @Inject(method = "processUnloads", at = @At("HEAD"))
    private void deep_space$countUnloads(BooleanSupplier hasMoreTime, CallbackInfo ci) {
        deep_space$unloadsLeft = unloadQueue.size();
    }

    @Redirect(method = "processUnloads", at = @At(value = "INVOKE", target = "Ljava/util/Queue;poll()Ljava/lang/Object;"), require = 1)
    private Object deep_space$pollOnce(Queue<Runnable> queue) {
        return deep_space$unloadsLeft-- > 0 ? queue.poll() : null;
    }
}
