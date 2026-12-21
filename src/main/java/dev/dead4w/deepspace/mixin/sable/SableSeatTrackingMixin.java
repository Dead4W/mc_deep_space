package dev.dead4w.deepspace.mixin.sable;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.ryanhcode.sable.Sable;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Sable measures an entity on a ship from the player at the ship's pose of this tick, but a seated player's
 * position is still where the seat was last tick. A ship faster than the tracking range a tick (192 blocks at view
 * distance 12, about 4 000 blocks/s) so put the player's own seat out of range: the client lost it, dropped the
 * player out of it and the camera with them, while the server kept them seated. Measure from the seat at the same
 * pose instead.
 */
@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
public abstract class SableSeatTrackingMixin {
    @ModifyExpressionValue(method = "updatePlayer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/phys/Vec3;subtract(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 deep_space$fromSeat(Vec3 offset, @Local(argsOnly = true) ServerPlayer player) {
        var root = player.getRootVehicle();
        if (root == player) return offset;
        var ship = Sable.HELPER.getContaining(root);
        if (ship == null) return offset;
        Vec3 seat = ship.logicalPose().transformPosition(root.position());
        return offset.add(seat.subtract(player.position()));
    }
}
