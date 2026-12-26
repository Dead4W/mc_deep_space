package dev.dead4w.deepspace.mixin.sodium;

import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = RenderSectionManager.class, remap = false)
public interface ManagerAccessor {
    @Accessor("chunkRenderer") ChunkRenderer deep_space$renderer();
}
