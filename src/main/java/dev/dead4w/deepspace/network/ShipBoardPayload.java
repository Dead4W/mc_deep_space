package dev.dead4w.deepspace.network;

import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * The server holds the player aboard {@code ship} at {@code point} (plot coordinates) until the client confirms
 * ({@link ShipBoardAckPayload}) the same {@code seq}. No ship: the hold is over, the client goes on where it is.
 */
public record ShipBoardPayload(int seq, @Nullable UUID ship, Vec3 point) implements CustomPacketPayload {
    public static final Type<ShipBoardPayload> TYPE = new Type<>(DeepSpace.id("ship_board"));
    public static final StreamCodec<FriendlyByteBuf, ShipBoardPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeVarInt(p.seq);
                buf.writeBoolean(p.ship != null);
                if (p.ship != null) buf.writeUUID(p.ship);
                buf.writeVec3(p.point);
            }, buf -> new ShipBoardPayload(buf.readVarInt(), buf.readBoolean() ? buf.readUUID() : null, buf.readVec3()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
