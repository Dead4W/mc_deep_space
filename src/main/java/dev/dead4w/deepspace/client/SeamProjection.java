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
import net.minecraft.world.level.block.Mirror;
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
        boolean pole = (pos.getZ() >> 4) != image.z;
        return new BlockPos(image.getMinBlockX() + (pos.getX() & 15), pos.getY(),
                image.getMinBlockZ() + ((pole ? ~pos.getZ() : pos.getZ()) & 15));
    }

    public static LevelChunk load(ClientLevel level, ClientboundLevelChunkPacketData data, int x, int z, ChunkPos to) {
        if (to.z == z) return level.getChunkSource().replaceWithPacketData(to.x, to.z, data.getReadBuffer(),
                data.getHeightmaps(), data.getBlockEntitiesTagsConsumer(to.x, to.z));
        // A pole reflects Z. Transform the palette data before the renderer observes the chunk load.
        var source = level.getChunkSource().getChunkNow(x, z);
        if (source == null) return null;
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            for (var section : source.getSections()) {
                var states = section.getStates().recreate();
                if (!section.hasOnlyAir()) {
                    for (int y = 0; y < 16; y++)
                        for (int k = 0; k < 16; k++)
                            for (int i = 0; i < 16; i++) {
                                var state = section.getBlockState(i, y, 15 - k);
                                states.getAndSetUnchecked(i, y, k, state.mirror(Mirror.LEFT_RIGHT));
                            }
                }
                var biomes = section.getBiomes().recreate();
                for (int y = 0; y < 4; y++)
                    for (int k = 0; k < 4; k++)
                        for (int i = 0; i < 4; i++)
                            biomes.getAndSetUnchecked(i, y, k, section.getNoiseBiome(i, y, 3 - k));
                new LevelChunkSection(states, biomes).write(buf);
            }
            CompoundTag heights = new CompoundTag();
            int bits = Mth.ceillog2(level.getHeight() + 1);
            for (var type : Heightmap.Types.values()) {
                String name = type.getSerializationKey();
                if (!data.getHeightmaps().contains(name)) continue;
                var from = new SimpleBitStorage(bits, 256, data.getHeightmaps().getLongArray(name));
                var target = new SimpleBitStorage(bits, 256);
                for (int i = 0; i < 256; i++) target.set(i, from.get(i ^ 240));
                heights.putLongArray(name, target.getRaw());
            }
            return level.getChunkSource().replaceWithPacketData(to.x, to.z, buf, heights,
                    sink -> data.getBlockEntitiesTagsConsumer(x, z).accept((pos, type, tag) ->
                            sink.accept(at(pos, to), type, tag)));
        } finally {
            buf.release();
        }
    }

    /** Terrain Voxel 0.2.6 stores X fastest, then Z, then Y in both resolutions. */
    public static void reflectVoxels(CompoundTag tag) {
        int[] indices = tag.getIntArray("i");
        for (int i = 0; i < indices.length; i++) indices[i] ^= 240;
        long[] coarse = tag.getLongArray("c");
        for (int i = 0; i < coarse.length; i++) coarse[i] = Long.reverseBytes(coarse[i]);
        long[] wide = tag.getLongArray("b");
        if (wide.length == 0 || wide.length % 4 != 0) return;
        long[] mirrored = new long[wide.length];
        for (int i = 0; i < wide.length; i++) {
            long rows = Long.reverseBytes(wide[i]);
            mirrored[i ^ 3] = ((rows & 0xff00ff00ff00ff00L) >>> 8) | ((rows & 0x00ff00ff00ff00ffL) << 8);
        }
        tag.putLongArray("b", mirrored);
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
            // Each Z row holds 16 four-bit light samples. Preserve X and Y.
            for (int i = 0; i < layer.length; i += 8) System.arraycopy(layer, i ^ 120, copy, i, 8);
            return copy;
        }).toList();
    }
}
