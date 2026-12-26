package dev.dead4w.deepspace.mixin;

import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.SeamView;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Reel in from where the angler sees the hook, or the catch is flung around the planet. */
@Mixin(FishingHook.class)
public abstract class SeamFishingMixin {
    @Shadow public abstract Player getPlayerOwner();

    @Inject(method = "retrieve", at = @At("HEAD"))
    private void deep_space$reel(ItemStack rod, CallbackInfoReturnable<Integer> cir) {
        var hook = (FishingHook) (Object) this;
        var owner = getPlayerOwner();
        var planet = Planet.of(hook.level().dimension());
        if (hook.level().isClientSide || owner == null || planet == null) return;
        var image = SeamView.image(planet, hook.getX(), hook.getZ(), owner.getX(), owner.getZ());
        if (image != null) hook.setPos(image.x(), hook.getY(), image.z());
    }
}
