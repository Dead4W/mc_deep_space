package dev.dead4w.deepspace.client;

import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.planet.Interior;
import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.SeamQuery;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.CompiledSection;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Crossing a seam moves the camera to other coordinates or into another level, and vanilla builds every mesh in sight
 * anew: the world would go blank for some frames. The meshes built before the crossing are the same ground, so they
 * are drawn at its new coordinates, each until its successor is in sight.
 */
@EventBusSubscriber(modid = DeepSpace.MOD_ID, value = Dist.CLIENT)
public final class SeamAfterimage {
    private SeamAfterimage() {}

    /** A point of the old coordinates in the new ones: x and z turned round first over a pole. */
    public record Shift(int dx, int dy, int dz, boolean pole) {
        /** Where the old coordinates have a point of the new ones. */
        public Vec3 back(double x, double y, double z) {
            return pole ? new Vec3(dx - x, y - dy, dz - z) : new Vec3(x - dx, y - dy, z - dz);
        }

        BlockPos section(BlockPos o) {
            return pole ? new BlockPos(dx - 16 - o.getX(), o.getY() + dy, dz - 16 - o.getZ()) : o.offset(dx, dy, dz);
        }
    }

    /** The mesh of one section. */
    interface Piece {
        BlockPos origin();
        @Nullable VertexBuffer buffer(RenderType layer);
        void release();
    }

    private record Built(RenderSection section) implements Piece {
        @Override public BlockPos origin() { return section.getOrigin(); }
        @Override public VertexBuffer buffer(RenderType layer) {
            return section.getCompiled().isEmpty(layer) ? null : section.getBuffer(layer);
        }
        @Override public void release() { recycle(section); }
    }

    // Creating and deleting the buffers of a whole grid takes longer than a frame: sections go on to the next grid.
    private static final java.util.ArrayDeque<RenderSection> SPARE = new java.util.ArrayDeque<>();
    private static final int SPARES = 16384;
    private static @Nullable SectionRenderDispatcher owner;

    private static void recycle(RenderSection section) {
        section.cancelTasks();
        if (owner != null && SPARE.size() < SPARES) SPARE.add(section);
        else section.releaseBuffers();
    }

    /** A section for a new grid, or null when there is none to reuse. */
    public static @Nullable RenderSection reuse(SectionRenderDispatcher dispatcher, int index, int x, int y, int z) {
        if (dispatcher != owner) return null;
        var section = SPARE.poll();
        if (section == null) return null;
        section.index = index;
        section.setOrigin(x, y, z);
        section.setDirty(false);
        return section;
    }

    private static final long LIMIT = 5_000_000_000L;
    private static final List<Piece> KEPT = new ArrayList<>();
    private static @Nullable Shift shift;
    private static long since;
    /** Sodium keeps the terrain itself: the shift lasts as long as that. */
    private static boolean whole;

    // ---- crossings ----

    /** Into another level, before the renderer lets go of the old one. */
    public static void enter(@Nullable ClientLevel from, @Nullable ClientLevel to, @Nullable ViewArea area,
                             @Nullable SectionRenderDispatcher dispatcher) {
        clear();
        if (to == null || dispatcher != owner) {
            SPARE.forEach(RenderSection::releaseBuffers);
            SPARE.clear();
            owner = to == null ? null : dispatcher;
        }
        if (from == null || to == null) return;
        int a = Interior.index(from.dimension()), b = Interior.index(to.dimension());
        if (a < 0 || b < 0 || Math.abs(a - b) != 1) {
            // Orbit and space have no ground in common with here, but the grid is still of use.
            if (area == null || dispatcher == null || !SeamlessTransition.between(to.dimension(), from.dimension())) return;
            for (var section : area.sections) recycle(section);
            area.sections = new RenderSection[0];
            return;
        }
        int step = Math.min(a, b) == 0 ? Interior.STEP - Interior.FLOOR : Interior.STEP;
        begin(new Shift(0, b > a ? step : -step, 0, false));
        whole = area == null;
        if (area != null) for (var section : area.sections) {
            if (keep(section)) KEPT.add(new Built(section));
            else recycle(section);
        }
        KEPT.addAll(InteriorView.take());
        if (area != null) area.sections = new RenderSection[0]; // the area is about to release what it has
        SeamEntities.leave(from, shift.dy);
    }

