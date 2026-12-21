package dev.dead4w.deepspace.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.network.ShipGhostPayload;
import dev.dead4w.deepspace.network.ShipGhostPosesPayload;
import dev.dead4w.deepspace.network.ShipGhostRemovePayload;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Ships of other space levels ({@code sable.ShipGhosts}): their blocks as a mesh, drawn at their pose in this
 * level. They are only seen: no collisions, block entities or fluids; up close, over the edge, the player is in
 * their level already.
 */
@EventBusSubscriber(modid = DeepSpace.MOD_ID, value = Dist.CLIENT)
public final class ShipGhosts {
    private ShipGhosts() {}

    private static final List<RenderType> OPAQUE = List.of(RenderType.solid(), RenderType.cutoutMipped(), RenderType.cutout());
    private static final List<RenderType> TRANSLUCENT = List.of(RenderType.translucent(), RenderType.tripwire());

    private static final class Pose {
        final Vector3d at = new Vector3d(), pivot = new Vector3d();
        final Quaternionf turn = new Quaternionf();

        Pose set(Pose o) {
            at.set(o.at);
            pivot.set(o.pivot);
            turn.set(o.turn);
            return this;
        }
    }

    private static final class Ghost {
        final ShipGhostPayload data;
        final Map<RenderType, VertexBuffer> meshes = new IdentityHashMap<>();
        boolean built;
        @Nullable Pose latest, prev, now;

        Ghost(ShipGhostPayload data) {
            this.data = data;
        }

        void close() {
            meshes.values().forEach(VertexBuffer::close);
            meshes.clear();
        }
    }

    private static final Map<UUID, Ghost> GHOSTS = new HashMap<>();
    private static @Nullable ClientLevel level;

    public static void add(ShipGhostPayload p) {
        sameLevel();
        Ghost old = GHOSTS.get(p.id());
        Ghost g = new Ghost(p);
        if (old != null) {
            old.close();
            g.latest = old.latest;
            g.prev = old.prev;
            g.now = old.now;
        }
        GHOSTS.put(p.id(), g);
    }

    public static void poses(ShipGhostPosesPayload p) {
        sameLevel();
        for (var e : p.poses()) {
            Ghost g = GHOSTS.get(e.id());
            if (g == null) continue;
            Pose pose = new Pose();
            pose.at.set(e.x(), e.y(), e.z());
            pose.pivot.set(e.rx(), e.ry(), e.rz());
            pose.turn.set(e.qx(), e.qy(), e.qz(), e.qw());
            g.latest = pose;
        }
    }

    public static void remove(ShipGhostRemovePayload p) {
        if (p.all()) {
            clear();
            return;
        }
        for (UUID id : p.ids()) {
            Ghost g = GHOSTS.remove(id);
            if (g != null) g.close();
        }
    }

    private static void clear() {
        GHOSTS.values().forEach(Ghost::close);
        GHOSTS.clear();
    }

    /** Ghosts belong to the level they were sent in. */
    private static void sameLevel() {
        ClientLevel l = Minecraft.getInstance().level;
        if (l != level) {
            clear();
            level = l;
        }
    }

    @SubscribeEvent
    static void loggingOut(ClientPlayerNetworkEvent.LoggingOut e) {
        clear();
        level = null;
    }

    /** One pose per tick, drawn between the last two. */
    @SubscribeEvent
    static void tick(ClientTickEvent.Pre e) {
        if (GHOSTS.isEmpty()) return;
        sameLevel();
        for (Ghost g : GHOSTS.values()) {
            if (g.latest == null) continue;
            if (g.now == null) {
                g.now = new Pose().set(g.latest);
                g.prev = new Pose().set(g.latest);
            } else {
                g.prev.set(g.now);
                g.now.set(g.latest);
            }
        }
    }

