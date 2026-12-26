package dev.dead4w.deepspace.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.SeamQuery;
import dev.dead4w.deepspace.planet.SeamView;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Two points on either side of a map edge are close: despawning, targets, fishing lines and menus all ask here. */
@Mixin(Entity.class)
public abstract class SeamDistanceMixin {
    @Shadow public abstract double getX();
    @Shadow public abstract double getY();
    @Shadow public abstract double getZ();
    @Shadow public abstract Level level();

    @ModifyReturnValue(method = "distanceToSqr(DDD)D", at = @At("RETURN"))
    private double deep_space$point(double far, double x, double y, double z) {
        return deep_space$across(far, x, y, z);
    }

    @ModifyReturnValue(method = "distanceToSqr(Lnet/minecraft/world/phys/Vec3;)D", at = @At("RETURN"))
    private double deep_space$vector(double far, Vec3 at) {
        return deep_space$across(far, at.x, at.y, at.z);
    }

    @ModifyReturnValue(method = "distanceTo", at = @At("RETURN"))
    private float deep_space$entity(float far, Entity other) {
        return far < SeamQuery.NEAR ? far
                : (float) Math.sqrt(deep_space$across((double) far * far, other.getX(), other.getY(), other.getZ()));
    }

    @Unique
    private double deep_space$across(double far, double x, double y, double z) {
        if (!(far >= SeamQuery.NEAR * SeamQuery.NEAR)) return far;
        Planet planet = Planet.of(level().dimension());
        if (planet == null) return far;
        var image = SeamView.image(planet, x, z, getX(), getZ());
        return image == null ? far : Mth.square(image.x() - getX()) + Mth.square(y - getY()) + Mth.square(image.z() - getZ());
    }
}
