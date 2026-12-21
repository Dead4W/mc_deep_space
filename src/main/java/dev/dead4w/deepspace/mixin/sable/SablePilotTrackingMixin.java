package dev.dead4w.deepspace.mixin.sable;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.dead4w.deepspace.sable.ShipProximity;
import dev.dead4w.deepspace.sable.ShipRange;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.system.SubLevelTrackingSystem;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = SubLevelTrackingSystem.class, remap = false)
public abstract class SablePilotTrackingMixin {
    @Shadow @Final private ServerLevel level;

    // Sable 2.0.6 looks up departed players server-wide both when untracking and when
    // deleting a ship. StopTracking carries only the plot index, so a late packet can
    // delete the new ship at the same index in the player's current client level.
    @ModifyExpressionValue(method = {"tick", "lambda$serverWidePlayerSink$0"}, require = 2,
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/players/PlayerList;getPlayer(Ljava/util/UUID;)Lnet/minecraft/server/level/ServerPlayer;"))
    private ServerPlayer deep_space$sameLevelRecipient(ServerPlayer player) {
        return player != null && player.serverLevel() == level ? player : null;
    }

    // In space ships are networked out to the configured ship range (ShipRange).
    @ModifyExpressionValue(method = "shouldLoad", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/common/ModConfigSpec$DoubleValue;getAsDouble()D"))
    private double deep_space$spaceRange(double range) {
        return ShipRange.tracking(level, range);
    }

    // shouldLoad receives the live pose position. Allow delayed player updates after departure.
    @ModifyReturnValue(method = "shouldLoad", at = @At("RETURN"))
    private boolean deep_space$trackMount(boolean inRange, Player player, Vector3dc position) {
        if (inRange || (player instanceof ServerPlayer serverPlayer && ShipProximity.nearby(serverPlayer, position))) return true;
        var ship = player.isPassenger()
                ? Sable.HELPER.getContaining(player.level(), player.getRootVehicle().blockPosition())
                : Sable.HELPER.getTrackingSubLevel(player);
        return ship != null && ship.logicalPose().position() == position;
    }
}
