package dev.dead4w.deepspace.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.dead4w.deepspace.planet.SeamQuery;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(LivingEntity.class)
public abstract class SeamLivingMixin {
    @WrapMethod(method = "hasLineOfSight")
    private boolean deep_space$sight(Entity target, Operation<Boolean> original) {
        var viewer = (LivingEntity) (Object) this;
        if (target.level() != viewer.level() || Math.abs(target.getX() - viewer.getX()) < SeamQuery.NEAR) return original.call(target);
        var frame = SeamQuery.between(viewer, target, 128);
        if (frame == null) return false;
        boolean[] sees = new boolean[1];
        SeamQuery.borrow(target, frame, null, () -> sees[0] = original.call(target));
        return sees[0];
    }

    /** Damage is dealt, shown and dropped in the level the victim is really in. */
    @WrapMethod(method = "hurt")
    private boolean deep_space$hurt(DamageSource source, float amount, Operation<Boolean> original) {
        return SeamQuery.atHome((LivingEntity) (Object) this, () -> original.call(source, amount));
    }
}
