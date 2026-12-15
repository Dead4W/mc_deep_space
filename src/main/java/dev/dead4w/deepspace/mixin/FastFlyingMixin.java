package dev.dead4w.deepspace.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** Spectators and flying creative players may go as fast as they like ({@code SpectatorSpeedMixin}). */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class FastFlyingMixin {
    @ModifyConstant(method = "handleMovePlayer", constant = @Constant(floatValue = 100.0F))
    private float deep_space$fast(float limit) {
        ServerPlayer p = ((ServerGamePacketListenerImpl) (Object) this).player;
        return p.isSpectator() || p.isCreative() && p.getAbilities().flying ? Float.MAX_VALUE : limit;
    }
}
