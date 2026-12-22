package dev.dead4w.deepspace.mixin.client;

import dev.dead4w.deepspace.client.FreeLook;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The mouse turns the free view about its own axes, with no pitch limit ({@link FreeLook}). */
@Mixin(Entity.class)
public abstract class FreeLookTurnMixin {
    @Inject(method = "turn", at = @At("HEAD"), cancellable = true)
    private void deep_space$freeLook(double yRot, double xRot, CallbackInfo ci) {
        if ((Object) this instanceof LocalPlayer p && p == Minecraft.getInstance().player
                && FreeLook.turn(p, yRot * 0.15, xRot * 0.15)) ci.cancel();
    }
}
