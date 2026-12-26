package dev.dead4w.deepspace.mixin.sable;

import com.llamalad7.mixinextras.sugar.Local;
import dev.dead4w.deepspace.client.ShipSeam;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.network.client.ClientSableInterpolationState;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(value = ClientSableInterpolationState.class, remap = false)
public abstract class SableSeamPoseMixin {
    @ModifyVariable(method = "receiveSnapshot", at = @At("HEAD"), argsOnly = true)
    private Pose3dc deep_space$seam(Pose3dc sent, @Local(argsOnly = true) ClientSubLevel ship) {
        return ShipSeam.receive(ship, sent);
    }
}
