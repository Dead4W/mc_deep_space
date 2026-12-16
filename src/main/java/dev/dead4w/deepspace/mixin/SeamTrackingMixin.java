package dev.dead4w.deepspace.mixin;

import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.PlanetWrap;
import dev.dead4w.deepspace.planet.SeamView;
import net.minecraft.network.protocol.game.ClientboundSetChunkCacheCenterPacket;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Diff canonical chunk sets so crossing a seam retains existing watches. */
@Mixin(ChunkMap.class)
public abstract class SeamTrackingMixin {
    @Shadow @Final private ServerLevel level;
    @Shadow private void markChunkPendingToSend(ServerPlayer player, ChunkPos pos) { throw new AssertionError(); }
    @Shadow private static void dropChunk(ServerPlayer player, ChunkPos pos) { throw new AssertionError(); }

    @Inject(method = "applyChunkTrackingView", at = @At("HEAD"), cancellable = true)
    private void deep_space$trackLanding(ServerPlayer player, ChunkTrackingView requested, CallbackInfo ci) {
        if (player.level() != level) return;
        ChunkTrackingView old = player.getChunkTrackingView();
        if (old instanceof SeamView prev && prev.main().equals(requested)) {
            ci.cancel();
            return;
        }
        ChunkTrackingView next = requested;
        if (requested instanceof ChunkTrackingView.Positioned view) {
            Planet p = Planet.of(level.dimension());
            if (p != null) next = SeamView.wrap(p, view);
        }
        if (!(old instanceof SeamView) && !(next instanceof SeamView)) return;
        ci.cancel();
        // Vanilla drops everything for non-intersecting centers. Diff both areas instead,
        // dropping old chunks while the client still has the previous storage center.
        ChunkTrackingView target = next;
        old.forEach(pos -> {
            if (!target.contains(pos)) dropChunk(player, pos);
        });
        ChunkTrackingView previousMain = old instanceof SeamView seam ? seam.main() : old;
        if (requested instanceof ChunkTrackingView.Positioned view &&
                (!(previousMain instanceof ChunkTrackingView.Positioned prev) || !view.center().equals(prev.center()))) {
            player.connection.send(new ClientboundSetChunkCacheCenterPacket(view.center().x, view.center().z));
        }
        target.forEach(pos -> {
            if (!old.contains(pos)) markChunkPendingToSend(player, pos);
        });
        player.setChunkTrackingView(target);
        if (target instanceof SeamView view) PlanetWrap.preload(level, view);
    }
}
