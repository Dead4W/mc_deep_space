package dev.dead4w.deepspace.mixin.client;

import net.minecraft.client.MouseHandler;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * The scroll wheel in spectator mode changes the flying speed by 25% a notch (vanilla: +0.005), up to 1000 times
 * vanilla's top (0.2 → 200): planets are a million blocks around. The speed is kept over moves between levels
 * ({@link dev.dead4w.deepspace.client.SpectatorSpeed}).
 */
@Mixin(MouseHandler.class)
public abstract class SpectatorSpeedMixin {
    private static final float MAX = 200, MIN = 0.001f;

    @Redirect(method = "onScroll", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;clamp(FFF)F"))
    private float deep_space$speed(float vanilla, float min, float max) {
        // vanilla = speed + notches × 0.005: undo to get the notches
        var p = net.minecraft.client.Minecraft.getInstance().player;
        float speed = p == null ? 0.05f : p.getAbilities().getFlyingSpeed();
        float notches = Math.round((vanilla - speed) / 0.005f);
        float chosen = Mth.clamp(Math.max(speed, MIN) * (float) Math.pow(1.25, notches), MIN, MAX);
        dev.dead4w.deepspace.client.SpectatorSpeed.chose(chosen); // kept over moves into other levels
        return chosen;
    }
}
