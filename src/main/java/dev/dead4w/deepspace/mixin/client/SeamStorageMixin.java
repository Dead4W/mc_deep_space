package dev.dead4w.deepspace.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.dead4w.deepspace.planet.Planet;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keep both neighborhoods addressable across a center change, without copying or renaming chunks. */
@Mixin(targets = "net.minecraft.client.multiplayer.ClientChunkCache$Storage")
public abstract class SeamStorageMixin {
    @Shadow @org.spongepowered.asm.mixin.Final private int chunkRadius;
    @Shadow private volatile int viewCenterX;
    @Shadow private volatile int viewCenterZ;
    @Unique private Planet deep_space$planet;
    @Unique private int deep_space$area;

    @ModifyArg(method = "<init>", at = @At(value = "INVOKE",
            target = "Ljava/util/concurrent/atomic/AtomicReferenceArray;<init>(I)V"), index = 0)
    private int deep_space$capacity(int size) {
        deep_space$area = size;
        return size * 3;
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void deep_space$init(ClientChunkCache owner, int radius, CallbackInfo ci) {
        if (owner.getLevel() instanceof Level level) deep_space$planet = Planet.of(level.dimension());
    }

    @ModifyReturnValue(method = "getIndex", at = @At("RETURN"))
    private int deep_space$index(int index, int x, int z) {
        // Longitude shifts by half or all of the circumference. Split off the prime
        // meridian too, since a polar crossing can wrap +half back to -half.
        if (deep_space$planet != null && Math.abs(x) > 256)
            return index + (x < 0 ? 1 : 2) * deep_space$area;
        return index;
    }

    @ModifyReturnValue(method = "inRange", at = @At("RETURN"))
    private boolean deep_space$range(boolean inside, int x, int z) {
        if (inside || deep_space$planet == null) return inside;
        int h = deep_space$planet.halfC() / 16, q = deep_space$planet.quarterC() / 16;
        int dx = Math.abs(x - viewCenterX);
        if (Math.abs(dx - 2 * h) <= chunkRadius && Math.abs(z - viewCenterZ) <= chunkRadius) return true;
        // Over a pole a strip is turned about its middle: x comes out up to its width beside the half
        return Math.abs(dx - h) <= chunkRadius + Planet.STRIP + 1 &&Math.abs(Math.abs(z + viewCenterZ + 1) - 2 * q) <= chunkRadius;
    }
}
