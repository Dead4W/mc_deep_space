package dev.dead4w.deepspace.mixin;

import dev.dead4w.deepspace.planet.SeamView;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockCollisions;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Collision queries normally bypass Level and read the cached terrain chunk directly. */
@Mixin(BlockCollisions.class)
public abstract class SeamCollisionMixin {
    @Shadow @Final private CollisionGetter collisionGetter;

    @Redirect(method = "computeNext", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/BlockGetter;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState deep_space$collision(BlockGetter chunk, BlockPos pos) {
        if (collisionGetter instanceof ServerLevel level && SeamView.canonical(level, pos) != null)
            return level.getBlockState(pos);
        return chunk.getBlockState(pos);
    }
}
