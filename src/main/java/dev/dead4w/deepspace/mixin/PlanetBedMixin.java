package dev.dead4w.deepspace.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.dead4w.deepspace.planet.Planet;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The Moon permits beds but is not a natural dimension. Keep vanilla range, obstruction and spawn checks. */
@Mixin(ServerPlayer.class)
public abstract class PlanetBedMixin {
    @ModifyExpressionValue(method = "lambda$startSleepInBed$13", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/dimension/DimensionType;natural()Z"))
    private boolean deep_space$planetBed(boolean natural) {
        var level = ((ServerPlayer) (Object) this).level();
        return natural || level.dimensionType().bedWorks() && Planet.of(level.dimension()) != null;
    }
}
