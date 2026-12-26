package dev.dead4w.deepspace.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.dead4w.deepspace.client.PoleTurn;
import dev.dead4w.deepspace.client.SeamEntities;
import dev.dead4w.deepspace.client.SeamProjection;
import dev.dead4w.deepspace.client.SeamVoxels;
import dev.dead4w.deepspace.client.ShipSeam;
import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.SeamView;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacketData;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundTakeItemEntityPacket;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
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
            if (image != null) {
                float before = entity.getYRot();
                float turned = image.overPole() ? before + 180 : before;
                entity.moveTo(image.x(), entity.getY(), image.z(), turned, entity.getXRot());
                if (image.overPole() && entity instanceof LivingEntity living) {
                    // or the model spins round to its new heading
                    float body = turned + living.yBodyRot - before, head = turned + living.yHeadRot - before;
                    living.yBodyRot = living.yBodyRotO = body;
                    living.yHeadRot = living.yHeadRotO = head;
                }
            }
        }
        original.call(entity, x, y, z, yaw, pitch, steps);
    }

    // An item is taken, and heard, where it is seen.
    @WrapOperation(method = "handleTakeItemEntity", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/client/multiplayer/ClientLevel;getEntity(I)Lnet/minecraft/world/entity/Entity;"))
    private Entity deep_space$taken(ClientLevel level, int id, Operation<Entity> original,
                                    @Local(argsOnly = true) ClientboundTakeItemEntityPacket packet, @Share("item") LocalRef<Entity> item, @Share("at") LocalRef<Vec3> at) {
        var entity = original.call(level, id);
        if (entity == null) return SeamEntities.across(id);
        var taker = level.getEntity(packet.getPlayerId());
        var planet = Planet.of(level.dimension());
        var image = taker == null || planet == null ? null : SeamView.image(planet, entity.getX(), entity.getZ(), taker.getX(), taker.getZ());
        if (image != null) {
            item.set(entity);
            at.set(entity.position());
            entity.setPos(image.x(), entity.getY(), image.z());
        }
        return entity;
    }

    // What is left of the stack stays where it lies.
    @Inject(method = "handleTakeItemEntity", at = @At("RETURN"))
    private void deep_space$rest(ClientboundTakeItemEntityPacket packet, CallbackInfo ci,
                                 @Share("item") LocalRef<Entity> item, @Share("at") LocalRef<Vec3> at) {
        if (item.get() != null && !item.get().isRemoved()) item.get().setPos(at.get());
    }

    @Inject(method = "handleMovePlayer", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/world/entity/player/Player;setPos(DDD)V"))
    private void deep_space$from(ClientboundPlayerPositionPacket packet, CallbackInfo ci, @Share("from") LocalRef<Vec3> from) {
        from.set(Minecraft.getInstance().player.position());
    }

    // Before the reply, which tells the server where the player is now.
    @Inject(method = "handleMovePlayer", at = @At(value = "INVOKE", ordinal = 0,
            target = "Lnet/minecraft/network/Connection;send(Lnet/minecraft/network/protocol/Packet;)V"))
    private void deep_space$pole(ClientboundPlayerPositionPacket packet, CallbackInfo ci, @Share("from") LocalRef<Vec3> from) {
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        PoleTurn.teleported(player, packet.getX(), packet.getZ(), packet.getRelativeArguments().contains(RelativeMovement.Z));
        if (from.get() != null) ShipSeam.player(level, from.get(), player.position());
    }

    @Inject(method = "handleLevelChunkWithLight", at = @At("RETURN"))
    private void deep_space$load(ClientboundLevelChunkWithLightPacket packet, CallbackInfo ci) {
        int x = packet.getX(), z = packet.getZ();
        SeamProjection.images(level, x, z, image -> {
            var here = level;
            Runnable load = () -> {
                var chunk = here != level ? null : SeamProjection.load(level, packet.getChunkData(), x, z, image);
                if (chunk != null) level.queueLightUpdate(() -> enableChunkLight(chunk, image.x, image.z));
            };
            // Turning a chunk takes a while, and it is read when its turn comes. A plain copy is only right now.
            if (image.z != z) SeamVoxels.chunk(load);
            else load.run();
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
