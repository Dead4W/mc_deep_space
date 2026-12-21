package dev.dead4w.deepspace.network;

import dev.dead4w.deepspace.DeepSpace;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server → client: a ship the player flew off crossed into another level, where it is a new sub-level. Suit
 * dampeners go on braking relative to it. {@code shift}: from the old plot's blocks to the new one's.
 */
public record ShipRenamedPayload(UUID from, UUID to, net.minecraft.core.BlockPos shift) implements CustomPacketPayload {
    public static final Type<ShipRenamedPayload> TYPE = new Type<>(DeepSpace.id("ship_renamed"));

    public static final StreamCodec<FriendlyByteBuf, ShipRenamedPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeUUID(p.from);
                buf.writeUUID(p.to);
                buf.writeBlockPos(p.shift);
            },
            buf -> new ShipRenamedPayload(buf.readUUID(), buf.readUUID(), buf.readBlockPos()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
