package dev.dead4w.deepspace.network;

import dev.dead4w.deepspace.DeepSpace;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server → client: the blocks of a ship in another space level (over a sector's edge, or in another body's space),
 * to be drawn where it is ({@link ShipGhostPosesPayload}). {@code min}: the plot's corner; {@code cells}: indices
 * into the plot box ({@code (y·sz + z)·sx + x}, rising), {@code states}: block state ids.
 */
public record ShipGhostPayload(UUID id, int minX, int minY, int minZ, int sx, int sy, int sz, int[] cells, int[] states)
        implements CustomPacketPayload {
    public static final Type<ShipGhostPayload> TYPE = new Type<>(DeepSpace.id("ship_ghost"));

    public static final StreamCodec<FriendlyByteBuf, ShipGhostPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeUUID(p.id);
                buf.writeVarInt(p.minX).writeVarInt(p.minY).writeVarInt(p.minZ);
                buf.writeVarInt(p.sx).writeVarInt(p.sy).writeVarInt(p.sz);
                buf.writeVarInt(p.cells.length);
                int last = -1;
                for (int i = 0; i < p.cells.length; i++) {
                    buf.writeVarInt(p.cells[i] - last); // rising: small gaps
                    last = p.cells[i];
                    buf.writeVarInt(p.states[i]);
                }
            },
            buf -> {
                UUID id = buf.readUUID();
                int x = buf.readVarInt(), y = buf.readVarInt(), z = buf.readVarInt();
                int sx = buf.readVarInt(), sy = buf.readVarInt(), sz = buf.readVarInt();
                int n = buf.readVarInt();
                if (n < 0 || n > 1 << 20) throw new IllegalArgumentException("ship ghost of " + n + " blocks");
                int[] cells = new int[n], states = new int[n];
                int last = -1;
                for (int i = 0; i < n; i++) {
                    last += buf.readVarInt();
                    cells[i] = last;
                    states[i] = buf.readVarInt();
                }
                return new ShipGhostPayload(id, x, y, z, sx, sy, sz, cells, states);
            });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
