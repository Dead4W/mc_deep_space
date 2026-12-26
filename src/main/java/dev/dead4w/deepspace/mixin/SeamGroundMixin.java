package dev.dead4w.deepspace.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.dead4w.deepspace.planet.Interior;
import dev.dead4w.deepspace.planet.SeamView;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkSource;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A goal past the edge of the map is in the chunk across it. */
@Mixin(GroundPathNavigation.class)
public abstract class SeamGroundMixin extends PathNavigation {
    protected SeamGroundMixin(Mob mob, Level level) {
        super(mob, level);
    }

    @WrapOperation(method = "createPath(Lnet/minecraft/core/BlockPos;I)Lnet/minecraft/world/level/pathfinder/Path;", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/ChunkSource;getChunkNow(II)Lnet/minecraft/world/level/chunk/LevelChunk;"))
    private LevelChunk deep_space$goal(ChunkSource chunks, int x, int z, Operation<LevelChunk> original, @Local(argsOnly = true) BlockPos pos) {
        BlockPos real = level instanceof ServerLevel ? SeamView.canonical(level, pos) : null;
        return real == null ? original.call(chunks, x, z) : original.call(chunks, real.getX() >> 4, real.getZ() >> 4);
    }

    @WrapOperation(method = "createPath(Lnet/minecraft/core/BlockPos;I)Lnet/minecraft/world/level/pathfinder/Path;", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/LevelChunk;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState deep_space$block(LevelChunk chunk, BlockPos pos, Operation<BlockState> original) {
        if (Interior.under(level, pos.getY())) return level.getBlockState(pos);
        BlockPos real = level instanceof ServerLevel ? SeamView.canonical(level, pos) : null;
        return original.call(chunk, real == null ? pos : real);
    }
}
