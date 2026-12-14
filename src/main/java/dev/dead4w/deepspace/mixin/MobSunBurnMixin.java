package dev.dead4w.deepspace.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.dead4w.deepspace.planet.Sun;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Undead burn by the local sun (PLAN.md 6.3), not by the time at map x = 0. */
@Mixin(Mob.class)
public abstract class MobSunBurnMixin {
    @WrapOperation(method = "isSunBurnTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;isDay()Z"))
    private boolean deep_space$localDay(Level level, Operation<Boolean> original) {
        Mob self = (Mob) (Object) this;
        return Sun.isDay(level, self.getX(), self.getZ());
    }
}
