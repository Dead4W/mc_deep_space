package dev.dead4w.deepspace.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.dead4w.deepspace.planet.Space;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Vanilla holds the local player still (no movement, no position packets) until the chunk under them arrives. Flying
 * fast in space the server sends no chunks at all ({@code FastFlightChunksMixin}): the player froze every few ticks
 * and caught up in jumps, the camera with them. Space has no terrain to fall through; ships live in their own plots.
 */
@Mixin(LocalPlayer.class)
public abstract class SpacePlayerTickMixin {
    @ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;hasChunkAt(II)Z"))
    private boolean deep_space$tickInSpace(boolean loaded) {
        return loaded || Space.is(((LocalPlayer) (Object) this).level());
    }
}
