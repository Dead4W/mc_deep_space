package dev.dead4w.deepspace.mixin;

import dev.dead4w.deepspace.network.VoidChunkPayload;
import dev.dead4w.deepspace.planet.SpaceChunks;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.PlayerChunkSender;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The empty chunks of space are not sent: the client gets one per level and makes the rest ({@link VoidChunkPayload}).
 * And, in any level, the client is not told to forget a chunk that was never sent: vanilla does so for every chunk in
 * view that has not loaded, 609 packets a tick for a player who flies past them faster than they load.
 */
@Mixin(PlayerChunkSender.class)
public abstract class VoidChunkSendMixin {
    @Shadow @Final private LongSet pendingChunks;

    @Unique private final LongSet deep_space$sent = new LongOpenHashSet();
    /** The level whose empty chunk the client has. */
    @Unique private ResourceKey<Level> deep_space$sampled;

    @Inject(method = "sendNextChunks", at = @At("HEAD"))
    private void deep_space$leaveVoid(ServerPlayer player, CallbackInfo ci) {
        ServerLevel level = player.serverLevel();
        if (pendingChunks.isEmpty() || !SpaceChunks.emptyTerrain(level)) return;
        for (var it = pendingChunks.iterator(); it.hasNext(); ) {
            long pos = it.nextLong();
            LevelChunk chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(pos), ChunkPos.getZ(pos));
            if (chunk == null || !SpaceChunks.plainVoid(level, chunk)) continue;
            if (deep_space$sampled != level.dimension()) {
                deep_space$sampled = level.dimension();
                player.connection.send(new VoidChunkPayload(level.dimension().location(),
                        new ClientboundLevelChunkWithLightPacket(chunk, level.getLightEngine(), null, null)));
            }
            it.remove();
        }
    }

    @Inject(method = "sendChunk", at = @At("HEAD"))
    private static void deep_space$remember(ServerGamePacketListenerImpl listener, ServerLevel level, LevelChunk chunk, CallbackInfo ci) {
        ((VoidChunkSendMixin) (Object) listener.chunkSender).deep_space$sent.add(chunk.getPos().toLong());
    }

    @Inject(method = "dropChunk", at = @At("HEAD"), cancellable = true)
    private void deep_space$neverSent(ServerPlayer player, ChunkPos pos, CallbackInfo ci) {
        if (deep_space$sent.remove(pos.toLong())) return;
        ServerLevel level = player.serverLevel();
        if (SpaceChunks.emptyTerrain(level)) {
            // one the client made itself, and blocks came into it since
            LevelChunk chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
            if (chunk != null && !SpaceChunks.plainVoid(level, chunk)) return;
        }
        pendingChunks.remove(pos.toLong());
        ci.cancel();
    }
}
