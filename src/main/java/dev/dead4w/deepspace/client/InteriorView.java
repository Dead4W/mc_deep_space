package dev.dead4w.deepspace.client;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.network.InteriorViewPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The next level as seen through the end of this one, meshed and lit like the chunks it continues. */
@EventBusSubscriber(modid = DeepSpace.MOD_ID, value = Dist.CLIENT)
public final class InteriorView {
    private static final long BUDGET = 3_000_000;

    private static ResourceLocation dimension;
    private static final Map<SectionPos, Map<BlockPos, InteriorViewPayload.Surface>> sections = new HashMap<>();
    private static final Map<SectionPos, Mesh> meshes = new HashMap<>();
    private static final Map<SectionPos, List<BlockEntity>> models = new HashMap<>();
    private static final Set<SectionPos> dirty = new HashSet<>();

    /** Buffers of one section, relative to its origin. */
    record Mesh(BlockPos origin, Map<RenderType, VertexBuffer> layers) implements SeamAfterimage.Piece {
        @Override public @Nullable VertexBuffer buffer(RenderType layer) { return layers.get(layer); }
        @Override public void release() { layers.values().forEach(VertexBuffer::close); }
    }

    /** The block shown at {@code pos} outside the level, or null: not in sight. */
    public static @Nullable BlockState state(BlockPos pos) {
        var surface = surface(pos);
        return surface == null ? null : surface.state();
    }

    private static @Nullable InteriorViewPayload.Surface surface(BlockPos pos) {
        if (sections.isEmpty()) return null;
        var section = sections.get(SectionPos.of(pos));
        return section == null ? null : section.get(pos instanceof BlockPos.MutableBlockPos ? pos.immutable() : pos);
    }

    public static void receive(InteriorViewPayload payload) {
        if (payload.reset() || !payload.dimension().equals(dimension)) clear();
        dimension = payload.dimension();
        for (var section : payload.sections()) {
            var origin = section.origin();
            if (!payload.reset()) SeamAfterimage.changed(origin);
            models.remove(origin);
            if (section.blocks().isEmpty()) sections.remove(origin);
            else {
                var entities = new ArrayList<BlockEntity>();
                for (var surface : section.blocks())
                    if (surface.state().getRenderShape() == RenderShape.ENTITYBLOCK_ANIMATED && surface.state().getBlock() instanceof EntityBlock block) {
                        var entity = block.newBlockEntity(surface.pos(), surface.state());
                        if (entity != null) entities.add(entity);
                    }
                if (!entities.isEmpty()) models.put(origin, entities);
                var blocks = new HashMap<BlockPos, InteriorViewPayload.Surface>();
                for (var surface : section.blocks()) blocks.put(surface.pos(), surface);
                sections.put(origin, blocks);
            }
            // light and occlusion reach one block over
            dirty.add(origin);
            for (var side : Direction.values()) {
                var next = SectionPos.of(origin.x() + side.getStepX(), origin.y() + side.getStepY(), origin.z() + side.getStepZ());
                if (sections.containsKey(next)) dirty.add(next);
            }
        }
    }

    private static void clear() {
        sections.clear();
        models.clear();
        dirty.clear();
        meshes.values().forEach(Mesh::release);
        meshes.clear();
    }

    /** Gives the meshes away: they are the ground of the level the player has just entered. */
    static List<Mesh> take() {
        var taken = List.copyOf(meshes.values());
        meshes.clear();
        clear();
        return taken;
    }

    /** The meshes in sight now, those that wait for a rebuild included. */
    static List<Mesh> shown() {
        if (meshes.isEmpty()) return List.of();
        var mc = Minecraft.getInstance();
        if (mc.level == null || !mc.level.dimension().location().equals(dimension)) return List.of();
        var shown = new ArrayList<Mesh>();
        meshes.forEach((pos, mesh) -> {
            if (!SeamAfterimage.covers(pos)) shown.add(mesh);
        });
        return shown;
    }

    static void rebuild(ClientLevel level, Vec3 camera) {
        if (dirty.isEmpty() || !level.dimension().location().equals(dimension)) return;
        long start = System.nanoTime();
        var queue = new ArrayList<>(dirty);
        queue.sort(Comparator.comparingDouble(pos -> pos.center().distToCenterSqr(camera)));
        for (var pos : queue) {
            dirty.remove(pos);
            var blocks = sections.get(pos);
            var mesh = blocks == null ? null : build(level, pos, blocks);
            var old = mesh == null ? meshes.remove(pos) : meshes.put(pos, mesh);
            if (old != null) old.release();
            if (System.nanoTime() - start > BUDGET) return;
        }
    }

