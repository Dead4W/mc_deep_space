package dev.dead4w.deepspace.network;

import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server → client: one tile of a planet's far-view map ({@link dev.dead4w.deepspace.planet.PlanetTiles}), packed. */
public record PlanetTilePayload(ResourceLocation dim, int level, int tx, int tz, byte[] data) implements CustomPacketPayload {
    public static final Type<PlanetTilePayload> TYPE = new Type<>(DeepSpace.id("planet_tile"));

    public static final StreamCodec<FriendlyByteBuf, PlanetTilePayload> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeResourceLocation(p.dim);
                buf.writeByte(p.level);
                buf.writeVarInt(p.tx);
                buf.writeVarInt(p.tz);
                buf.writeByteArray(p.data);
            },
            buf -> new PlanetTilePayload(buf.readResourceLocation(), buf.readByte(), buf.readVarInt(), buf.readVarInt(),
                    buf.readByteArray(1 << 20)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