    /** What an eye that has just moved this far on one map has crossed, or null: no edge. */
    public static @Nullable Shift across(ClientLevel level, Vec3 from, Vec3 to) {
        double way = Math.abs(to.x - from.x);
        Planet planet = way < SeamQuery.NEAR ? null : Planet.of(level.dimension());
        if (planet == null) return null;
        int h = planet.halfC(), q = planet.quarterC();
        int side = to.x > from.x ? 1 : -1;
        if (Math.abs(way - 2 * h) < 64 && Math.abs(to.z - from.z) < 64) return new Shift(side * 2 * h, 0, 0, false);
        if (Math.abs(Math.abs(to.z + from.z) - 2 * q) >= 64) return null;
        // The camera is not quite where the server had the player: at the end of a strip it may be in the next one
        for (int beside = 0; beside <= 64; beside += 16) for (int sign = -1; sign <= 1; sign += 2) {
            double sum = planet.poleX(from.x + sign * beside);
            sum += Math.round((to.x + from.x - sum) / (2.0 * h)) * 2 * h;
            if (Math.abs(to.x + from.x - sum) < 64) return new Shift((int) sum, 0, to.z > 0 ? 2 * q : -2 * q, true);
        }
        return null;
    }

    /** Across an edge of the same map, before the grid of sections follows the camera. */
    public static void jump(ClientLevel level, Vec3 from, Vec3 to, ViewArea area, SectionRenderDispatcher dispatcher) {
        var by = across(level, from, to);
        if (by == null) return;
        clear();
        begin(by);
        owner = dispatcher;
        for (int i = 0; i < area.sections.length; i++) {
            var section = area.sections[i];
            if (!keep(section)) continue;
            KEPT.add(new Built(section));
            var origin = section.getOrigin();
            var next = reuse(dispatcher, section.index, origin.getX(), origin.getY(), origin.getZ());
            area.sections[i] = next != null ? next : dispatcher.new RenderSection(section.index, origin.getX(), origin.getY(), origin.getZ());
        }
    }

    /** Vanilla makes a new player in a new level: it goes on in the same step, with the same thing in its hand. */
    @SubscribeEvent
    static void player(ClientPlayerNetworkEvent.Clone event) {
        LocalPlayer old = event.getOldPlayer(), next = event.getNewPlayer();
        if (old.isDeadOrDying() || !SeamlessTransition.between(next.level().dimension(), old.level().dimension())) return;
        next.getInventory().replaceWith(old.getInventory());
        next.walkDist = old.walkDist;
        next.walkDistO = old.walkDistO;
        next.bob = old.bob;
        next.oBob = old.oBob;
        next.xBob = old.xBob;
        next.xBobO = old.xBobO;
        next.yBob = old.yBob;
        next.yBobO = old.yBobO;
    }

    private static void begin(Shift by) {
        shift = by;
        since = System.nanoTime();
        whole = false;
    }

    private static boolean keep(RenderSection section) {
        var compiled = section.getCompiled();
        if (compiled == CompiledSection.UNCOMPILED || compiled.hasNoRenderableLayers() && compiled.getRenderableBlockEntities().isEmpty())
            return false;
        section.cancelTasks();
        return true;
    }

    public static void clear() {
        KEPT.forEach(Piece::release);
        KEPT.clear();
        LEFT.clear();
        shift = null;
    }

    private static void drop(Predicate<Piece> gone) {
        KEPT.removeIf(section -> {
            if (!gone.test(section)) return false;
            section.release();
            return true;
        });
        if (KEPT.isEmpty() && !whole) shift = null;
    }

    // ---- drawing ----

    /** Once a frame, when it is known which new sections are drawn. */
    public static void update(ClientLevel level, ViewArea area, List<RenderSection> visible) {
        var camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        InteriorView.rebuild(level, camera);
        if (shift == null) return;
        Set<RenderSection> drawn = Collections.newSetFromMap(new IdentityHashMap<>());
        drawn.addAll(visible);
        boolean late = System.nanoTime() - since > LIMIT;
        boolean near = camera.y < level.getMinBuildHeight() + 48 || camera.y > level.getMaxBuildHeight() - 64;
        drop(old -> {
            var origin = shift.section(old.origin());
            // Past the end of this level nothing succeeds it: it is the view back through the seam.
            if (level.isOutsideBuildHeight(origin)) return !near && late;
            if (late) return true;
            var next = area.getRenderSectionAt(origin);
            return next != null && next.getOrigin().equals(origin) && next.getCompiled() != CompiledSection.UNCOMPILED && drawn.contains(next);
        });
    }

    /** With Sodium: its old terrain is let go of whole, and with it what else was kept. */
    public static @Nullable Shift shift() { return shift; }
    public static void sodium(Shift by) {
        clear();
        begin(by);
        whole = true;
    }
    /** The block entities Sodium drew, for as long as its old terrain. */
    public static final List<BlockEntity> LEFT = new ArrayList<>();
    public static void frame(ClientLevel level) {
        InteriorView.rebuild(level, Minecraft.getInstance().gameRenderer.getMainCamera().getPosition());
    }
    public static long age() { return System.nanoTime() - since; }

