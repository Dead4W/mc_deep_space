package dev.dead4w.deepspace.network;

import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import org.joml.Quaternionf;

/**
 * A player's whole orientation in free flight ({@code FreeLook}): vanilla sends yaw and pitch only, no roll.
 * Client → server for oneself ({@code player} is ignored), then server → clients tracking that player.
 * {@code on} false: back to the usual upright body.
 */
public record PlayerTiltPayload(int player, boolean on, Quaternionf view) implements CustomPacketPayload {
    public static final Type<PlayerTiltPayload> TYPE = new Type<>(DeepSpace.id("player_tilt"));

    public static final StreamCodec<FriendlyByteBuf, PlayerTiltPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeVarInt(p.player);
                buf.writeBoolean(p.on);
                buf.writeQuaternion(p.view);
            },
            buf -> new PlayerTiltPayload(buf.readVarInt(), buf.readBoolean(), buf.readQuaternion()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
