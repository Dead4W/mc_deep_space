package dev.dead4w.deepspace.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.dead4w.deepspace.planet.PlanetGen;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.RandomState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** On a planet the wired noise router is re-mapped so every noise is sampled on the globe (PLAN.md 6.3). */
@Mixin(RandomState.class)
public abstract class RandomStateMixin {
    @ModifyExpressionValue(method = "<init>", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/levelgen/NoiseRouter;mapAll(Lnet/minecraft/world/level/levelgen/DensityFunction$Visitor;)Lnet/minecraft/world/level/levelgen/NoiseRouter;"))
    private NoiseRouter deep_space$sphere(NoiseRouter router) {
        return PlanetGen.wrap(router);
    }
}
