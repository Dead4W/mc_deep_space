package dev.dead4w.deepspace.network;

import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/** The exit point in plot coordinates, independent of the client's interpolation delay. */
public record ShipExitPayload(UUID ship, Vec3 point, Vec3 velocity) implements CustomPacketPayload {
    public static final Type<ShipExitPayload> TYPE = new Type<>(DeepSpace.id("ship_exit"));
    public static final StreamCodec<FriendlyByteBuf, ShipExitPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeUUID(p.ship);
                buf.writeVec3(p.point);
                buf.writeVec3(p.velocity);
            }, buf -> new ShipExitPayload(buf.readUUID(), buf.readVec3(), buf.readVec3()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
