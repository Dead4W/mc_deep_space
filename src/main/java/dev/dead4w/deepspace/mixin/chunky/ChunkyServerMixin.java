package dev.dead4w.deepspace.mixin.chunky;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.dead4w.deepspace.planet.SpaceChunks;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import java.util.ArrayList;
import java.util.Optional;

/** Exclude sectors from Chunky's world list and from explicit lookups, including saved tasks. */
@Pseudo
@Mixin(targets = "org.popcraft.chunky.platform.NeoForgeServer", remap = false)
public abstract class ChunkyServerMixin {
    @ModifyExpressionValue(method = "getWorlds", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/MinecraftServer;getAllLevels()Ljava/lang/Iterable;"))
    private Iterable<ServerLevel> deep_space$worlds(Iterable<ServerLevel> worlds) {
        var allowed = new ArrayList<ServerLevel>();
        for (var world : worlds) if (!SpaceChunks.emptyTerrain(world)) allowed.add(world);
        return allowed;
    }

    @ModifyExpressionValue(method = "getWorld", at = @At(value = "INVOKE",
            target = "Ljava/util/Optional;or(Ljava/util/function/Supplier;)Ljava/util/Optional;"))
    private Optional<ServerLevel> deep_space$world(Optional<ServerLevel> resolved) {
        return resolved.filter(world -> !SpaceChunks.emptyTerrain(world));
    }
}
