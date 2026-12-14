package dev.dead4w.deepspace.mixin;

import dev.dead4w.deepspace.planet.Space;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Space has no bottom: its y is the global one (planets reach ±166 000), so nothing there falls out of the world.
 * Vanilla's void below min y - 64 would otherwise kill whatever leaves a planet's southern half, players in creative
 * and spectator too (that damage bypasses invulnerability), and remove items and ships' passengers.
 */
@Mixin(Entity.class)
public abstract class SpaceNoVoidMixin {
    @Inject(method = "checkBelowWorld", at = @At("HEAD"), cancellable = true)
    private void deep_space$noVoidInSpace(CallbackInfo ci) {
        if (Space.is(((Entity) (Object) this).level())) ci.cancel();
    }
}
