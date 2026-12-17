package dev.dead4w.deepspace.mixin.sable;

import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysics;
import dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData;
import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.planet.Space;
import dev.dead4w.deepspace.planet.Planet;
import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Every sector of space ({@link Space}) has the physics of {@code dimension_physics/space.json} (no gravity, no air):
 * Sable looks them up by level name, and sector names are made at run time.
 */
@Mixin(value = DimensionPhysicsData.class, remap = false)
public abstract class SableSectorPhysicsMixin {
    @Shadow @Final static Map<ResourceKey<Level>, DimensionPhysics> DIMENSION_PHYSICS_DATA;

    @Unique
    private static final ResourceKey<Level> deep_space$SPACE = ResourceKey.create(Registries.DIMENSION, DeepSpace.id("space"));

    @Inject(method = "of", at = @At("HEAD"), cancellable = true)
    private static void deep_space$sector(Level level, CallbackInfoReturnable<DimensionPhysics> cir) {
        // Orbit continues the surface pressure curve and gravity, including data pack overrides.
        var key = level.dimension();
        if (Space.is(key)) key = deep_space$SPACE;
        else if (Planet.isOrbit(key)) key = Planet.of(key).dimension();
        else return;
        DimensionPhysics p = DIMENSION_PHYSICS_DATA.get(key);
        if (p != null) cir.setReturnValue(p);
    }
}
