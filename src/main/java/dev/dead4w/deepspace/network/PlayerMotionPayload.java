package dev.dead4w.deepspace.network;

import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.phys.Vec3;

/**
 * Server → client: the player's velocity (blocks/tick) after a move into another level. Vanilla's motion packet
 * clamps to 3.9 blocks/tick (78 blocks/s); in space one goes thousands.
 * <p>
 * {@code own}: the move changes neither axes nor speeds (one space level to another, a planet and its orbit, two
 * layers of its interior). The client then keeps the position and velocity it had, {@code shift}ed into the new
 * level's coordinates: the server only knows where the player was when its last move left, so its place would throw
 * them back by the way gone since, and measured from moves that arrive in bursts the speed was off by a quarter at
 * 1 900 blocks/s.
 */
public record PlayerMotionPayload(double x, double y, double z, boolean own, Vec3 shift) implements CustomPacketPayload {
    public static final Type<PlayerMotionPayload> TYPE = new Type<>(DeepSpace.id("player_motion"));

    public static final StreamCodec<FriendlyByteBuf, PlayerMotionPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeDouble(p.x);
                buf.writeDouble(p.y);
                buf.writeDouble(p.z);
                buf.writeBoolean(p.own);
                buf.writeVec3(p.shift);
            },
            buf -> new PlayerMotionPayload(buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readBoolean(), buf.readVec3()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
