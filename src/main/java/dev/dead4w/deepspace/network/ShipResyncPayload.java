package dev.dead4w.deepspace.network;

import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.UUID;

/** The client's previous ship disappeared while the server was still tracking it. */
public record ShipResyncPayload(UUID ship) implements CustomPacketPayload {
    public static final Type<ShipResyncPayload> TYPE = new Type<>(DeepSpace.id("ship_resync"));
    public static final StreamCodec<FriendlyByteBuf, ShipResyncPayload> CODEC = StreamCodec.of(
            (buf, p) -> buf.writeUUID(p.ship), buf -> new ShipResyncPayload(buf.readUUID()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
