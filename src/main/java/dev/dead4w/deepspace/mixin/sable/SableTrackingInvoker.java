package dev.dead4w.deepspace.mixin.sable;

import dev.ryanhcode.sable.sublevel.system.SubLevelTrackingSystem;
import net.minecraft.world.entity.player.Player;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Sable's own decision whether a player is sent a sub-level at a position (the self-test, ShipRangeTest). */
@Mixin(value = SubLevelTrackingSystem.class, remap = false)
public interface SableTrackingInvoker {
    @Invoker("shouldLoad")
    boolean deep_space$shouldLoad(Player player, Vector3dc position);
}
