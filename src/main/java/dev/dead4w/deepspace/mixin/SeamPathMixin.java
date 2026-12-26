package dev.dead4w.deepspace.mixin;

import dev.dead4w.deepspace.planet.Interior;
import dev.dead4w.deepspace.planet.SeamView;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Paths are searched in chunks read directly: past an edge ask the level, which knows what is really there. */
@Mixin(PathNavigationRegion.class)
public abstract class SeamPathMixin {
    @Shadow @Final protected Level level;

    @Unique
    private boolean deep_space$outside(BlockPos pos) {
        return Interior.under(level, pos.getY()) || SeamView.canonical(level, pos) != null;
    }

    @Inject(method = "getBlockState", at = @At("HEAD"), cancellable = true)
    private void deep_space$state(BlockPos pos, CallbackInfoReturnable<BlockState> cir) {
        if (deep_space$outside(pos)) cir.setReturnValue(level.getBlockState(pos));
    }

    @Inject(method = "getFluidState", at = @At("HEAD"), cancellable = true)
    private void deep_space$fluid(BlockPos pos, CallbackInfoReturnable<FluidState> cir) {
        if (deep_space$outside(pos)) cir.setReturnValue(level.getFluidState(pos));
    }
}
