package dev.dead4w.deepspace.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.dead4w.deepspace.planet.Interior;
import dev.dead4w.deepspace.planet.SeamView;
import dev.dead4w.deepspace.planet.SpaceChunks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Cursor3D;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockCollisions;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.Level;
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

    @WrapOperation(method = "<init>", at = @At(value = "NEW", target = "net/minecraft/core/Cursor3D"))
    private Cursor3D deep_space$clipSweep(int x0, int y0, int z0, int x1, int y1, int z1,
                                          Operation<Cursor3D> original) {
        if (collisionGetter instanceof Level level) {
            // Cursor3D classifies its outer cells as faces/edges. Keep a one-cell margin
            // so blocks at build limits still get the same collision checks.
            y0 = Math.max(y0, Interior.lowest(level, level.getMinBuildHeight()) - 1);
            y1 = Math.min(y1, level.getMaxBuildHeight());
            if (y0 > y1 || SpaceChunks.outsidePlotsInSpace(level, x0, z0, x1, z1)) {
                // Inclusive endpoints with zero width make advance() return false immediately.
                return new Cursor3D(0, 0, 0, -1, 0, 0);
            }
        }
        return original.call(x0, y0, z0, x1, y1, z1);
    }

    @Redirect(method = "computeNext", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/BlockGetter;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState deep_space$collision(BlockGetter chunk, BlockPos pos) {
        if (collisionGetter instanceof Level level && Interior.under(level, pos.getY())) return level.getBlockState(pos);
        if (collisionGetter instanceof ServerLevel level && SeamView.canonical(level, pos) != null)
            return level.getBlockState(pos);
        return chunk.getBlockState(pos);
    }
}
