package dev.dead4w.deepspace.mixin.sable;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Sable measures the reach to a block or entity on a ship from the player at the ship's pose of this tick. A player
 * standing on the ship is still where the ship carried them last tick when their click is handled, on the client and
 * on the server alike: a ship of 6 000 blocks/s has moved 300 blocks since, every click was "too far" and the server
 * undid the block placed or broken. Measure at the ship's last pose too.
 */
@Mixin(Player.class)
public abstract class SableReachMixin extends LivingEntity {
    protected SableReachMixin(EntityType<? extends LivingEntity> type, Level level) {
        super(type, level);
    }

    @Shadow public abstract double blockInteractionRange();
    @Shadow public abstract double entityInteractionRange();

    @ModifyReturnValue(method = "canInteractWithBlock", at = @At("RETURN"))
    private boolean deep_space$blockAtLastPose(boolean can, BlockPos pos, double slop) {
        return can || deep_space$nearAtLastPose(new AABB(pos), blockInteractionRange() + slop);
    }

    @ModifyReturnValue(method = "canInteractWithEntity(Lnet/minecraft/world/phys/AABB;D)Z", at = @At("RETURN"))
    private boolean deep_space$entityAtLastPose(boolean can, AABB box, double slop) {
        return can || deep_space$nearAtLastPose(box, entityInteractionRange() + slop);
    }

    private boolean deep_space$nearAtLastPose(AABB box, double range) {
        SubLevel ship = Sable.HELPER.getContaining(level(), box.getCenter());
        if (ship == null) return false;
        return box.distanceToSqr(ship.lastPose().transformPositionInverse(getEyePosition())) < range * range;
    }
}
