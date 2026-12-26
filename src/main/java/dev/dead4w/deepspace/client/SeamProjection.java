package dev.dead4w.deepspace.client;

import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.SeamView;
import io.netty.buffer.Unpooled;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacketData;
import net.minecraft.util.Mth;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.List;
import java.util.function.Consumer;

/** Local render images only. No separate save, generation, or network watch for these coordinates. */
public final class SeamProjection {
    private SeamProjection() {}

    public static void images(ClientLevel level, int x, int z, Consumer<ChunkPos> action) {
        Planet p = Planet.of(level.dimension());
        if (p != null) SeamView.images(p, x, z, action);
    }

    public static BlockPos at(BlockPos pos, ChunkPos image) {
        return SeamView.at(pos, image);
    }

    public static LevelChunk load(ClientLevel level, ClientboundLevelChunkPacketData data, int x, int z, ChunkPos to) {
        if (to.z == z) return level.getChunkSource().replaceWithPacketData(to.x, to.z, data.getReadBuffer(),
                data.getHeightmaps(), data.getBlockEntitiesTagsConsumer(to.x, to.z));
        // Over a pole the ground is turned round. Transform the palette data before the renderer observes the chunk load.
        var source = level.getChunkSource().getChunkNow(x, z);
        if (source == null) return null;
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            for (var section : source.getSections()) {
                // Most cells face their like: read the section again and swap the cells that differ.
                var states = section.getStates().recreate();
                if (!section.hasOnlyAir()) {
                    var packed = new FriendlyByteBuf(Unpooled.buffer(section.getStates().getSerializedSize()));
                    try {
                        section.getStates().write(packed);
                        states.read(packed);
                    } finally {
                        packed.release();
                    }
                    for (int y = 0; y < 16; y++)
                        for (int k = 0; k < 8; k++)
                            for (int i = 0; i < 16; i++) {
                                var near = states.get(i, y, k);
                                var far = states.get(15 - i, y, 15 - k);
                                var first = SeamView.turn(far);
                                var last = SeamView.turn(near);
                                if (first != near) states.getAndSetUnchecked(i, y, k, first);
                                if (last != far) states.getAndSetUnchecked(15 - i, y, 15 - k, last);
                            }
                }
                var biomes = section.getBiomes().recreate();
                var biome = section.getNoiseBiome(0, 0, 0);
                if (section.getBiomes().maybeHas(other -> other != biome)) for (int y = 0; y < 4; y++)
                    for (int k = 0; k < 4; k++)
                        for (int i = 0; i < 4; i++)
                            biomes.getAndSetUnchecked(i, y, k, section.getNoiseBiome(3 - i, y, 3 - k));
                new LevelChunkSection(states, biomes).write(buf);
            }
            CompoundTag heights = new CompoundTag();
            int bits = Mth.ceillog2(level.getHeight() + 1);
            for (var type : Heightmap.Types.values()) {
                String name = type.getSerializationKey();
                if (!data.getHeightmaps().contains(name)) continue;
                var from = new SimpleBitStorage(bits, 256, data.getHeightmaps().getLongArray(name));
                var target = new SimpleBitStorage(bits, 256);
                for (int i = 0; i < 256; i++) target.set(i, from.get(i ^ 255));
                heights.putLongArray(name, target.getRaw());
            }
            return level.getChunkSource().replaceWithPacketData(to.x, to.z, buf, heights,
                    sink -> data.getBlockEntitiesTagsConsumer(x, z).accept((pos, type, tag) ->
                            sink.accept(at(pos, to), type, tag)));
        } finally {
            buf.release();
        }
    }

    /** Half a turn. Terrain Voxel 0.2.6 stores X fastest, then Z, then Y in both resolutions. */
    public static void turnVoxels(CompoundTag tag) {
        int[] indices = tag.getIntArray("i");
        for (int i = 0; i < indices.length; i++) indices[i] ^= 255;
        tag.putLongArray("c", turned(tag.getLongArray("c"), false));
        tag.putLongArray("b", turned(tag.getLongArray("b"), true));
        // The second material of a block, by the same index
        var layers = tag.getCompound("layers");
        if (layers.isEmpty()) return;
        var there = new CompoundTag();
        for (var key : layers.getAllKeys()) {
            var layer = layers.getCompound(key).copy();
            long[] mask = layer.getLongArray("mask");
            layer.putLongArray("mask", turned(mask, mask.length == 64));
            there.put(Integer.toString(Integer.parseInt(key) ^ 255), layer);
        }
        tag.put("layers", there);
    }

    /** Cells of 8 x 8 a long, or of 16 x 16 in four. */
    private static long[] turned(long[] bits, boolean wide) {
        long[] turned = new long[bits.length];
        for (int i = 0; i < bits.length; i++) turned[wide ? i ^ 3 : i] = Long.reverse(bits[i]);
        return turned;
    }

    /** The light of a chunk, as received for its image at (x, z). */
    public static ClientboundLightUpdatePacketData light(ClientboundLightUpdatePacketData data, int x, int z, boolean pole) {
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            // the packet's own layout, as its constructor reads it
            buf.writeBitSet(data.getSkyYMask());
            buf.writeBitSet(data.getBlockYMask());
            buf.writeBitSet(data.getEmptySkyYMask());
            buf.writeBitSet(data.getEmptyBlockYMask());
            buf.writeCollection(layers(data.getSkyUpdates(), pole), (out, layer) -> out.writeByteArray(layer));
            buf.writeCollection(layers(data.getBlockUpdates(), pole), (out, layer) -> out.writeByteArray(layer));
            return new ClientboundLightUpdatePacketData(buf, x, z);
        } finally {
            buf.release();
        }
    }

    private static List<byte[]> layers(List<byte[]> layers, boolean pole) {
        if (!pole) return layers;
        return layers.stream().map(layer -> {
            byte[] copy = new byte[layer.length];
            // Four bits a cell, x fastest, then z, then y: 128 bytes a height, turned end for end.
            for (int i = 0; i < layer.length; i++) copy[i] = (byte) ((layer[i ^ 127] & 15) << 4 | layer[i ^ 127] >> 4 & 15);
            return copy;
        }).toList();
    }
}
