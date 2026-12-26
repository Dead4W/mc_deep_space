package dev.dead4w.deepspace.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.dead4w.deepspace.planet.SeamQuery;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.ArrayList;
import java.util.List;

/** Items, orbs and arrows lying just across a seam are picked up. */
@Mixin(Player.class)
public abstract class SeamPickupMixin {
    @ModifyExpressionValue(method = "aiStep", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"))
    private List<Entity> deep_space$across(List<Entity> near, @Local AABB box) {
        if (!(((Entity) (Object) this).level() instanceof ServerLevel level)) return near;
        var all = new ArrayList<Entity>();
        SeamQuery.visit(level, box, (entity, bounds) -> {
            if (entity != (Object) this && !entity.isSpectator()) all.add(entity);
        });
        if (all.isEmpty()) return near;
        all.addAll(near);
        return all;
    }
}
