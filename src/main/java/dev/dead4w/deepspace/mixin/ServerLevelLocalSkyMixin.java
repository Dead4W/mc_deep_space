package dev.dead4w.deepspace.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.dead4w.deepspace.planet.LocalSky;
import dev.dead4w.deepspace.planet.Planet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;

/** Entities on planets ask about day and night where they are ({@link LocalSky}). */
@Mixin(ServerLevel.class)
public abstract class ServerLevelLocalSkyMixin {
    @WrapMethod(method = "tickNonPassenger")
    private void deep_space$localSky(Entity entity, Operation<Void> original) {
        if (Planet.of(((ServerLevel) (Object) this).dimension()) == null) {
            original.call(entity);
            return;
        }
        double[] prev = LocalSky.push(entity.getX(), entity.getZ());
        try {
            original.call(entity);
        } finally {
            LocalSky.pop(prev);
        }
    }

    @WrapMethod(method = "tickPassenger")
    private void deep_space$localSkyPassenger(Entity vehicle, Entity passenger, Operation<Void> original) {
        if (Planet.of(((ServerLevel) (Object) this).dimension()) == null) {
            original.call(vehicle, passenger);
            return;
        }
        double[] prev = LocalSky.push(passenger.getX(), passenger.getZ());
        try {
            original.call(vehicle, passenger);
        } finally {
            LocalSky.pop(prev);
        }
    }
}
