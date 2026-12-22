package dev.dead4w.deepspace.mixin.client;

import dev.dead4w.deepspace.planet.Space;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Static and rotating beams share this method. JourneyMap draws icons and labels separately. */
@Pseudo
@Mixin(targets = "journeymap.client.render.ingame.WaypointBeaconRenderer", remap = false)
abstract class JourneyMapBeaconMixin {
    @Inject(method = "renderBeamSegment", at = @At("HEAD"), cancellable = true, require = 0)
    private void deepSpace$hideBeam(CallbackInfo ci) {
        var level = Minecraft.getInstance().level;
        if (level != null && Space.is(level)) ci.cancel();
    }
}
