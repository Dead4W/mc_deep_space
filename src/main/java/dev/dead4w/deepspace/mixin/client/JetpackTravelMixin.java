package dev.dead4w.deepspace.mixin.client;

import dev.dead4w.deepspace.client.FlightControls;
import dev.dead4w.deepspace.client.ShipFrame;
import dev.dead4w.deepspace.client.SpaceFlight;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The local player's motion with the jetpack on, or adrift in space: no air drag, thrust
 * from the suit keys; dampeners brake and hold the player against gravity; in space, pulled towards planets
 * ({@code SpaceGravity}) instead of vanilla's straight down.
 */
@Mixin(LivingEntity.class)
public abstract class JetpackTravelMixin {
    @Inject(method = "travel", at = @At("HEAD"), cancellable = true)
    private void deep_space$jetpack(Vec3 input, CallbackInfo ci) {
        if (!((Object) this instanceof LocalPlayer p) || p != Minecraft.getInstance().player) return;
        // in space, adrift unless an artificial gravity field gives weight (then vanilla walking)
        boolean space = dev.dead4w.deepspace.planet.Space.is(p.level().dimension()) && !p.getAbilities().flying && !p.isPassenger() && !p.isSpectator()
                && p.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.GRAVITY) < 1e-4;
        ShipFrame frame = ShipFrame.beforeTravel(p, space);
        boolean jet = FlightControls.jetpackActive(p);
        if (!jet && !space) return;
        boolean damp = jet && FlightControls.dampeners();
        Vec3 t = jet ? FlightControls.thrust(p) : Vec3.ZERO;
        if (space) {
            SpaceFlight.travel(p, frame, p.getDeltaMovement(), t, FlightControls.ACCEL, damp);
            ci.cancel();
            return;
        }
        Vec3 v = p.getDeltaMovement();
        if (!damp && frame == null) v = v.add(0, -p.getGravity(), 0);
        v = v.add(t.scale(FlightControls.ACCEL));
        if (damp) v = v.scale(t.lengthSqr() == 0 ? FlightControls.DAMP_STOP : FlightControls.DAMP_MOVING);
        else if (v.length() > FlightControls.MAX_FREE) v = v.normalize().scale(FlightControls.MAX_FREE);
        p.setDeltaMovement(v);
        p.move(MoverType.SELF, v);
        if (frame == null && (p.horizontalCollision || p.verticalCollision)) ShipFrame.clearDrift();
        if (frame != null) frame.afterTravel(p, v);
        p.calculateEntityAnimation(false);
        ci.cancel();
    }
}
