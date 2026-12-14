package dev.dead4w.deepspace.network;

import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

/** Client → server: far-view tiles wanted, each {level, tx, tz}. */
public record PlanetRequestPayload(ResourceLocation dim, List<int[]> tiles) implements CustomPacketPayload {
    public static final Type<PlanetRequestPayload> TYPE = new Type<>(DeepSpace.id("planet_request"));

    public static final StreamCodec<FriendlyByteBuf, PlanetRequestPayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeResourceLocation(p.dim);
                buf.writeVarInt(p.tiles.size());
                for (int[] t : p.tiles) {
                    buf.writeByte(t[0]);
                    buf.writeVarInt(t[1]);
                    buf.writeVarInt(t[2]);
                }
            },
            buf -> {
                ResourceLocation dim = buf.readResourceLocation();
                int n = Math.min(buf.readVarInt(), 512);
                List<int[]> tiles = new ArrayList<>(n);
                for (int i = 0; i < n; i++) tiles.add(new int[]{buf.readByte(), buf.readVarInt(), buf.readVarInt()});
                return new PlanetRequestPayload(dim, tiles);
            });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
