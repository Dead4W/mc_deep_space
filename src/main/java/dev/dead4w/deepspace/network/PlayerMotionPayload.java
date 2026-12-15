package dev.dead4w.deepspace.network;

import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server → client: the player's velocity (blocks/tick) after a move into another level. Vanilla's motion packet
 * clamps to 3.9 blocks/tick (78 blocks/s); in space one goes thousands.
 */
public record PlayerMotionPayload(double x, double y, double z) implements CustomPacketPayload {
    public static final Type<PlayerMotionPayload> TYPE = new Type<>(DeepSpace.id("player_motion"));

    public static final StreamCodec<FriendlyByteBuf, PlayerMotionPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeDouble(p.x);
                buf.writeDouble(p.y);
                buf.writeDouble(p.z);
            },
            buf -> new PlayerMotionPayload(buf.readDouble(), buf.readDouble(), buf.readDouble()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