    @SubscribeEvent
    static void render(RenderLevelStageEvent e) {
        List<RenderType> types;
        if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS) types = OPAQUE;
        else if (e.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) types = TRANSLUCENT;
        else return;
        if (GHOSTS.isEmpty()) return;
        sameLevel();
        if (GHOSTS.isEmpty()) return;
        var cam = e.getCamera().getPosition();
        float t = e.getPartialTick().getGameTimeDeltaPartialTick(false);
        Map<Ghost, Matrix4f> placed = new IdentityHashMap<>();
        for (Ghost g : GHOSTS.values()) {
            if (g.now == null) continue;
            if (!g.built) build(g);
            if (g.meshes.isEmpty()) continue;
            Vector3d at = new Vector3d(g.prev.at).lerp(g.now.at, t);
            Vector3d pivot = new Vector3d(g.prev.pivot).lerp(g.now.pivot, t);
            Quaternionf turn = new Quaternionf(g.prev.turn).slerp(g.now.turn, t);
            var d = g.data;
            double r = 0.5 * Math.sqrt((double) d.sx() * d.sx() + (double) d.sy() * d.sy() + (double) d.sz() * d.sz());
            Vector3d mid = new Vector3d(d.minX() + d.sx() / 2.0, d.minY() + d.sy() / 2.0, d.minZ() + d.sz() / 2.0).sub(pivot);
            org.joml.Vector3f m = turn.transform(new org.joml.Vector3f((float) mid.x, (float) mid.y, (float) mid.z));
            double cx = at.x + m.x, cy = at.y + m.y, cz = at.z + m.z;
            if (!e.getFrustum().isVisible(new AABB(cx - r, cy - r, cz - r, cx + r, cy + r, cz + r))) continue;
            // camera-relative in double, then small floats: exact at the far edge of the range too
            Matrix4f pose = new Matrix4f(e.getModelViewMatrix())
                    .translate((float) (at.x - cam.x), (float) (at.y - cam.y), (float) (at.z - cam.z))
                    .rotate(turn)
                    .translate((float) (d.minX() - pivot.x), (float) (d.minY() - pivot.y), (float) (d.minZ() - pivot.z));
            placed.put(g, pose);
        }
        if (placed.isEmpty()) return;
        for (RenderType type : types) {
            boolean set = false;
            for (var entry : placed.entrySet()) {
                VertexBuffer mesh = entry.getKey().meshes.get(type);
                if (mesh == null) continue;
                if (!set) {
                    type.setupRenderState();
                    set = true;
                }
                var shader = RenderSystem.getShader();
                if (shader == null) continue;
                if (shader.CHUNK_OFFSET != null) shader.CHUNK_OFFSET.set(0f, 0f, 0f);
                mesh.bind();
                mesh.drawWithShader(entry.getValue(), e.getProjectionMatrix(), shader);
            }
            if (set) {
                VertexBuffer.unbind();
                type.clearRenderState();
            }
        }
    }

    private static void build(Ghost g) {
        g.built = true;
        var d = g.data;
        var states = new Long2ObjectOpenHashMap<BlockState>(d.cells().length);
        for (int i = 0; i < d.cells().length; i++) {
            int c = d.cells()[i];
            int x = c % d.sx(), z = (c / d.sx()) % d.sz(), y = c / d.sx() / d.sz();
            BlockState s = Block.stateById(d.states()[i]);
            if (!s.isAir()) states.put(BlockPos.asLong(d.minX() + x, d.minY() + y, d.minZ() + z), s);
        }
        var view = new View(states, d.minY() - 1, d.sy() + 2);
        var blocks = Minecraft.getInstance().getBlockRenderer();
        RandomSource random = RandomSource.create();
        Map<RenderType, ByteBufferBuilder> memory = new IdentityHashMap<>();
        Map<RenderType, BufferBuilder> builders = new IdentityHashMap<>();
        PoseStack poses = new PoseStack();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        try {
            for (var e : states.long2ObjectEntrySet()) {
                BlockState s = e.getValue();
                if (s.getRenderShape() != RenderShape.MODEL) continue;
                pos.set(e.getLongKey());
                var model = blocks.getBlockModel(s);
                random.setSeed(s.getSeed(pos));
                for (RenderType type : model.getRenderTypes(s, random, ModelData.EMPTY)) {
                    BufferBuilder b = builders.computeIfAbsent(type, k -> new BufferBuilder(
                            memory.computeIfAbsent(k, kk -> new ByteBufferBuilder(kk.bufferSize())),
                            VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK));
                    poses.pushPose();
                    poses.translate(pos.getX() - d.minX(), pos.getY() - d.minY(), pos.getZ() - d.minZ());
                    blocks.renderBatched(s, pos, view, poses, b, true, random, ModelData.EMPTY, type);
                    poses.popPose();
                }
            }
            for (var e : builders.entrySet()) {
                var mesh = e.getValue().build();
                if (mesh == null) continue;
                VertexBuffer vb = new VertexBuffer(VertexBuffer.Usage.STATIC);
                vb.bind();
                vb.upload(mesh);
                VertexBuffer.unbind();
                g.meshes.put(e.getKey(), vb);
            }
        } catch (RuntimeException ex) {
            DeepSpace.LOG.warn("Could not build the mesh of ship {} from another level", d.id(), ex);
            g.close();
        } finally {
            memory.values().forEach(ByteBufferBuilder::close);
        }
    }

    /** The ghost's blocks alone, in full light (space has no shadow but the planets'). */
    private record View(Long2ObjectOpenHashMap<BlockState> states, int minY, int height) implements BlockAndTintGetter {
        @Override
        public BlockState getBlockState(BlockPos pos) {
            BlockState s = states.get(pos.asLong());
            return s == null ? Blocks.AIR.defaultBlockState() : s;
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return getBlockState(pos).getFluidState();
        }

        @Override
        public @Nullable BlockEntity getBlockEntity(BlockPos pos) {
            return null;
        }

        @Override
        public int getHeight() {
            return height;
        }

        @Override
        public int getMinBuildHeight() {
            return minY;
        }

        @Override
        public float getShade(Direction direction, boolean shade) {
            ClientLevel l = Minecraft.getInstance().level;
            return l == null ? 1 : l.getShade(direction, shade);
        }

        @Override
        public LevelLightEngine getLightEngine() {
            // not asked: brightness is answered above; only built while a level is there
            return Minecraft.getInstance().level.getLightEngine();
        }

        @Override
        public int getBrightness(LightLayer layer, BlockPos pos) {
            return 15;
        }

        @Override
        public int getRawBrightness(BlockPos pos, int darkening) {
            return 15;
        }

        @Override
        public boolean canSeeSky(BlockPos pos) {
            return true;
        }

        @Override
        public int getBlockTint(BlockPos pos, ColorResolver resolver) {
            var mc = Minecraft.getInstance();
            if (mc.level == null || mc.player == null) return -1;
            return mc.level.getBlockTint(mc.player.blockPosition(), resolver);
        }
    }
}
