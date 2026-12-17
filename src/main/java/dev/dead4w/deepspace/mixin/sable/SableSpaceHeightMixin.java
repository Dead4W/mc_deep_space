package dev.dead4w.deepspace.mixin.sable;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.dead4w.deepspace.planet.Space;
import dev.ryanhcode.sable.SableConfig;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Space sectors split X and Z only. A ship in low orbit can be hundreds of thousands of blocks above or below Y=0. */
@Mixin(value = ServerSubLevel.class, remap = false)
public abstract class SableSpaceHeightMixin {
    @WrapOperation(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/common/ModConfigSpec$DoubleValue;getAsDouble()D"), require = 2)
    private double deep_space$spaceHeight(ModConfigSpec.DoubleValue setting, Operation<Double> original) {
        double limit = original.call(setting);
        if (!Space.is(((ServerSubLevel) (Object) this).getLevel())) return limit;
        if (setting == SableConfig.SUB_LEVEL_REMOVE_MIN) return Math.min(limit, -30_000_000);
        if (setting == SableConfig.SUB_LEVEL_REMOVE_MAX) return Math.max(limit, 30_000_000);
        return limit;
    }
}
