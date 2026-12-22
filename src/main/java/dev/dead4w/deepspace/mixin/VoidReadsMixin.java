package dev.dead4w.deepspace.mixin;

import dev.dead4w.deepspace.planet.SpaceChunks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Reading a block loads its chunk, waiting for it, and every tick an entity reads the ones at its eyes (a wall, a
 * fluid). A pilot flying fast is in a new chunk each tick: in empty space one that is not loaded reads as air.
 */
@Mixin(Level.class)
public abstract class VoidReadsMixin {
    /** Whether this is a server level of empty terrain (it never changes): 0 not known yet, 1 yes, 2 no. */
    @Unique
    private byte deep_space$void;

    @Unique
    private boolean deep_space$unloaded(BlockPos pos) {
        if (deep_space$void == 0)
            deep_space$void = (byte) ((Object) this instanceof ServerLevel level && SpaceChunks.emptyTerrain(level) ? 1 : 2);
        return deep_space$void == 1 && SpaceChunks.unloadedVoid((ServerLevel) (Object) this, pos.getX() >> 4, pos.getZ() >> 4);
    }

    @Inject(method = "getBlockState", at = @At("HEAD"), cancellable = true)
    private void deep_space$air(BlockPos pos, CallbackInfoReturnable<BlockState> cir) {
        if (deep_space$unloaded(pos)) cir.setReturnValue(Blocks.AIR.defaultBlockState());
    }

    @Inject(method = "getFluidState", at = @At("HEAD"), cancellable = true)
    private void deep_space$noFluid(BlockPos pos, CallbackInfoReturnable<FluidState> cir) {
        if (deep_space$unloaded(pos)) cir.setReturnValue(Fluids.EMPTY.defaultFluidState());
    }
}