    private static @Nullable Mesh build(ClientLevel level, SectionPos pos, Map<BlockPos, InteriorViewPayload.Surface> blocks) {
        var renderer = Minecraft.getInstance().getBlockRenderer();
        var view = new View(level);
        var memory = new HashMap<RenderType, ByteBufferBuilder>();
        var builders = new HashMap<RenderType, BufferBuilder>();
        var random = RandomSource.create();
        var poses = new PoseStack();
        var layers = new HashMap<RenderType, VertexBuffer>();
        try {
            for (var surface : blocks.values()) {
                var state = surface.state();
                if (state.isAir()) continue;
                var at = surface.pos();
                var fluid = state.getFluidState();
                if (!fluid.isEmpty())
                    renderer.renderLiquid(at, view, builder(ItemBlockRenderTypes.getRenderLayer(fluid), memory, builders), state, fluid);
                if (state.getRenderShape() != RenderShape.MODEL) continue;
                random.setSeed(state.getSeed(at));
                poses.pushPose();
                poses.translate(at.getX() & 15, at.getY() & 15, at.getZ() & 15);
                for (var layer : renderer.getBlockModel(state).getRenderTypes(state, random, ModelData.EMPTY))
                    renderer.renderBatched(state, at, view, poses, builder(layer, memory, builders), true, random, ModelData.EMPTY, layer);
                poses.popPose();
            }
            builders.forEach((layer, builder) -> {
                var data = builder.build();
                if (data == null) return;
                var buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
                buffer.bind();
                buffer.upload(data);
                layers.put(layer, buffer);
            });
            VertexBuffer.unbind();
        } finally {
            memory.values().forEach(ByteBufferBuilder::close);
        }
        return layers.isEmpty() ? null : new Mesh(pos.origin(), layers);
    }

    private static VertexConsumer builder(RenderType layer, Map<RenderType, ByteBufferBuilder> memory, Map<RenderType, BufferBuilder> builders) {
        return builders.computeIfAbsent(layer, l -> new BufferBuilder(
                memory.computeIfAbsent(l, k -> new ByteBufferBuilder(1 << 14)), VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK));
    }

    /** Both levels at once. What the server did not send is behind something: whole rock. */
    private record View(ClientLevel level) implements BlockAndTintGetter {
        @Override public BlockState getBlockState(BlockPos pos) {
            if (!level.isOutsideBuildHeight(pos)) return level.getBlockState(pos);
            var state = state(pos);
            return state == null ? Blocks.DEEPSLATE.defaultBlockState() : state;
        }

        @Override public int getBrightness(LightLayer layer, BlockPos pos) {
            if (!level.isOutsideBuildHeight(pos)) return level.getBrightness(layer, pos);
            var surface = surface(pos);
            return surface == null ? 0 : layer == LightLayer.BLOCK ? surface.light() & 15 : surface.light() >>> 4;
        }

        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public @Nullable BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public float getShade(Direction side, boolean shade) { return level.getShade(side, shade); }
        @Override public LevelLightEngine getLightEngine() { return level.getLightEngine(); }
        @Override public int getBlockTint(BlockPos pos, ColorResolver color) { return level.getBlockTint(pos, color); }
        @Override public int getHeight() { return level.getHeight(); }
        @Override public int getMinBuildHeight() { return level.getMinBuildHeight(); }
    }

    @SubscribeEvent
    static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
        dimension = null;
    }

    /** Chests and the like have no mesh. Their contents are not known here, only what they are. */
    @SubscribeEvent
    static void render(RenderLevelStageEvent event) {
        if (models.isEmpty() || event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null || !mc.level.dimension().location().equals(dimension)) return;
        var camera = event.getCamera().getPosition();
        var buffers = mc.renderBuffers().bufferSource();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var view = new View(mc.level);
        models.forEach((section, entities) -> {
            if (SeamAfterimage.covers(section)) return;
            for (var entity : entities) {
                if (entity.getLevel() != mc.level) entity.setLevel(mc.level);
                var pos = entity.getBlockPos();
                int light = LightTexture.pack(view.getBrightness(LightLayer.BLOCK, pos), view.getBrightness(LightLayer.SKY, pos));
                SeamAfterimage.draw(entity, Vec3.atLowerCornerOf(pos), light, camera, event.getPoseStack(), buffers, partial);
            }
        });
        buffers.endBatch();
    }
}
