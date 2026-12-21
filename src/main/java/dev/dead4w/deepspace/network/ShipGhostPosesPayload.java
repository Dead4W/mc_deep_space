package dev.dead4w.deepspace.network;

import dev.dead4w.deepspace.DeepSpace;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server → client, every tick: where the ships of other space levels ({@link ShipGhostPayload}) are, in the
 * player's own level. {@code x y z}: the pose's position there; {@code q}: its orientation (space levels do not
 * turn against each other); {@code r}: its rotation point, in plot coordinates.
 */
public record ShipGhostPosesPayload(List<Entry> poses) implements CustomPacketPayload {
    public record Entry(UUID id, double x, double y, double z, float qx, float qy, float qz, float qw,
                        double rx, double ry, double rz) {}

    public static final Type<ShipGhostPosesPayload> TYPE = new Type<>(DeepSpace.id("ship_ghost_poses"));

    public static final StreamCodec<FriendlyByteBuf, ShipGhostPosesPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeVarInt(p.poses.size());
                for (Entry e : p.poses) {
                    buf.writeUUID(e.id);
                    buf.writeDouble(e.x).writeDouble(e.y).writeDouble(e.z);
                    buf.writeFloat(e.qx).writeFloat(e.qy).writeFloat(e.qz).writeFloat(e.qw);
                    buf.writeDouble(e.rx).writeDouble(e.ry).writeDouble(e.rz);
                }
            },
            buf -> {
                int n = buf.readVarInt();
                if (n < 0 || n > 4096) throw new IllegalArgumentException(n + " ship ghost poses");
                List<Entry> list = new ArrayList<>(n);
                for (int i = 0; i < n; i++) {
                    list.add(new Entry(buf.readUUID(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                            buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(),
                            buf.readDouble(), buf.readDouble(), buf.readDouble()));
                }
                return new ShipGhostPosesPayload(list);
            });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
