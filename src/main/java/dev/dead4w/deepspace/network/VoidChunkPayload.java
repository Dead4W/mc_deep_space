package dev.dead4w.deepspace.network;

import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.resources.ResourceLocation;

/**
 * Server → client: an empty chunk of level {@code dim}, once. Every other chunk of it that does not come is the same:
 * the client makes them itself ({@code VoidChunksClient}).
 */
public record VoidChunkPayload(ResourceLocation dim, ClientboundLevelChunkWithLightPacket chunk) implements CustomPacketPayload {
    public static final Type<VoidChunkPayload> TYPE = new Type<>(DeepSpace.id("void_chunk"));

    public static final StreamCodec<RegistryFriendlyByteBuf, VoidChunkPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeResourceLocation(p.dim);
                ClientboundLevelChunkWithLightPacket.STREAM_CODEC.encode(buf, p.chunk);
            },
            buf -> new VoidChunkPayload(buf.readResourceLocation(), ClientboundLevelChunkWithLightPacket.STREAM_CODEC.decode(buf)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
