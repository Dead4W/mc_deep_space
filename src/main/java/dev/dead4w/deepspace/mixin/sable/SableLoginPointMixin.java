package dev.dead4w.deepspace.mixin.sable;

import com.mojang.serialization.Dynamic;
import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.sable.ShipPoints;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.dimension.DimensionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A player who logs out aboard a ship is saved with a Sable login point: their place on the ship, kept in the
 * saved data of the level they were in. On login Sable reads it back while the player is loaded, before Minecraft
 * moves them into their saved dimension, so it looks in the overworld's data. Off the overworld (in space, on a
 * planet) the point is not found: the player comes back where they were, not where the ship is now, and a player
 * who logged out seated is put back on their seat at its place inside the ship's plot. The server then sends them
 * the plot's chunks as ordinary chunks, and the client drops the connection ("Cannot drop chunks in plot").
 * Put the player in their saved level first, as Minecraft does right after loading them; or in the level their
 * ship moved into while they were away ({@link ShipPoints}), which they then log in to. With the point lost (the
 * ship gone), they are not seated again.
 */
@Mixin(Entity.class)
public abstract class SableLoginPointMixin {
    @Inject(method = "load", at = @At("HEAD"))
    private void deep_space$loadInSavedLevel(CompoundTag tag, CallbackInfo ci) {
        if (!((Object) this instanceof ServerPlayer player) || !tag.hasUUID("LoginPoint")) return;
        var saved = tag.contains("Dimension")
                ? DimensionType.parseLegacy(new Dynamic<>(NbtOps.INSTANCE, tag.get("Dimension"))).result().orElse(null)
                : null;
        ServerLevel level = ShipPoints.movedTo(player.server, tag.getUUID("LoginPoint"), saved);
        if (level != null) {
            DeepSpace.LOG.info("{} logs in to {}: their ship moved there", player.getName().getString(), level.dimension().location());
            tag.putString("Dimension", level.dimension().location().toString());
        } else if (saved != null) {
            level = player.server.getLevel(saved);
        }
        if (level != null && level != player.serverLevel()) player.setServerLevel(level);
        // Lost (its ship gone): Sable leaves the seat to come back, at its place in a plot. Stay out of the plot.
        if (tag.contains("RootVehicle") && (level == null || !ShipPoints.has(player.server, level.dimension(), tag.getUUID("LoginPoint")))) {
            DeepSpace.LOG.warn("{} logs in without their ship (login point {} not found): not seated", player.getName().getString(),
                    tag.getUUID("LoginPoint"));
            tag.remove("RootVehicle");
        }
    }
}
