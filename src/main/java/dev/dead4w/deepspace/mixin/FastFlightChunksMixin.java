package dev.dead4w.deepspace.mixin;

import dev.dead4w.deepspace.planet.SpaceChunks;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * A player flying faster than {@link #FAST} blocks a tick (spectators reach thousands) does not drag chunk loading
 * along: the chunks under the path are neither generated nor loaded until the player slows down. Otherwise the
 * server generates a whole trail of chunks and then chokes saving them as they unload (a tick of minutes, the
 * watchdog kills the server). The client shows the planet mesh where chunks are missing ({@code PlanetView}).
 */
@Mixin(ChunkMap.class)
public abstract class FastFlightChunksMixin {
    @Unique
    private static final double FAST = 8;

    /** Per player: last position seen, the game tick then, the speed (blocks a tick) then, whether that was a jump. */
    @Unique
    private final Map<ServerPlayer, double[]> deep_space$seen = new WeakHashMap<>();

    @Inject(method = "move", at = @At("HEAD"), cancellable = true)
    private void deep_space$fastFlight(ServerPlayer p, CallbackInfo ci) {
        // A pilot in a ship's seat is carried as fast as the ship. In space and orbit there is no terrain for the ship
        // to need; on a planet the ship collides with the chunks under it, so they still load.
        if (p.isPassenger() && !SpaceChunks.emptyTerrain(p.level())) return;
        long now = p.serverLevel().getGameTime();
        Vec3 pos = p.position();
        double[] s = deep_space$seen.get(p);
        if (s == null) {
            deep_space$seen.put(p, new double[]{pos.x, pos.y, pos.z, now, 0, 0});
            return;
        }
        if (now > s[3]) {
            double d = Math.sqrt((pos.x - s[0]) * (pos.x - s[0]) + (pos.y - s[1]) * (pos.y - s[1]) + (pos.z - s[2]) * (pos.z - s[2]));
            // a teleport is one jump, not flight: a big jump from slow counts only if the next one is big too
            double v = d / Math.min(now - s[3], 20);
            boolean jump = d > 512;
            s[4] = jump && s[4] < FAST && s[5] == 0 ? 0 : v;
            s[5] = jump ? 1 : 0;
            s[0] = pos.x;
            s[1] = pos.y;
            s[2] = pos.z;
            s[3] = now;
        }
        if (s[4] > FAST) ci.cancel();
    }
}
