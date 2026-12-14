package dev.dead4w.deepspace.mixin;

import java.util.concurrent.Executor;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** What {@link dev.dead4w.deepspace.planet.SpaceSectors} needs to make a level while the server runs. */
@Mixin(MinecraftServer.class)
public interface MinecraftServerAccessor {
    @Accessor("executor")
    Executor deep_space$executor();

    @Accessor("storageSource")
    LevelStorageSource.LevelStorageAccess deep_space$storage();
}
