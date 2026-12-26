package dev.dead4w.deepspace.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.SeamView;
import net.minecraft.client.renderer.entity.FishingHookRenderer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The line runs to the hook where it is seen. */
@Mixin(FishingHookRenderer.class)
public abstract class SeamLineMixin {
    @ModifyExpressionValue(method = "render(Lnet/minecraft/world/entity/projectile/FishingHook;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/projectile/FishingHook;getPosition(F)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 deep_space$line(Vec3 hook, @Local Player angler) {
        Planet planet = Planet.of(angler.level().dimension());
        var image = planet == null ? null : SeamView.image(planet, hook.x, hook.z, angler.getX(), angler.getZ());
        return image == null ? hook : new Vec3(image.x(), hook.y, image.z());
    }
}
