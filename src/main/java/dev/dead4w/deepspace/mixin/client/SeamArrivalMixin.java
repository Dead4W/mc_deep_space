package dev.dead4w.deepspace.mixin.client;

import dev.dead4w.deepspace.client.ShipFrame;
import net.minecraft.client.Minecraft;
import net.minecraft.util.thread.ReentrantBlockableEventLoop;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.locks.LockSupport;

/**
 * A move into another level is several packets, and until the last the player stands at the spawn. No frame is drawn
 * in between: they were sent together, so the rest is about to come.
 */
@Mixin(Minecraft.class)
public abstract class SeamArrivalMixin extends ReentrantBlockableEventLoop<Runnable> {
    private SeamArrivalMixin(String name) { super(name); }

    @Inject(method = "runTick", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lnet/minecraft/client/Minecraft;runAllTasks()V"))
    private void deep_space$arrive(boolean renderLevel, CallbackInfo ci) {
        if (!ShipFrame.arriving()) return;
        long end = System.nanoTime() + 50_000_000L;
        while (ShipFrame.arriving() && System.nanoTime() < end)
            if (!pollTask()) LockSupport.parkNanos(100_000L);
        ShipFrame.arrived();
    }
}
