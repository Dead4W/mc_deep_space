package dev.dead4w.deepspace.network;

import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Turn the client's own velocity after a pole crossing, including fast spectator flight. */
public record PoleTurnPayload() implements CustomPacketPayload {
    public static final PoleTurnPayload INSTANCE = new PoleTurnPayload();
    public static final Type<PoleTurnPayload> TYPE = new Type<>(DeepSpace.id("pole_turn"));
    public static final StreamCodec<FriendlyByteBuf, PoleTurnPayload> CODEC = StreamCodec.unit(INSTANCE);

    @Override
    public Type<PoleTurnPayload> type() {
        return TYPE;
    }
}
