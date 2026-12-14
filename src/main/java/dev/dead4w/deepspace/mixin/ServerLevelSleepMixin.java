package dev.dead4w.deepspace.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.players.SleepStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sleeping does not skip the night (PLAN.md 6.3: the time of day depends on where one is, so there is no one night to
 * skip): a bed is only somewhere to lie and to respawn.
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelSleepMixin {
    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/players/SleepStatus;areEnoughSleeping(I)Z"))
    private boolean deep_space$noNightSkip(SleepStatus status, int percent, Operation<Boolean> original) {
        return false;
    }

    @Inject(method = "announceSleepStatus", at = @At("HEAD"), cancellable = true)
    private void deep_space$noSleepMessage(CallbackInfo ci) {
        ci.cancel();
    }
}
