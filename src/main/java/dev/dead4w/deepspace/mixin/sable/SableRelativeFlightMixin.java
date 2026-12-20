package dev.dead4w.deepspace.mixin.sable;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.dead4w.deepspace.client.ShipFrame;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.entity_collision.SubLevelEntityCollision;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = SubLevelEntityCollision.class, remap = false)
public abstract class SableRelativeFlightMixin {
    // ShipFrame has already transported the pilot to the current pose. Sweep only
    // their own motion against this hull. Other bodies still have their full sweep.
    @WrapOperation(method = "collide", at = @At(value = "INVOKE",
            target = "Ldev/ryanhcode/sable/sublevel/SubLevel;lastPose()Ldev/ryanhcode/sable/companion/math/Pose3dc;"))
    private static Pose3dc deep_space$relativeFlight(SubLevel ship, Operation<Pose3dc> original,
                                                      @Local(argsOnly = true) Entity entity) {
        return ShipFrame.movingRelativeTo(entity, ship) ? ship.logicalPose() : original.call(ship);
    }
}
