package dev.dead4w.deepspace.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A respawn point aboard a ship follows the ship into another level ({@code ShipPoints}). */
@Mixin(ServerPlayer.class)
public interface ServerPlayerRespawnAccessor {
    @Accessor("respawnDimension")
    void deep_space$setRespawnDimension(ResourceKey<Level> level);

    @Accessor("respawnPosition")
    void deep_space$setRespawnPosition(BlockPos pos);
}
