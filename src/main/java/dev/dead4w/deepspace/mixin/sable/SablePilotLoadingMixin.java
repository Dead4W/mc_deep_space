package dev.dead4w.deepspace.mixin.sable;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.dead4w.deepspace.sable.ShipProximity;
import dev.dead4w.deepspace.sable.ShipRange;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.system.ticket.PhysicsChunkTicketManager;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import java.util.List;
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

    // A ship that just crossed into the next level arrives before the player who flew off it, and the player's
    // server position lags theirs: the chunks around it are not loaded yet, and nobody stands in it. Keep it.
    @ModifyExpressionValue(method = "update", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;getPlayers(Ljava/util/function/Predicate;)Ljava/util/List;"))
    private List<ServerPlayer> deep_space$keepDeparted(List<ServerPlayer> inside, @Local ServerSubLevel ship) {
        if (!inside.isEmpty()) return inside;
        ServerPlayer keeper = ShipProximity.keeper(ship);
        // A ship within the ship range of a player in space (in this level or over the edge in the next) stays
        // loaded: its chunks are held (ShipRange), and a fast ship's next ones are loaded here as it reaches them.
        if (keeper != null) return List.of(keeper);
        // Sable only asks whether the list is empty
        return ShipRange.watched(ship) ? List.of(net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(ship.getLevel())) : inside;
    }
}
