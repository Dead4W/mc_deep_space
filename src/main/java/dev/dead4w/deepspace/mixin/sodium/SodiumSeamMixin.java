package dev.dead4w.deepspace.mixin.sodium;

import dev.dead4w.deepspace.client.SeamAfterimage;
import dev.dead4w.deepspace.client.SeamKeeper;
import dev.dead4w.deepspace.client.SeamVoxels;
import net.caffeinemc.mods.sodium.client.gl.shader.GlProgram;
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderMatrices;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.ChunkShaderInterface;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.ChunkShaderOptions;
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.Map;
import java.util.function.Consumer;

/**
 * {@link SeamAfterimage} for Sodium. Its terrain belongs to one manager per level and position of the grid: across a
 * seam the old manager is put aside and drawn from where the camera would be in its coordinates, until the new one
 * has built what is near.
 */
@Mixin(value = SodiumWorldRenderer.class, remap = false)
public abstract class SodiumSeamMixin implements SeamKeeper {
    @Shadow private ClientLevel level;
    @Shadow private RenderSectionManager renderSectionManager;
    @Shadow public abstract void reload();
    @Shadow public abstract void drawChunkLayer(RenderType layer, ChunkRenderMatrices matrices, double x, double y, double z);
    @Shadow public abstract boolean isTerrainRenderComplete();
    @Shadow public abstract boolean isSectionReady(int x, int y, int z);
    @Shadow public abstract void iterateVisibleBlockEntities(Consumer<BlockEntity> action);

    @Unique private @Nullable RenderSectionManager deep_space$old;
    @Unique private @Nullable ClientLevel deep_space$seen;
    @Unique private Vec3 deep_space$eye = Vec3.ZERO;
    @Unique private int deep_space$ready;
    @Unique private boolean deep_space$drawing, deep_space$entering;

    @Override
    public void deep_space$detach() {
        deep_space$drop();
        if (renderSectionManager == null) return;
        var entities = new ArrayList<BlockEntity>();
        iterateVisibleBlockEntities(entities::add);
        SeamAfterimage.LEFT.addAll(entities);
        deep_space$old = renderSectionManager;
        renderSectionManager = null;
        deep_space$ready = 0;
    }

    @Override
    public void deep_space$drop() {
        var old = deep_space$old;
        deep_space$old = null;
        if (old == null) return;
        // The programs are the new manager's now: the old one must not delete them.
        var programs = deep_space$programs(old);
        var next = renderSectionManager == null ? null : deep_space$programs(renderSectionManager);
        if (programs != null && next != null) {
            programs.values().removeAll(next.values());
        }
        old.destroy();
    }

    @Unique
    private static @Nullable Map<ChunkShaderOptions, GlProgram<ChunkShaderInterface>> deep_space$programs(RenderSectionManager manager) {
        return ((ManagerAccessor) manager).deep_space$renderer() instanceof ProgramsAccessor renderer ? renderer.deep_space$programs() : null;
    }

    /** Compiling the shaders again would stall the first frame after a seam. */
    @Inject(method = "initRenderer", at = @At("TAIL"))
    private void deep_space$share(CallbackInfo ci) {
        if (deep_space$old == null || renderSectionManager == null) return;
        var from = deep_space$programs(deep_space$old);
        var to = deep_space$programs(renderSectionManager);
        if (from != null && to != null) from.forEach(to::putIfAbsent);
    }

    /** Vanilla first reloads the renderer for the level being left. */
    @Inject(method = "reload", at = @At("HEAD"), cancellable = true)
    private void deep_space$leaving(CallbackInfo ci) {
        if (deep_space$entering) ci.cancel();
    }

    @Inject(method = "setLevel", at = @At("HEAD"))
    private void deep_space$entered(ClientLevel next, CallbackInfo ci) {
        deep_space$entering = false;
    }

    @Override
    public void deep_space$leave() {
        deep_space$detach();
        deep_space$entering = deep_space$old != null;
    }

    @Inject(method = "setupTerrain", at = @At("HEAD"))
    private void deep_space$jump(Camera camera, Viewport viewport, boolean spectator, boolean immediately, CallbackInfo ci) {
        var eye = camera.getPosition();
        var by = deep_space$seen == level && level != null ? SeamAfterimage.across(level, deep_space$eye, eye) : null;
        deep_space$seen = level;
        deep_space$eye = eye;
        if (by == null || renderSectionManager == null) return;
        SeamAfterimage.sodium(by);
        deep_space$detach();
        reload();
    }

    @Inject(method = "setupTerrain", at = @At("TAIL"))
    private void deep_space$update(Camera camera, Viewport viewport, boolean spectator, boolean immediately, CallbackInfo ci) {
        SeamAfterimage.frame(level);
        if (deep_space$old == null) return;
        if (SeamAfterimage.shift() == null) { // no ground in common: only its shaders were of use
            SeamAfterimage.clear();
            deep_space$drop();
            return;
        }
        deep_space$ready = !SeamVoxels.pending() && deep_space$near(camera.getPosition()) && isTerrainRenderComplete() ? deep_space$ready + 1 : 0;
        // The list of what is in sight follows the last mesh by a few frames
        if (deep_space$ready < 5 && SeamAfterimage.age() < 5_000_000_000L) return;
        deep_space$drop();
        SeamAfterimage.clear();
    }

    @Unique
    private boolean deep_space$near(Vec3 eye) {
        var at = SectionPos.of(eye);
        for (int x = -2; x <= 2; x++)
            for (int z = -2; z <= 2; z++)
                for (int y = -1; y <= 1; y++) {
                    int section = at.y() + y;
                    if (section < level.getMinSection() || section >= level.getMaxSection()) continue;
                    if (!isSectionReady(at.x() + x, section, at.z() + z)) return false;
                }
        return true;
    }

    @Inject(method = "drawChunkLayer", at = @At("TAIL"))
    private void deep_space$draw(RenderType layer, ChunkRenderMatrices matrices, double x, double y, double z, CallbackInfo ci) {
        if (deep_space$drawing) return;
        var by = SeamAfterimage.shift();
        if (deep_space$old != null && by != null) {
            var from = by.back(x, y, z);
            var view = by.pole() ? new ChunkRenderMatrices(matrices.projection(), new Matrix4f(matrices.modelView()).scale(-1, 1, -1)) : matrices;
            var now = renderSectionManager;
            renderSectionManager = deep_space$old;
            deep_space$drawing = true;
            // the new terrain wins where both are there
            GL11.glEnable(GL11.GL_POLYGON_OFFSET_FILL);
            GL11.glPolygonOffset(1, 4);
            try {
                drawChunkLayer(layer, view, from.x, from.y, from.z);
            } finally {
                GL11.glPolygonOffset(0, 0);
                GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);
                deep_space$drawing = false;
                renderSectionManager = now;
            }
        }
        SeamAfterimage.pass(layer, new Matrix4f(matrices.modelView()), new Matrix4f(matrices.projection()), x, y, z);
    }
}
