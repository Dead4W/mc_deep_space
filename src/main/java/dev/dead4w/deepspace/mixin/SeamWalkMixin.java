package dev.dead4w.deepspace.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.dead4w.deepspace.planet.Interior;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The ground goes on below the floor of the surface level: a mob may step down there. */
@Mixin(WalkNodeEvaluator.class)
public abstract class SeamWalkMixin extends NodeEvaluator {
    @ModifyExpressionValue(method = "*", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getMinBuildHeight()I"))
    private int deep_space$fall(int floor) {
        return Interior.lowest(mob.level(), floor);
    }

    @ModifyExpressionValue(method = "getPathTypeStatic(Lnet/minecraft/world/level/pathfinder/PathfindingContext;Lnet/minecraft/core/BlockPos$MutableBlockPos;)Lnet/minecraft/world/level/pathfinder/PathType;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/CollisionGetter;getMinBuildHeight()I"))
    private static int deep_space$ground(int floor) {
        // Only the surface level has this floor, and no level's blocks end just above it.
        return floor == Interior.FLOOR ? floor - Interior.BAND : floor;
    }
}
