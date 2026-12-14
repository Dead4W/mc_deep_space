package dev.dead4w.deepspace.mixin.sable;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * {@code moveBlocks} ends by re-sending the old positions in the target level; moving a ship to another level
 * (planet ↔ space) those positions are someone else's plot there, and Sable throws. Within one level unchanged.
 */
@Mixin(value = SubLevelAssemblyHelper.class, remap = false)
public abstract class SableMoveBlocksMixin {
    @WrapWithCondition(method = "moveBlocks", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;sendBlockUpdated(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/state/BlockState;I)V"))
    private static boolean deep_space$sameLevelOnly(ServerLevel target, BlockPos pos, BlockState a, BlockState b, int flags,
                                                 @Local(argsOnly = true) ServerLevel level) {
        return target == level;
    }
}
