package dev.dead4w.deepspace.network;

import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/** World velocity at the player in blocks per tick, including hull rotation. */
public record ShipVelocityPayload(UUID ship, Vec3 velocity) implements CustomPacketPayload {
    public static final Type<ShipVelocityPayload> TYPE = new Type<>(DeepSpace.id("ship_velocity"));
    public static final StreamCodec<FriendlyByteBuf, ShipVelocityPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeUUID(p.ship);
                buf.writeVec3(p.velocity);
            }, buf -> new ShipVelocityPayload(buf.readUUID(), buf.readVec3()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
