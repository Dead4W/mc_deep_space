package dev.dead4w.deepspace.mixin.client;

import dev.dead4w.deepspace.client.InteriorView;
import dev.dead4w.deepspace.planet.Interior;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Blocks shown below the floor of the surface level are solid to the client: it can aim at them and stand on them. */
@Mixin(Level.class)
public abstract class SeamFloorMixin {
    @Inject(method = "getBlockState", at = @At("HEAD"), cancellable = true)
    private void deep_space$state(BlockPos pos, CallbackInfoReturnable<BlockState> cir) {
        var level = (Level) (Object) this;
        if (!level.isClientSide || !Interior.under(level, pos.getY())) return;
        var state = InteriorView.state(pos);
        if (state != null) cir.setReturnValue(state);
    }

    @Inject(method = "getFluidState", at = @At("HEAD"), cancellable = true)
    private void deep_space$fluid(BlockPos pos, CallbackInfoReturnable<FluidState> cir) {
        var level = (Level) (Object) this;
        if (!level.isClientSide || !Interior.under(level, pos.getY())) return;
        var state = InteriorView.state(pos);
        if (state != null) cir.setReturnValue(state.getFluidState());
    }
}
