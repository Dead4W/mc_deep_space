package dev.dead4w.deepspace.mixin.sable;

import com.llamalad7.mixinextras.sugar.Local;
import dev.dead4w.deepspace.sable.ShipProximity;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.system.ticket.PhysicsChunkTicketManager;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import java.util.function.Predicate;

@Mixin(value = PhysicsChunkTicketManager.class, remap = false)
public abstract class SablePilotLoadingMixin {
    // Physics can move a ship hundreds of blocks before Minecraft positions its passengers.
    // Keep Sable's normal inhabited chunk tickets for mounted pilots and players aboard.
    @ModifyArg(method = "update", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;getPlayers(Ljava/util/function/Predicate;)Ljava/util/List;"))
    private Predicate<ServerPlayer> deep_space$includePilot(Predicate<ServerPlayer> intersects,
                                                           @Local ServerSubLevel ship) {
        return intersects.or(player -> ShipProximity.nearby(player, ship.logicalPose().position())
                || Sable.HELPER.getTrackingSubLevel(player) == ship || player.isPassenger()
                && Sable.HELPER.getContaining(player.level(), player.getRootVehicle().blockPosition()) == ship);
    }
}
