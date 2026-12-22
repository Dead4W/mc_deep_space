package dev.dead4w.deepspace.mixin.client;

import dev.dead4w.deepspace.client.VoidChunksClient;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A block or light change in a chunk of space the client has not made yet would be lost: the chunk is made first. */
@Mixin(ClientPacketListener.class)
public abstract class VoidChunkUpdatesMixin {
    @Shadow private ClientLevel level;

    private static final String deep_space$ON_THREAD = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/util/thread/BlockableEventLoop;)V";

    @Inject(method = "handleBlockUpdate", at = @At(value = "INVOKE", target = deep_space$ON_THREAD, shift = At.Shift.AFTER))
    private void deep_space$block(ClientboundBlockUpdatePacket packet, CallbackInfo ci) {
        VoidChunksClient.need(level, packet.getPos().getX() >> 4, packet.getPos().getZ() >> 4);
    }

    @Inject(method = "handleChunkBlocksUpdate", at = @At(value = "INVOKE", target = deep_space$ON_THREAD, shift = At.Shift.AFTER))
    private void deep_space$blocks(ClientboundSectionBlocksUpdatePacket packet, CallbackInfo ci) {
        packet.runUpdates((pos, state) -> VoidChunksClient.need(level, pos.getX() >> 4, pos.getZ() >> 4));
    }

    @Inject(method = "handleLightUpdatePacket", at = @At(value = "INVOKE", target = deep_space$ON_THREAD, shift = At.Shift.AFTER))
    private void deep_space$light(ClientboundLightUpdatePacket packet, CallbackInfo ci) {
        VoidChunksClient.need(level, packet.getX(), packet.getZ());
    }
}
