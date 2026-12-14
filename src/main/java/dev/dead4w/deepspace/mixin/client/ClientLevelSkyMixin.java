package dev.dead4w.deepspace.mixin.client;

import dev.dead4w.deepspace.client.PlanetSky;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Sky darkens with height, stars show by day up high (PLAN.md 6.3, S5). */
@Mixin(ClientLevel.class)
public abstract class ClientLevelSkyMixin {
    /**
     * Time of day as the viewer's place on the planet sees the sun ({@link dev.dead4w.deepspace.planet.Sun}): vanilla's
     * light, sky colour, stars and sunsets then follow the local sun. Added to ClientLevel (vanilla only has the
     * interface default); space keeps its fixed time.
     */
    public float getTimeOfDay(float partialTick) {
        ClientLevel self = (ClientLevel) (Object) this;
        dev.dead4w.deepspace.planet.Planet p = dev.dead4w.deepspace.planet.Planet.of(self.dimension());
        if (p == null) return self.dimensionType().timeOfDay(self.getDayTime());
        var cam = net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        return dev.dead4w.deepspace.planet.Sun.equivalentTimeOfDay(
                dev.dead4w.deepspace.planet.Sun.local(p, cam.x, cam.z));
    }

    @Inject(method = "getSkyColor", at = @At("RETURN"), cancellable = true)
    private void deep_space$thinSky(Vec3 pos, float partialTick, CallbackInfoReturnable<Vec3> cir) {
        float k = PlanetSky.skyLeft((ClientLevel) (Object) this);
        if (k < 1) cir.setReturnValue(cir.getReturnValue().scale(k));
    }

    @Inject(method = "getStarBrightness", at = @At("RETURN"), cancellable = true)
    private void deep_space$daytimeStars(float partialTick, CallbackInfoReturnable<Float> cir) {
        float k = PlanetSky.skyLeft((ClientLevel) (Object) this);
        if (k < 1) cir.setReturnValue(Math.max(cir.getReturnValue(), (1 - k) * (1 - k)));
    }
}
