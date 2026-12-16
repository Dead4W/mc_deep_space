package dev.dead4w.deepspace.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.SeamView;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Vanilla's distance manager can still load terrain beyond the edge. Never simulate it twice. */
@Mixin(ServerLevel.class)
public abstract class SeamTickMixin {
    @ModifyReturnValue(method = "shouldTickBlocksAt", at = @At("RETURN"))
    private boolean deep_space$ticks(boolean allowed, long pos) {
        Planet p = Planet.of(((ServerLevel) (Object) this).dimension());
        return allowed && (p == null || SeamView.canonical(p, ChunkPos.getX(pos), ChunkPos.getZ(pos)) == null);
    }

    @ModifyReturnValue(method = "isNaturalSpawningAllowed(Lnet/minecraft/world/level/ChunkPos;)Z", at = @At("RETURN"))
    private boolean deep_space$spawns(boolean allowed, ChunkPos pos) {
        Planet p = Planet.of(((ServerLevel) (Object) this).dimension());
        return allowed && (p == null || SeamView.canonical(p, pos.x, pos.z) == null);
    }
}
