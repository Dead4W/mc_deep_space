package dev.dead4w.deepspace.network;

import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/** Replace the visible faces of changed sections. An empty section evicts its previous contents. */
public record InteriorViewPayload(ResourceLocation dimension, boolean reset, List<Section> sections)
        implements CustomPacketPayload {
    public record Surface(BlockPos pos, BlockState state, int light) {}
    public record Section(SectionPos origin, List<Surface> blocks) {}

    public static final Type<InteriorViewPayload> TYPE = new Type<>(DeepSpace.id("interior_view"));
    public static final StreamCodec<FriendlyByteBuf, InteriorViewPayload> CODEC = StreamCodec.of(
            (buf, view) -> {
                buf.writeResourceLocation(view.dimension);
                buf.writeBoolean(view.reset);
                buf.writeCollection(view.sections, (out, section) -> {
                    out.writeLong(section.origin.asLong());
                    out.writeCollection(section.blocks, (b, surface) -> {
                        b.writeShort(SectionPos.sectionRelativePos(surface.pos));
                        b.writeVarInt(Block.getId(surface.state));
                        b.writeByte(surface.light);
                    });
                });
            },
            buf -> new InteriorViewPayload(buf.readResourceLocation(), buf.readBoolean(), buf.readList(in -> {
                var origin = SectionPos.of(in.readLong());
                return new Section(origin, in.readList(b -> new Surface(origin.relativeToBlockPos(b.readShort()),
                        Block.stateById(b.readVarInt()), b.readUnsignedByte())));
            })));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
