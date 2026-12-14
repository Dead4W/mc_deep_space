package dev.dead4w.deepspace.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.dead4w.deepspace.planet.Planet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.PhantomSpawner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** On planets the level-wide "is it night" gate is skipped; {@link dev.dead4w.deepspace.planet.LocalTime} checks each player's own sky. */
@Mixin(PhantomSpawner.class)
public abstract class PhantomSpawnerMixin {
    @ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getSkyDarken()I"))
    private int deep_space$localNight(int darken, ServerLevel level) {
        return Planet.of(level.dimension()) != null ? 11 : darken;
    }
}
