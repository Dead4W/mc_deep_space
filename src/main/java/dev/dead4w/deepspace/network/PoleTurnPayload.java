package dev.dead4w.deepspace.network;

import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * The next teleport carries the player over a pole: (x, z) becomes ({@code sumX - x}, {@code sumZ - z}), and its own
 * velocity turns, including fast spectator flight.
 */
public record PoleTurnPayload(double sumX, double sumZ) implements CustomPacketPayload {
    public static final Type<PoleTurnPayload> TYPE = new Type<>(DeepSpace.id("pole_turn"));
    public static final StreamCodec<FriendlyByteBuf, PoleTurnPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.DOUBLE, PoleTurnPayload::sumX, ByteBufCodecs.DOUBLE, PoleTurnPayload::sumZ, PoleTurnPayload::new);

    @Override
    public Type<PoleTurnPayload> type() {
        return TYPE;
    }
}
