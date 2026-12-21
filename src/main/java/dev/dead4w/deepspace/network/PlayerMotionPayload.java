package dev.dead4w.deepspace.network;

import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server → client: the player's velocity (blocks/tick) after a move into another level. Vanilla's motion packet
 * clamps to 3.9 blocks/tick (78 blocks/s); in space one goes thousands.
 * <p>
 * {@code own}: the move changes neither axes nor speeds (one space level to another). The client then keeps the
 * position and velocity it had, in the new level's coordinates: the server only measures a player's motion from
 * the moves it receives, which arrive in bursts, and at 1 900 blocks/s it was off by a quarter.
 */
public record PlayerMotionPayload(double x, double y, double z, boolean own) implements CustomPacketPayload {
    public static final Type<PlayerMotionPayload> TYPE = new Type<>(DeepSpace.id("player_motion"));

    public static final StreamCodec<FriendlyByteBuf, PlayerMotionPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeDouble(p.x);
                buf.writeDouble(p.y);
                buf.writeDouble(p.z);
                buf.writeBoolean(p.own);
            },
            buf -> new PlayerMotionPayload(buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readBoolean()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
