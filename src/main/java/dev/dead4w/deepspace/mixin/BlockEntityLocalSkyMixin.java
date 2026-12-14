package dev.dead4w.deepspace.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.dead4w.deepspace.planet.LocalSky;
import dev.dead4w.deepspace.planet.Planet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Block entities on planets (beehives, daylight sensors…) ask about day and night where they are ({@link LocalSky}). */
@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity")
public abstract class BlockEntityLocalSkyMixin {
    @Shadow
    @Final
    private BlockEntity blockEntity;

    @WrapMethod(method = "tick")
    private void deep_space$localSky(Operation<Void> original) {
        Level level = blockEntity.getLevel();
        if (level == null || level.isClientSide || Planet.of(level.dimension()) == null) {
            original.call();
            return;
        }
        BlockPos pos = blockEntity.getBlockPos();
        double[] prev = LocalSky.push(pos.getX() + 0.5, pos.getZ() + 0.5);
        try {
            original.call();
        } finally {
            LocalSky.pop(prev);
        }
    }
}
