package dev.dead4w.deepspace.network;

import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/** Snapshots of entities in the next level. Never insert foreign entities into the client's level or packet tracker. */
public record SeamMobsPayload(ResourceLocation dimension, List<Sample> samples) implements CustomPacketPayload {
    public record Gear(int slot, ItemStack stack) {}
    public record Sample(ClientboundAddEntityPacket pose, ClientboundSetEntityDataPacket data, List<Gear> gear, int hurt, int death) {}
    public static final Type<SeamMobsPayload> TYPE = new Type<>(DeepSpace.id("seam_mobs"));
    private static final StreamCodec<RegistryFriendlyByteBuf, Gear> GEAR = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, Gear::slot, ItemStack.STREAM_CODEC, Gear::stack, Gear::new);
    private static final StreamCodec<RegistryFriendlyByteBuf, Sample> SAMPLE = StreamCodec.composite(
            ClientboundAddEntityPacket.STREAM_CODEC, Sample::pose,
            ClientboundSetEntityDataPacket.STREAM_CODEC, Sample::data,
            GEAR.apply(ByteBufCodecs.list()), Sample::gear,
            ByteBufCodecs.VAR_INT, Sample::hurt, ByteBufCodecs.VAR_INT, Sample::death, Sample::new);
    public static final StreamCodec<RegistryFriendlyByteBuf, SeamMobsPayload> CODEC = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC, SeamMobsPayload::dimension,
            SAMPLE.apply(ByteBufCodecs.list(128)), SeamMobsPayload::samples,
            SeamMobsPayload::new);

    @Override public Type<SeamMobsPayload> type() { return TYPE; }
}
