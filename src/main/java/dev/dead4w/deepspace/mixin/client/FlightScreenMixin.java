package dev.dead4w.deepspace.mixin.client;

import dev.dead4w.deepspace.client.SeamlessTransition;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class FlightScreenMixin {
    // setLevel would clear the camera and draw an extra frame inside the respawn packet.
    @Inject(method = "updateScreenAndTick", at = @At("HEAD"), cancellable = true)
    private void deep_space$skipForcedFrame(Screen screen, CallbackInfo ci) {
        if (screen instanceof SeamlessTransition) {
            Minecraft mc = (Minecraft) (Object) this;
            if (mc.player == null || mc.player.isDeadOrDying()) return;
            mc.getSoundManager().stop();
            ci.cancel();
        }
    }

    // startWaitingForNewLevel opens the screen again, releasing the mouse and held keys.
    @Inject(method = "setScreen", at = @At("HEAD"), cancellable = true)
    private void deep_space$keepControls(Screen screen, CallbackInfo ci) {
        if (screen instanceof SeamlessTransition && ((Minecraft) (Object) this).screen == null) ci.cancel();
    }
}