    /** A pass of our own, for a renderer that has none of vanilla's. */
    public static void pass(RenderType layer, Matrix4f view, Matrix4f projection, double x, double y, double z) {
        if (KEPT.isEmpty() && InteriorView.shown().isEmpty()) return;
        layer.setupRenderState();
        var shader = com.mojang.blaze3d.systems.RenderSystem.getShader();
        shader.setDefaultUniforms(com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS, view, projection, Minecraft.getInstance().getWindow());
        shader.apply();
        draw(layer, shader, view, x, y, z);
        if (shader.CHUNK_OFFSET != null) shader.CHUNK_OFFSET.set(0f, 0f, 0f);
        shader.clear();
        VertexBuffer.unbind();
        layer.clearRenderState();
    }

    /** Whether the old mesh of this section of the new coordinates still stands. */
    static boolean covers(SectionPos pos) {
        if (shift == null) return false;
        var origin = pos.origin();
        for (var section : KEPT) if (shift.section(section.origin()).equals(origin)) return true;
        return false;
    }

    /** The server shows other blocks there now. */
    static void changed(SectionPos pos) {
        if (shift == null || System.nanoTime() - since < 1_000_000_000L) return;
        var origin = pos.origin();
        drop(section -> shift.section(section.origin()).equals(origin));
    }

    /** Within vanilla's pass over the sections of a layer, its shader bound. */
    public static void draw(RenderType layer, ShaderInstance shader, Matrix4f view, double x, double y, double z) {
        Uniform offset = shader.CHUNK_OFFSET;
        if (offset == null) return;
        for (var mesh : InteriorView.shown()) draw(mesh, layer, offset, mesh.origin().getX() - x, mesh.origin().getY() - y, mesh.origin().getZ() - z);
        if (shift == null) return;
        boolean pole = shift.pole && shader.MODEL_VIEW_MATRIX != null;
        if (pole) {
            shader.MODEL_VIEW_MATRIX.set(new Matrix4f(view).scale(-1, 1, -1));
            shader.MODEL_VIEW_MATRIX.upload();
            // Turned vertices round differently: the new mesh wins where both are there.
            GL11.glEnable(GL11.GL_POLYGON_OFFSET_FILL);
            GL11.glPolygonOffset(1, 4);
        }
        for (var piece : KEPT) {
            var o = piece.origin();
            draw(piece, layer, offset, pole ? o.getX() - shift.dx + x : o.getX() + shift.dx - x, o.getY() + shift.dy - y,
                    pole ? o.getZ() - shift.dz + z : o.getZ() + shift.dz - z);
        }
        if (pole) {
            GL11.glPolygonOffset(0, 0);
            GL11.glDisable(GL11.GL_POLYGON_OFFSET_FILL);
            shader.MODEL_VIEW_MATRIX.set(view);
            shader.MODEL_VIEW_MATRIX.upload();
        }
    }

    private static void draw(Piece piece, RenderType layer, Uniform offset, double x, double y, double z) {
        var buffer = piece.buffer(layer);
        if (buffer == null) return;
        offset.set((float) x, (float) y, (float) z);
        offset.upload();
        buffer.bind();
        buffer.draw();
    }

    @SubscribeEvent
    static void blockEntities(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES || shift == null) return;
        var mc = Minecraft.getInstance();
        var camera = event.getCamera().getPosition();
        var poses = event.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        for (var piece : KEPT)
            if (piece instanceof Built(var section))
                for (var entity : section.getCompiled().getRenderableBlockEntities()) draw(entity, camera, poses, buffers, partial);
        for (var entity : LEFT) draw(entity, camera, poses, buffers, partial);
        buffers.endBatch();
    }

    private static void draw(BlockEntity entity, Vec3 camera, PoseStack poses, MultiBufferSource buffers, float partial) {
        if (entity.getLevel() == null) return;
        var pos = entity.getBlockPos();
        if (shift.pole) {
            poses.pushPose();
            poses.translate(shift.dx - pos.getX() - camera.x, pos.getY() + shift.dy - camera.y, shift.dz - pos.getZ() - camera.z);
            poses.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180));
            draw(entity, camera, LevelRenderer.getLightColor(entity.getLevel(), pos), camera, poses, buffers, partial);
            poses.popPose();
        } else draw(entity,new Vec3(pos.getX() + shift.dx, pos.getY() + shift.dy, pos.getZ() + shift.dz),
                LevelRenderer.getLightColor(entity.getLevel(), pos), camera, poses, buffers, partial);
    }

    static <T extends BlockEntity> void draw(T entity, Vec3 at, int light, Vec3 camera, PoseStack poses, MultiBufferSource buffers, float partial) {
        var renderer = Minecraft.getInstance().getBlockEntityRenderDispatcher().getRenderer(entity);
        if (renderer == null || at.distanceToSqr(camera) > 64 * 64) return;
        poses.pushPose();
        poses.translate(at.x - camera.x, at.y - camera.y, at.z - camera.z);
        renderer.render(entity, partial, poses, buffers, light, OverlayTexture.NO_OVERLAY);
        poses.popPose();
    }
}
