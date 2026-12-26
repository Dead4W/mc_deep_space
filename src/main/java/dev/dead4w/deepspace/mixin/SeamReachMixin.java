package dev.dead4w.deepspace.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.dead4w.deepspace.planet.SeamQuery;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** A container keeps the coordinates of the level it is in: its menu stays open from across a seam. */
@Mixin(Player.class)
public abstract class SeamReachMixin {
    @Shadow public abstract double blockInteractionRange();

    @ModifyReturnValue(method = "canInteractWithBlock", at = @At("RETURN"))
    private boolean deep_space$across(boolean near, BlockPos pos, double slop) {
        var player = (Player) (Object) this;
        return near || player.level() instanceof ServerLevel level && SeamQuery.reaches(level, player, pos, blockInteractionRange() + slop);
    }
}
