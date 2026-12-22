package dev.dead4w.deepspace.mixin.client;

import dev.dead4w.deepspace.client.ShipFrame;
import dev.dead4w.deepspace.client.SpaceFlight;
import dev.dead4w.deepspace.client.FreeLook;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Creative/spectator flight along the free view's own axes ({@link FreeLook}): W/S along the view, A/D to its side,
 * jump/sneak along its up. Speeds as vanilla's (flying speed, ×2 sprinting, 0.91 drag); spectators fly through blocks.
 */
@Mixin(Player.class)
public abstract class FreeLookFlyMixin {
    @Inject(method = "travel", at = @At("HEAD"), cancellable = true)
    private void deep_space$fly(Vec3 input, CallbackInfo ci) {
        if (!((Object) this instanceof LocalPlayer p) || p != Minecraft.getInstance().player) return;
        if (!p.getAbilities().flying || p.isPassenger()) return;
        ShipFrame frame = ShipFrame.beforeTravel(p, true);
        boolean free = FreeLook.on() || dev.dead4w.deepspace.planet.Space.is(p.level());
        if (!free && frame == null) return;

        float fs = p.getAbilities().getFlyingSpeed();
        float gain = fs * (p.isSprinting() ? 2 : 1);
        // LocalPlayer.aiStep already applied the world-space vertical input.
        int j = (p.input.jumping ? 1 : 0) - (p.input.shiftKeyDown ? 1 : 0);
        Vec3 v = p.getDeltaMovement().subtract(0, j * fs * 3.0F, 0);
        if (ShipFrame.ignoreDescent(p, p.input.shiftKeyDown)) j++;
        if (dev.dead4w.deepspace.planet.Space.is(p.level()) && !p.isSpectator()) {
            Vec3 thrust = FreeLook.forward().scale(p.zza).add(FreeLook.left().scale(p.xxa))
                    .add(FreeLook.up().scale(j));
            SpaceFlight.travel(p, frame, v, thrust, gain, dev.dead4w.deepspace.client.FlightControls.dampeners());
            p.resetFallDistance();
            ci.cancel();
            return;
        }
        if (free) {
            v = v.add(FreeLook.forward().scale(p.zza * gain)).add(FreeLook.left().scale(p.xxa * gain))
                    .add(FreeLook.up().scale(j * gain));
        } else {
            p.setDeltaMovement(v.add(0, j * fs * 3.0F, 0));
            p.moveRelative(gain, new Vec3(input.x, 0, input.z));
            v = p.getDeltaMovement();
        }
        p.setDeltaMovement(v);
        p.move(MoverType.SELF, v);
        if (frame == null && (p.horizontalCollision || p.verticalCollision)) ShipFrame.clearDrift();
        Vec3 drift = ShipFrame.drift(p);
        p.setDeltaMovement(p.getDeltaMovement().subtract(drift).multiply(0.91, free ? 0.91 : 0.6, 0.91).add(drift));
        if (frame != null) frame.afterTravel(p, v);
        p.resetFallDistance();
        p.calculateEntityAnimation(false);
        ci.cancel();
    }
}
