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
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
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

    // Do not force-load local chunks for visibility tests, including across poles.
    private static boolean blocked(ServerLevel level, BlockPos pos) {
        var real = SeamView.canonical(level, pos);
        if (real != null) pos = real;
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return true;
        var state = chunk.getBlockState(pos);
        return state.canOcclude() && state.isCollisionShapeFullBlock(level, pos);
    }

    static List<Surface> sample(ServerLevel level, Vec3 eye, boolean up) {
        int i = Interior.index(level.dimension());
        int next = up ? i - 1 : i + 1;
        if (i < 0 || next < 0 || !up && i * STEP >= Interior.depth()) return List.of();
        var other = level.getServer().getLevel(Interior.key(next));
        if (other == null) return List.of();
        int shift = (up ? -1 : 1) * (Math.min(i, next) == 0 ? STEP - FLOOR : STEP);
        int edge = up ? level.getMaxBuildHeight() - 1 : level.getMinBuildHeight();
        var center = BlockPos.containing(eye);
        var queue = new ArrayDeque<BlockPos>();
        var seen = new HashSet<BlockPos>();
        var blocks = new ArrayList<Surface>();
        var probe = new BlockPos.MutableBlockPos();
        for (int x = center.getX() - RANGE; x <= center.getX() + RANGE; x++) {
            for (int z = center.getZ() - RANGE; z <= center.getZ() + RANGE; z++) {
                probe.set(x, edge, z);
                if (blocked(level, probe)) continue;
                if (!BlockGetter.traverseBlocks(eye, Vec3.atCenterOf(probe), level,
                        (world, pos) -> blocked(world, pos) ? Boolean.FALSE : null, world -> Boolean.TRUE)) continue;
                var start = up ? probe.above() : probe.below();
                queue.add(start);
                seen.add(start);
            }
        }
        // Stop at solid walls. A straight shaft can span the entire adjacent dimension.
        while (!queue.isEmpty() && blocks.size() < 8192) {
            var pos = queue.remove();
            var source = pos.above(shift);
            var real = SeamView.canonical(other, source);
            if (real != null) source = real;
            var state = other.getBlockState(source);
            if (!state.isAir()) {
                int light = other.getBrightness(LightLayer.BLOCK, source)
                        | other.getBrightness(LightLayer.SKY, source) << 4;
                blocks.add(new Surface(pos, state, light));
            }
            if (state.canOcclude() && state.isCollisionShapeFullBlock(other, source) || seen.size() >= 32768) continue;
            for (var side : SIDES) {
                var n = pos.relative(side);
                if ((up ? n.getY() <= edge : n.getY() >= edge) || other.isOutsideBuildHeight(n.getY() + shift)
                        || Math.abs(n.getX() - center.getX()) > RANGE + 1
                        || Math.abs(n.getZ() - center.getZ()) > RANGE + 1) continue;
                if (seen.add(n)) queue.add(n);
            }
        }
        return blocks;
    }
}
