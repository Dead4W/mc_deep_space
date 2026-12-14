package dev.dead4w.deepspace.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * NeoForge makes every moving entity load the chunk it moves into, synchronously ("ensure target chunk is loaded").
 * For a player flying fast that is a full generation of a new chunk and its neighbours every tick, on the main
 * thread: ticks of a minute, and the watchdog kills the server. Players have their own chunk tickets
 * ({@code FastFlightChunksMixin} holds them back while flying fast); they skip that load, as in vanilla.
 */
@Mixin(Entity.class)
public abstract class PlayerChunkLoadMixin {
    @Redirect(method = "setPosRaw", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getChunk(II)Lnet/minecraft/world/level/chunk/LevelChunk;"))
    private LevelChunk deep_space$noForcedLoad(Level level, int x, int z) {
        if ((Object) this instanceof ServerPlayer) return null; // the result is not used
        return level.getChunk(x, z);
    }
}
