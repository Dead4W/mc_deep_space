package dev.dead4w.deepspace.mixin.sable;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.dead4w.deepspace.planet.Space;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.entity_collision.SubLevelEntityCollision;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

@Mixin(value = SubLevelEntityCollision.class, remap = false)
public abstract class SableCollisionBoundsMixin {
    // Sable sweeps between poses in plot coordinates. At orbital speed even a small
    // ship can sweep millions of empty cells, repeated for every collision substep.
    @WrapOperation(method = "collide", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/core/BlockPos;betweenClosed(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;)Ljava/lang/Iterable;"))
    private static Iterable<BlockPos> deep_space$clipToPlot(BlockPos min, BlockPos max,
            Operation<Iterable<BlockPos>> original, @Local(ordinal = 1) SubLevel ship) {
        if (!Space.is(ship.getLevel())) return original.call(min, max);
        var box = ship.getPlot().getBoundingBox();
        if (box == null) return List.of();
        int x0 = Math.max(min.getX(), box.minX()), x1 = Math.min(max.getX(), box.maxX());
        int y0 = Math.max(min.getY(), box.minY()), y1 = Math.min(max.getY(), box.maxY());
        int z0 = Math.max(min.getZ(), box.minZ()), z1 = Math.min(max.getZ(), box.maxZ());
        // betweenClosed sorts reversed endpoints, so reject disjoint ranges first.
        if (x0 > x1 || y0 > y1 || z0 > z1) return List.of();
        return original.call(new BlockPos(x0, y0, z0), new BlockPos(x1, y1, z1));
    }
}
