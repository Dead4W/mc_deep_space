package dev.dead4w.deepspace.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.dead4w.deepspace.planet.SeamQuery;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Predicate;

@Mixin(ProjectileUtil.class)
public abstract class SeamProjectileMixin {
    @ModifyReturnValue(method = "getEntityHitResult(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;F)Lnet/minecraft/world/phys/EntityHitResult;", at = @At("RETURN"))
    private static EntityHitResult deep_space$hit(EntityHitResult vanilla, Level level, Entity projectile,
            Vec3 start, Vec3 end, AABB search, Predicate<Entity> filter, float margin) {
        if (!(level instanceof ServerLevel server)) return vanilla;
        return SeamQuery.hit(vanilla, server, projectile, start, end, search, filter, margin);
    }
}
