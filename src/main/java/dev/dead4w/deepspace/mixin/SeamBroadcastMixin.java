package dev.dead4w.deepspace.mixin;

import dev.dead4w.deepspace.planet.SeamQuery;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sounds and level events carry over seams. */
@Mixin(PlayerList.class)
public abstract class SeamBroadcastMixin {
    @Shadow @Final private MinecraftServer server;

    @Inject(method = "broadcast", at = @At("TAIL"))
    private void deep_space$echo(Player except, double x, double y, double z, double radius, ResourceKey<Level> dimension,
                                 Packet<?> packet, CallbackInfo ci) {
        if (!(packet instanceof ClientboundSoundPacket || packet instanceof ClientboundSoundEntityPacket
                || packet instanceof ClientboundLevelEventPacket)) return;
        var level = server.getLevel(dimension);
        if (level == null) return;
        var at = new Vec3(x, y, z);
        SeamQuery.echo(level, except, at, radius, frame -> {
            var there = frame.out(at);
            if (packet instanceof ClientboundSoundPacket s)
                return new ClientboundSoundPacket(s.getSound(), s.getSource(), there.x, there.y, there.z, s.getVolume(), s.getPitch(), s.getSeed());
            if (packet instanceof ClientboundSoundEntityPacket s)
                return new ClientboundSoundPacket(s.getSound(), s.getSource(), there.x, there.y, there.z, s.getVolume(), s.getPitch(), s.getSeed());
            var event = (ClientboundLevelEventPacket) packet;
            return new ClientboundLevelEventPacket(event.getType(), BlockPos.containing(frame.out(event.getPos().getCenter())),
                    event.getData(), event.isGlobalEvent());
        });
    }
}
