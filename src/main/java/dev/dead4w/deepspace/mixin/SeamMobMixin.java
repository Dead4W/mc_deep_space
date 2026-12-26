package dev.dead4w.deepspace.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.dead4w.deepspace.planet.SeamQuery;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;

/** Mobs notice, chase and shoot whoever stands across a seam. */
@Mixin(Mob.class)
public abstract class SeamMobMixin {
    @WrapMethod(method = "serverAiStep")
    private void deep_space$think(Operation<Void> original) {
        SeamQuery.think((Mob) (Object) this, original::call);
    }
}
