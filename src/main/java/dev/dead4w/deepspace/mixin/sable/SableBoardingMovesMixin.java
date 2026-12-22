package dev.dead4w.deepspace.mixin.sable;

import dev.dead4w.deepspace.sable.ShipBoarding;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * While the server holds a player aboard a ship ({@link ShipBoarding}), the client's position packets are from
 * before it stood on the ship (or from a client that has not got the ship yet): drop them, here on the network
 * thread already, before Sable reads them.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class SableBoardingMovesMixin {
    @Shadow public ServerPlayer player;

    @Inject(method = "handleMovePlayer", at = @At("HEAD"), cancellable = true)
    private void deep_space$heldAboard(ServerboundMovePlayerPacket packet, CallbackInfo ci) {
        if (ShipBoarding.boarding(player)) ci.cancel();
    }
}
