package dev.dead4w.deepspace.mixin.sodium;

import net.caffeinemc.mods.sodium.client.gl.shader.GlProgram;
import net.caffeinemc.mods.sodium.client.render.chunk.ShaderChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.ChunkShaderInterface;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.ChunkShaderOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

@Mixin(value = ShaderChunkRenderer.class, remap = false)
public interface ProgramsAccessor {
    @Accessor("programs") Map<ChunkShaderOptions, GlProgram<ChunkShaderInterface>> deep_space$programs();
}
