package dev.dead4w.deepspace.mixin.client;

import dev.dead4w.deepspace.client.SeamProjection;
import dev.dead4w.deepspace.client.SeamVoxels;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.common.util.INBTSerializable;
import net.neoforged.neoforge.network.handlers.ClientPayloadHandler;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.payload.SyncAttachmentsPayload;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ClientPayloadHandler.class, remap = false)
public abstract class SeamVoxelsMixin {
    @Inject(method = "handle(Lnet/neoforged/neoforge/network/payload/SyncAttachmentsPayload;Lnet/neoforged/neoforge/network/handling/IPayloadContext;)V",
            at = @At("HEAD"), cancellable = true)
    private static void deep_space$pace(SyncAttachmentsPayload packet, IPayloadContext context, CallbackInfo ci) {
        if (SeamVoxels.defer(packet, context)) ci.cancel();
    }

    @Inject(method = "handle(Lnet/neoforged/neoforge/network/payload/SyncAttachmentsPayload;Lnet/neoforged/neoforge/network/handling/IPayloadContext;)V",
            at = @At("RETURN"))
    private static void deep_space$paced(SyncAttachmentsPayload packet, IPayloadContext context, CallbackInfo ci) {
        SeamVoxels.done();
    }

    @Inject(method = "handle(Lnet/neoforged/neoforge/network/payload/SyncAttachmentsPayload;Lnet/neoforged/neoforge/network/handling/IPayloadContext;)V",
            at = @At("RETURN"))
    @SuppressWarnings("unchecked")
    private static void deep_space$voxels(SyncAttachmentsPayload packet, IPayloadContext context, CallbackInfo ci) {
        if (!(packet.target() instanceof SyncAttachmentsPayload.ChunkTarget(var pos))
                || !(context.player().level() instanceof ClientLevel level)) return;
        var type = NeoForgeRegistries.ATTACHMENT_TYPES.get(ResourceLocation.fromNamespaceAndPath("terrain_voxel", "voxels"));
        if (type == null || !packet.types().contains(type)) return;
        SeamProjection.images(level, pos.x, pos.z, image -> SeamVoxels.later(() -> {
            var chunks = level.getChunkSource();
            var from = chunks.getChunkNow(pos.x, pos.z);
            var to = chunks.getChunkNow(image.x, image.z);
            if (from == null || to == null) return;
            var data = from.getExistingDataOrNull(type);
            if (data == null) {
                to.removeData(type);
            } else if (data instanceof INBTSerializable<?> store
                    && store.serializeNBT(level.registryAccess()) instanceof CompoundTag tag) {
                var into = (INBTSerializable<CompoundTag>) to.getData(type);
                SeamVoxels.read(to, () -> {
                    if (pos.z != image.z) SeamProjection.turnVoxels(tag);
                    into.deserializeNBT(level.registryAccess(), tag);
                });
            }
        }));
    }
}
