package dev.dead4w.deepspace.network;

import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** The client stands where {@link ShipBoardPayload} {@code seq} put it, on the ship as it sees it. */
public record ShipBoardAckPayload(int seq) implements CustomPacketPayload {
    public static final Type<ShipBoardAckPayload> TYPE = new Type<>(DeepSpace.id("ship_board_ack"));
    public static final StreamCodec<FriendlyByteBuf, ShipBoardAckPayload> CODEC = StreamCodec.of(
            (buf, p) -> buf.writeVarInt(p.seq), buf -> new ShipBoardAckPayload(buf.readVarInt()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
