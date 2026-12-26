package dev.dead4w.deepspace.planet;

import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.network.InteriorViewPayload;
import dev.dead4w.deepspace.network.InteriorViewPayload.Section;
import dev.dead4w.deepspace.network.InteriorViewPayload.Surface;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import static dev.dead4w.deepspace.planet.Interior.FLOOR;
import static dev.dead4w.deepspace.planet.Interior.STEP;

/** Look beyond the physical overlap in either direction. All projected positions are local to the viewer. */
@EventBusSubscriber(modid = DeepSpace.MOD_ID)
public final class InteriorWindow {
    private static final int RANGE = 16;
    private static final Direction[] SIDES = Direction.values();
    private record Snapshot(ResourceKey<Level> dimension, Map<SectionPos, List<Surface>> sections) {}
    private static final WeakHashMap<ServerPlayer, Snapshot> LAST = new WeakHashMap<>();

    @SubscribeEvent
    static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var level = player.serverLevel();
        var previous = LAST.get(player);
        boolean reset = previous == null || previous.dimension != level.dimension();
        if ((previous == null || !reset) && player.tickCount % 4 != 0) return;
        int i = Interior.index(level.dimension());
        if (i < 0 && previous == null) return;
        var eye = player.getEyePosition();
        int range = level.getServer().getPlayerList().getViewDistance() * 16;
        boolean up = i > 0 && eye.y > STEP / 2.0;
        int edge = up ? level.getMaxBuildHeight() - 1 : level.getMinBuildHeight();
        var current = new HashMap<SectionPos, List<Surface>>();
        if (i >= 0 && Math.abs(eye.y - edge) <= range) {
            for (var surface : sample(level, eye, up))
                current.computeIfAbsent(SectionPos.of(surface.pos()), k -> new ArrayList<>()).add(surface);
        }
        if (current.isEmpty() && previous == null) return;
        var old = reset ? Map.<SectionPos, List<Surface>>of() : previous.sections;
        var changes = new ArrayList<Section>();
        old.keySet().forEach(pos -> {
            if (!current.containsKey(pos)) changes.add(new Section(pos, List.of()));
        });
        current.forEach((pos, blocks) -> {
            if (!blocks.equals(old.get(pos))) changes.add(new Section(pos, blocks));
        });
        if (reset || !changes.isEmpty())
            PacketDistributor.sendToPlayer(player, new InteriorViewPayload(level.dimension().location(), reset, changes));
        if (current.isEmpty()) LAST.remove(player);
        else LAST.put(player, new Snapshot(level.dimension(), current));
    }

    // A radius of 17 spans at most four chunks on either axis. Do not keep chunk references across ticks.
    private static final TicketType<ChunkPos> VIEW =
            TicketType.create("deep_space_interior_view", Comparator.comparingLong(ChunkPos::toLong), 12);

    private static int slot(BlockPos pos) {
        return ((pos.getX() >> 4) & 3) | (((pos.getZ() >> 4) & 3) << 2);
    }

    private static final class Chunks {
        private final ServerLevel level;
        private final boolean remote;
        private final LevelChunk[] chunks = new LevelChunk[16];
        private int checked;

        Chunks(ServerLevel level, boolean remote) {
            this.level = level;
            this.remote = remote;
        }

        LevelChunk get(BlockPos local, BlockPos pos) {
            int x = pos.getX() >> 4, z = pos.getZ() >> 4;
            // Use unwrapped coordinates for the cache index. Reflected chunks may alias at a pole.
            int slot = slot(local);
            if ((checked & (1 << slot)) == 0) {
                checked |= 1 << slot;
                var cache = level.getChunkSource();
                if (remote) {
                    // Keep a visible chunk resident between samples without blocking on generation.
                    var key = new ChunkPos(x, z);
                    cache.addRegionTicket(VIEW, key, 0, key);
                }
                chunks[slot] = cache.getChunkNow(x, z);
            }
            return chunks[slot];
        }

        boolean blocked(BlockPos pos) {
            var real = SeamView.canonical(level, pos);
            var chunk = get(pos, real == null ? pos : real);
            if (real != null) pos = real;
            if (chunk == null) return true;
            var state = chunk.getBlockState(pos);
            return state.canOcclude() && state.isCollisionShapeFullBlock(level, pos);
        }
    }

    // Reuse primitive storage for the flood. Only published surfaces need immutable positions.
    private static final int WIDTH = RANGE * 2 + 3;
    private static final int LIMIT = 32768;
    private static final class Flood {
        final BitSet seen = new BitSet();
        final BitSet lit = new BitSet();
        final long[] queue = new long[LIMIT];
        int size;

        void add(BlockPos pos, int x, int z, int y) {
            int index = (y * WIDTH + z) * WIDTH + x;
            if (size < LIMIT && !seen.get(index)) {
                seen.set(index);
                queue[size++] = pos.asLong();
            }
        }
    }
    private static final ThreadLocal<Flood> FLOOD = ThreadLocal.withInitial(Flood::new);

    static List<Surface> sample(ServerLevel level, Vec3 eye, boolean up) {
        int i = Interior.index(level.dimension());
        int next = up ? i - 1 : i + 1;
        if (i < 0 || next < 0 || !up && i * STEP >= Interior.depth()) return List.of();
        var other = level.getServer().getLevel(Interior.key(next));
        if (other == null) return List.of();
        int shift = (up ? -1 : 1) * (Math.min(i, next) == 0 ? STEP - FLOOR : STEP);
        int edge = up ? level.getMaxBuildHeight() - 1 : level.getMinBuildHeight();
        var center = BlockPos.containing(eye);
        var local = new Chunks(level, false);
        // Most interior sections consist of one rock palette entry. Skip entire solid sections
        // before doing any per-cell checks. Use the wrapped read path at the map boundaries.
        int solid = 0;
        if (i > 0) {
            var pos = new BlockPos.MutableBlockPos();
            for (int x = center.getX() - RANGE; x <= center.getX() + RANGE; x += 16) {
                for (int z = center.getZ() - RANGE; z <= center.getZ() + RANGE; z += 16) {
                    pos.set(x, edge, z);
                    if (SeamView.canonical(level, pos) != null) continue;
                    var chunk = local.get(pos, pos);
                    if (chunk == null || !chunk.getSection(level.getSectionIndex(edge)).maybeHas(s -> !s.is(Blocks.DEEPSLATE)))
                        solid |= 1 << slot(pos);
                }
            }
            if (Integer.bitCount(solid) == 9) return List.of();
        }
        var flood = FLOOD.get();
        flood.seen.clear();
        flood.lit.clear();
        flood.size = 0;
        int minX = center.getX() - RANGE - 1, minZ = center.getZ() - RANGE - 1;
        var probe = new BlockPos.MutableBlockPos();
        for (int x = center.getX() - RANGE; x <= center.getX() + RANGE; x++) {
            for (int z = center.getZ() - RANGE; z <= center.getZ() + RANGE; z++) {
                probe.set(x, edge, z);
                if ((solid & (1 << slot(probe))) != 0 || local.blocked(probe)) continue;
                if (!BlockGetter.traverseBlocks(eye, Vec3.atCenterOf(probe), local,
                        (world, pos) -> world.blocked(pos) ? Boolean.FALSE : null, world -> Boolean.TRUE)) continue;
                var start = up ? probe.above() : probe.below();
                flood.add(start, x - minX, z - minZ, 0);
            }
        }
        if (flood.size == 0) return List.of();
        var remote = new Chunks(other, true);
        var blocks = new ArrayList<Surface>();
        int head = 0;
        var source = new BlockPos.MutableBlockPos();
        var neighbor = new BlockPos.MutableBlockPos();
        while (head < flood.size && blocks.size() < 8192) {
            probe.set(flood.queue[head++]);
            source.set(probe.getX(), probe.getY() + shift, probe.getZ());
            var real = SeamView.canonical(other, source);
            if (real != null) source.set(real);
            var chunk = remote.get(probe, source);
            if (chunk == null) continue;
            var state = SeamView.state(chunk.getBlockState(source), source, probe);
            if (!state.isAir()) {
                blocks.add(new Surface(probe.immutable(), state, light(other, source)));
                // Faces are lit by the air around them, and smoothed with that at their corners.
                int x = probe.getX() - minX, z = probe.getZ() - minZ, y = (up ? probe.getY() - edge : edge - probe.getY()) - 1;
                for (int dy = Math.max(0, y - 1); dy <= y + 1; dy++)
                    for (int dz = Math.max(0, z - 1); dz <= Math.min(WIDTH - 1, z + 1); dz++)
                        for (int dx = Math.max(0, x - 1); dx <= Math.min(WIDTH - 1, x + 1); dx++)
                            flood.lit.set((dy * WIDTH + dz) * WIDTH + dx);
            }
            if (flood.size >= LIMIT || state.canOcclude() && state.isCollisionShapeFullBlock(other, source)) continue;
            for (var side : SIDES) {
                neighbor.setWithOffset(probe, side);
                int depth = (up ? neighbor.getY() - edge : edge - neighbor.getY()) - 1;
                int x = neighbor.getX() - minX, z = neighbor.getZ() - minZ;
                if (depth < 0 || other.isOutsideBuildHeight(neighbor.getY() + shift)
                        || x < 0 || z < 0 || x >= WIDTH || z >= WIDTH) continue;
                flood.add(neighbor, x, z, depth);
            }
        }
        flood.lit.and(flood.seen);
        for (int index = flood.lit.nextSetBit(0); index >= 0; index = flood.lit.nextSetBit(index + 1)) {
            int depth = index / (WIDTH * WIDTH) + 1;
            probe.set(index % WIDTH + minX, up ? edge + depth : edge - depth, index / WIDTH % WIDTH + minZ);
            source.set(probe.getX(), probe.getY() + shift, probe.getZ());
            var real = SeamView.canonical(other, source);
            if (real != null) source.set(real);
            var chunk = remote.get(probe, source);
            if (chunk == null) continue;
            var state = chunk.getBlockState(source);
            if (state.isAir()) blocks.add(new Surface(probe.immutable(), state, light(other, source)));
        }
        return blocks;
    }

    private static int light(ServerLevel level, BlockPos pos) {
        return level.getBrightness(LightLayer.BLOCK, pos) | level.getBrightness(LightLayer.SKY, pos) << 4;
    }
}
