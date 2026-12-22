package dev.dead4w.deepspace.mixin.client;

import dev.dead4w.deepspace.client.ShipFrame;
import dev.dead4w.deepspace.planet.Space;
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
 * Relog self-test only ({@code -Ddeepspace.selftest=relog}, {@code DeepSpaceMixinPlugin}): Deep Space leaves flight in
 * space to a flight mod (se_core), which carries the player with the ship they fly by through {@link ShipFrame}. This
 * stands in for it: a pilot in space who gives no input, flying relative to the ship as se_core's would.
 */
@Mixin(Player.class)
public abstract class TestPilotMixin {
    @Inject(method = "travel", at = @At("HEAD"), cancellable = true)
    private void deep_space$testPilot(Vec3 input, CallbackInfo ci) {
        if (!((Object) this instanceof LocalPlayer p) || p != Minecraft.getInstance().player) return;
        if (p.isPassenger() || p.isSpectator() || !Space.is(p.level())) return;
        ShipFrame frame = ShipFrame.beforeTravel(p, true);
        Vec3 v = p.getDeltaMovement();
        p.move(MoverType.SELF, v);
        if (frame != null) frame.afterTravel(p, v);
        p.resetFallDistance();
        ci.cancel();
    }
}
