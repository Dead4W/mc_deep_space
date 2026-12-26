package dev.dead4w.deepspace.mixin;

import dev.dead4w.deepspace.planet.Interior;
import dev.dead4w.deepspace.planet.SeamView;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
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
        if (Interior.under(level, pos.getY())) {
            cir.setReturnValue(Interior.read(level, pos));
            return;
        }
        BlockPos real = SeamView.canonical(level, pos);
        if (real == null || level.getChunkSource().getChunkNow(real.getX() >> 4, real.getZ() >> 4) == null) return;
        cir.setReturnValue(SeamView.state(level.getBlockState(real), real, pos));
    }

    @Inject(method = "getFluidState", at = @At("HEAD"), cancellable = true)
    private void deep_space$fluid(BlockPos pos, CallbackInfoReturnable<FluidState> cir) {
        if ((Object) this instanceof ServerLevel level && Interior.under(level, pos.getY()))
            cir.setReturnValue(Interior.read(level, pos).getFluidState());
    }

    @Inject(method = "getBlockEntity", at = @At("HEAD"), cancellable = true)
    private void deep_space$entity(BlockPos pos, CallbackInfoReturnable<net.minecraft.world.level.block.entity.BlockEntity> cir) {
        if ((Object) this instanceof ServerLevel level && Interior.under(level, pos.getY()))
            cir.setReturnValue(Interior.entity(level, pos));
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
        if (Interior.under(level, pos.getY())) {
            cir.setReturnValue(Interior.write(level, pos, state, flags, depth));
            return;
        }
        BlockPos real = SeamView.canonical(level, pos);
        if (real == null) return;
        if (level.getChunkSource().getChunkNow(real.getX() >> 4, real.getZ() >> 4) == null) {
            cir.setReturnValue(false);
            return;
        }
        cir.setReturnValue(level.setBlock(real, SeamView.state(state, pos, real), flags, depth));
    }

    @Inject(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z",
            at = @At("RETURN"))
    private void deep_space$mirror(BlockPos pos, BlockState state, int flags, int depth, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && (Object)this instanceof ServerLevel level && level.getServer().isSameThread())
            Interior.mirror(level, pos);
    }
}
