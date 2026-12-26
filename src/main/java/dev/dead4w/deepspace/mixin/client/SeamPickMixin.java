package dev.dead4w.deepspace.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.dead4w.deepspace.client.SeamEntities;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Predicate;

/** The crosshair finds entities where they are drawn across a seam. */
@Mixin(ProjectileUtil.class)
public abstract class SeamPickMixin {
    @ModifyReturnValue(method = "getEntityHitResult(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;D)Lnet/minecraft/world/phys/EntityHitResult;", at = @At("RETURN"))
    private static EntityHitResult deep_space$pick(EntityHitResult vanilla, Entity shooter, Vec3 start, Vec3 end,
                                                   AABB box, Predicate<Entity> filter, double distance) {
        return shooter.level().isClientSide ? SeamEntities.pick(vanilla, shooter, start, end, filter, distance) : vanilla;
    }
}
