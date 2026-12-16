package dev.dead4w.deepspace.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.dead4w.deepspace.client.SeamProjection;
import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.SeamView;
import net.minecraft.world.entity.Entity;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacketData;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;


@Mixin(ClientPacketListener.class)
public abstract class SeamPacketsMixin {
    @Shadow private ClientLevel level;
    @Shadow private void enableChunkLight(LevelChunk chunk, int x, int z) { throw new AssertionError(); }
    @Shadow private void applyLightData(int x, int z, ClientboundLightUpdatePacketData data) { throw new AssertionError(); }
    @Shadow public abstract void handleForgetLevelChunk(ClientboundForgetLevelChunkPacket packet);

    // Interpolate from the adjacent image instead of flying through the whole planet.
    @WrapOperation(method = "handleTeleportEntity", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Entity;lerpTo(DDDFFI)V"))
    private void deep_space$rebase(Entity entity, double x, double y, double z, float yaw, float pitch,
                                   int steps, Operation<Void> original) {
        Planet planet = Planet.of(level.dimension());
        if (planet != null) {
            var image = SeamView.image(planet, entity.getX(), entity.getZ(), x, z);
            if (image != null) entity.moveTo(image.x(), entity.getY(), image.z(),
                    entity.getYRot() + (image.overPole() ? 180 : 0), entity.getXRot());
        }
        original.call(entity, x, y, z, yaw, pitch, steps);
    }

    @Inject(method = "handleLevelChunkWithLight", at = @At("RETURN"))
    private void deep_space$load(ClientboundLevelChunkWithLightPacket packet, CallbackInfo ci) {
        int x = packet.getX(), z = packet.getZ();
        SeamProjection.images(level, x, z, image -> {
            var chunk = SeamProjection.load(level, packet.getChunkData(), x, z, image);
            if (chunk != null) level.queueLightUpdate(() -> enableChunkLight(chunk, image.x, image.z));
        });
    }

    // Go through applyLightData itself: renderers such as Sodium mark a chunk ready to draw only there.
    // An image lies off the map, so it has no images of its own and this does not recurse further.
    @Inject(method = "applyLightData", at = @At("RETURN"))
    private void deep_space$light(int x, int z, ClientboundLightUpdatePacketData data, CallbackInfo ci) {
        SeamProjection.images(level, x, z, image ->
                applyLightData(image.x, image.z, SeamProjection.light(data, image.x, image.z, image.z != z)));
    }

    // The same for unloading: Sodium and DH forget the image as they forget a chunk from the server.
    @Inject(method = "handleForgetLevelChunk", at = @At("RETURN"))
    private void deep_space$forget(ClientboundForgetLevelChunkPacket packet, CallbackInfo ci) {
        SeamProjection.images(level, packet.pos().x, packet.pos().z, image ->
                handleForgetLevelChunk(new ClientboundForgetLevelChunkPacket(image)));
    }

    @Inject(method = "handleBlockEntityData", at = @At("RETURN"))
    private void deep_space$blockEntity(ClientboundBlockEntityDataPacket packet, CallbackInfo ci) {
        BlockPos pos = packet.getPos();
        SeamProjection.images(level, pos.getX() >> 4, pos.getZ() >> 4, image ->
                level.getBlockEntity(SeamProjection.at(pos, image), packet.getType()).ifPresent(be ->
                        be.handleUpdateTag(packet.getTag(), level.registryAccess())));
    }
}
