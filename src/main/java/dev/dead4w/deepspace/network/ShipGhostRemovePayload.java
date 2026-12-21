package dev.dead4w.deepspace.network;

import dev.dead4w.deepspace.DeepSpace;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Server → client: ships of other space levels no longer shown ({@code all}: every one, the list is empty). */
public record ShipGhostRemovePayload(boolean all, List<UUID> ids) implements CustomPacketPayload {
    public static final Type<ShipGhostRemovePayload> TYPE = new Type<>(DeepSpace.id("ship_ghost_remove"));

    public static final StreamCodec<io.netty.buffer.ByteBuf, ShipGhostRemovePayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL, ShipGhostRemovePayload::all,
            UUIDUtil.STREAM_CODEC.apply(ByteBufCodecs.list(4096)), ShipGhostRemovePayload::ids,
            ShipGhostRemovePayload::new);

    public static ShipGhostRemovePayload everything() {
        return new ShipGhostRemovePayload(true, List.of());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
