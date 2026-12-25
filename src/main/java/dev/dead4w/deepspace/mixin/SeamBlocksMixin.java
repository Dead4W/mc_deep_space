package dev.dead4w.deepspace.mixin;

import dev.dead4w.deepspace.planet.SeamView;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** World-space reads and edits across an edge resolve to the resident authoritative chunk. */
@Mixin(Level.class)
public abstract class SeamBlocksMixin {
    @Inject(method = "getBlockState", at = @At("HEAD"), cancellable = true)
    private void deep_space$state(BlockPos pos, CallbackInfoReturnable<BlockState> cir) {
        if (!((Object) this instanceof ServerLevel level)) return;
        BlockPos real = SeamView.canonical(level, pos);
        if (real == null || level.getChunkSource().getChunkNow(real.getX() >> 4, real.getZ() >> 4) == null) return;
        BlockState state = level.getBlockState(real);
        cir.setReturnValue(real.getZ() == pos.getZ() ? state : state.mirror(Mirror.LEFT_RIGHT));
    }

    @ModifyVariable(method = {"getFluidState", "getBlockEntity", "removeBlockEntity"},
            at = @At("HEAD"), argsOnly = true)
    private BlockPos deep_space$read(BlockPos pos) {
        if (!((Object) this instanceof ServerLevel level)) return pos;
        BlockPos real = SeamView.canonical(level, pos);
        if (real == null || level.getChunkSource().getChunkNow(real.getX() >> 4, real.getZ() >> 4) == null) return pos;
        return real;
    }

    @Inject(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z",
            at = @At("HEAD"), cancellable = true)
    private void deep_space$write(BlockPos pos, BlockState state, int flags, int depth, CallbackInfoReturnable<Boolean> cir) {
        if (!((Object) this instanceof ServerLevel level)) return;
        BlockPos real = SeamView.canonical(level, pos);
        if (real == null) return;
        if (level.getChunkSource().getChunkNow(real.getX() >> 4, real.getZ() >> 4) == null) {
            cir.setReturnValue(false);
            return;
        }
        cir.setReturnValue(level.setBlock(real, real.getZ() == pos.getZ() ? state : state.mirror(Mirror.LEFT_RIGHT), flags, depth));
    }

    @Inject(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z",
            at = @At("RETURN"))
    private void deep_space$mirror(BlockPos pos, BlockState state, int flags, int depth, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && (Object)this instanceof ServerLevel level && level.getServer().isSameThread())
            dev.dead4w.deepspace.planet.Interior.mirror(level, pos);
    }
}
