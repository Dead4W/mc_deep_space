package dev.dead4w.deepspace.sable;

import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.DeepSpaceConfig;
import dev.dead4w.deepspace.network.ShipGhostPayload;
import dev.dead4w.deepspace.network.ShipGhostPosesPayload;
import dev.dead4w.deepspace.network.ShipGhostRemovePayload;
import dev.dead4w.deepspace.planet.Space;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Ships in another space level than the player's (just over a sector's edge, or in another body's space) within
 * {@link DeepSpaceConfig#SHIP_RANGE}: Sable networks a ship only to players in its own level, so the player is sent
 * its blocks and its pose, and the client draws it where it is ({@code client.ShipGhosts}). Once the player crosses
 * over, Sable tracks it as usual and it is no longer sent this way.
 */
@EventBusSubscriber(modid = DeepSpace.MOD_ID)
public final class ShipGhosts {
    private ShipGhosts() {}

    /** Blocks looked at again this often, and sent again if they changed. */
    private static final int RECHECK = 40;
    /** Shown out to the range, dropped a little past it (so nothing flickers on the edge). */
    private static final double KEEP = 1.05;

    private record Snapshot(ShipGhostPayload payload, int hash, int tick) {}

    private static final class Seen {
        @Nullable ResourceKey<Level> level;
        final Map<UUID, Integer> hashes = new HashMap<>();
    }

    private static final Map<ServerPlayer, Seen> SEEN = new WeakHashMap<>();
    private static final Map<ServerSubLevel, Snapshot> SNAPSHOTS = new WeakHashMap<>();

    @SubscribeEvent
    static void tick(ServerTickEvent.Post e) {
        var server = e.getServer();
        int now = server.getTickCount();
        double range = DeepSpaceConfig.shipRange();
        List<ServerLevel> space = new ArrayList<>();
        for (ServerLevel l : server.getAllLevels()) if (Space.is(l)) space.add(l);

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            Seen seen = SEEN.get(player);
            var here = player.level().dimension();
            if (!Space.is(here)) {
                if (seen != null) {
                    if (!seen.hashes.isEmpty()) player.connection.send(ShipGhostRemovePayload.everything());
                    SEEN.remove(player);
                }
                continue;
            }
            if (seen == null) SEEN.put(player, seen = new Seen());
            if (!here.equals(seen.level)) {
                // the client's ghosts belong to the level it left
                if (!seen.hashes.isEmpty()) player.connection.send(ShipGhostRemovePayload.everything());
                seen.hashes.clear();
                seen.level = here;
            }
            Vector3d eye = Space.toGlobal(here, player.getX(), player.getY(), player.getZ());
            Map<UUID, ServerSubLevel> near = near(space, here, eye, range, seen.hashes.keySet(), player);

            List<UUID> gone = new ArrayList<>();
            for (Iterator<UUID> it = seen.hashes.keySet().iterator(); it.hasNext(); ) {
                UUID id = it.next();
                if (!near.containsKey(id)) {
                    gone.add(id);
                    it.remove();
                }
            }
            if (!gone.isEmpty()) player.connection.send(new ShipGhostRemovePayload(false, gone));
            if (near.isEmpty()) continue;

            List<ShipGhostPosesPayload.Entry> poses = new ArrayList<>(near.size());
            for (ServerSubLevel ship : near.values()) {
                Snapshot snap = snapshot(ship, now);
                if (snap == null) continue;
                Integer sent = seen.hashes.get(ship.getUniqueId());
                if (sent == null || sent != snap.hash) {
                    player.connection.send(snap.payload);
                    seen.hashes.put(ship.getUniqueId(), snap.hash);
                }
                poses.add(pose(ship, here));
            }
            if (!poses.isEmpty()) player.connection.send(new ShipGhostPosesPayload(poses));
        }
    }

    /**
     * The ships of the space levels {@code space} other than {@code here} within {@code range} of global {@code eye}
     * ({@code shown}: those already sent, kept a little past it), but not the one {@code player} is flying off.
     */
    static Map<UUID, ServerSubLevel> near(List<ServerLevel> space, ResourceKey<Level> here, Vector3d eye, double range,
                                          java.util.Set<UUID> shown, @Nullable ServerPlayer player) {
        Map<UUID, ServerSubLevel> near = new HashMap<>();
        for (ServerLevel level : space) {
            if (level.dimension().equals(here) || !reaches(level.dimension(), eye, range * KEEP)) continue;
            if (!(SubLevelContainer.getContainer(level) instanceof ServerSubLevelContainer container)) continue;
            for (ServerSubLevel ship : container.getAllSubLevels()) {
                if (!ShipRange.ship(ship) || (player != null && ShipProximity.keeper(ship) == player)) continue;
                double r = shown.contains(ship.getUniqueId()) ? range * KEEP : range;
                Vector3d g = Space.toGlobal(level.dimension(), ship.logicalPose().position());
                if (g.distanceSquared(eye) < r * r) near.put(ship.getUniqueId(), ship);
            }
        }
        return near;
    }

    /** The ship's pose as seen from level {@code here}. */
    static ShipGhostPosesPayload.Entry pose(ServerSubLevel ship, ResourceKey<Level> here) {
        var pose = ship.logicalPose();
        Vector3d at = Space.toLocal(here, Space.toGlobal(ship.getLevel().dimension(), pose.position()));
        var q = pose.orientation();
        var r = pose.rotationPoint();
        return new ShipGhostPosesPayload.Entry(ship.getUniqueId(), at.x, at.y, at.z,
                (float) q.x(), (float) q.y(), (float) q.z(), (float) q.w(), r.x(), r.y(), r.z());
    }

    /** The blocks message of a ship (for the self-test). */
    static @Nullable ShipGhostPayload blocks(ServerSubLevel ship, int now) {
        Snapshot s = snapshot(ship, now);
        return s == null ? null : s.payload;
    }

    /** Debug: the ships around {@code player} in space, by level, with what the player is sent of each. */
    public static List<String> describe(ServerPlayer player) {
        List<String> out = new ArrayList<>();
        var here = player.level().dimension();
        if (!Space.is(here)) return List.of("Not in space");
        Vector3d eye = Space.toGlobal(here, player.getX(), player.getY(), player.getZ());
        double range = DeepSpaceConfig.shipRange();
        Seen seen = SEEN.get(player);
        out.add(String.format(java.util.Locale.ROOT, "Ship range %.0f, in %s", range, here.location()));
        for (ServerLevel level : player.server.getAllLevels()) {
            if (!Space.is(level) || !(SubLevelContainer.getContainer(level) instanceof ServerSubLevelContainer container)) continue;
            for (ServerSubLevel ship : container.getAllSubLevels()) {
                if (!ShipRange.ship(ship)) continue;
                double d = Space.toGlobal(level.dimension(), ship.logicalPose().position()).distance(eye);
                if (d > range * 2) continue;
                String how = level.dimension().equals(here)
                        ? (ship.getTrackingPlayers().contains(player.getUUID()) ? "tracked by Sable" : "not tracked")
                        : (seen != null && seen.hashes.containsKey(ship.getUniqueId()) ? "ghost" : "not sent");
                out.add(String.format(java.util.Locale.ROOT, "%s %s in %s: %.0f blocks, %s",
                        ship.getName(), ship.getUniqueId().toString().substring(0, 8), level.dimension().location().getPath(), d, how));
            }
        }
        return out;
    }

    /** Debug: a ship (a cube of {@code size} blocks with a stripe) made at {@code at}. */
    public static String make(ServerLevel level, BlockPos at, int size) {
        var ship = build(level, at, size, "Test ship");
        return ship == null ? "Could not assemble"
                : "Made " + ship.getUniqueId() + " at " + at.toShortString() + " in " + level.dimension().location();
    }

    static @Nullable ServerSubLevel build(ServerLevel level, BlockPos at, int size, String name) {
        List<BlockPos> blocks = new ArrayList<>();
        for (BlockPos p : BlockPos.betweenClosed(at, at.offset(size - 1, size - 1, size - 1))) {
            var state = (p.getY() - at.getY()) == size / 2 ? net.minecraft.world.level.block.Blocks.REDSTONE_BLOCK
                    : net.minecraft.world.level.block.Blocks.GOLD_BLOCK;
            level.setBlock(p, state.defaultBlockState(), 3);
            blocks.add(p.immutable());
        }
        var ship = dev.ryanhcode.sable.api.SubLevelAssemblyHelper.assembleBlocks(level, at, blocks,
                new dev.ryanhcode.sable.companion.math.BoundingBox3i(at, at.offset(size - 1, size - 1, size - 1)));
        if (ship != null) ship.setName(name);
        return ship;
    }

    /** Can anything in sector {@code k} (its square, any height) be within {@code r} of global {@code eye}? */
    private static boolean reaches(ResourceKey<Level> k, Vector3d eye, double r) {
        Vector3d c = Space.offset(k);
        if (c == null) return false;
        double half = Space.HALF + Space.MARGIN;
        double dx = Math.max(0, Math.abs(eye.x - c.x) - half), dz = Math.max(0, Math.abs(eye.z - c.z) - half);
        return dx * dx + dz * dz < r * r;
    }

    /** The ship's blocks, looked at again every {@link #RECHECK} ticks; null if there are none or it is too big. */
    private static @Nullable Snapshot snapshot(ServerSubLevel ship, int now) {
        Snapshot old = SNAPSHOTS.get(ship);
        if (old != null && now - old.tick < RECHECK && now >= old.tick) return old;
        var box = ship.getPlot().getBoundingBox();
        if (box == null) return null;
        int sx = box.maxX() - box.minX() + 1, sy = box.maxY() - box.minY() + 1, sz = box.maxZ() - box.minZ() + 1;
        if (sx <= 0 || sy <= 0 || sz <= 0 || (long) sx * sy * sz > Integer.MAX_VALUE) return null;
        Level level = ship.getLevel();
        IntArrayList cells = new IntArrayList(), states = new IntArrayList();
        int hash = 1;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        scan:
        for (int y = 0; y < sy; y++)
            for (int z = 0; z < sz; z++)
                for (int x = 0; x < sx; x++) {
                    var state = level.getBlockState(p.set(box.minX() + x, box.minY() + y, box.minZ() + z));
                    if (state.isAir()) continue;
                    int cell = (y * sz + z) * sx + x, id = Block.getId(state);
                    cells.add(cell);
                    states.add(id);
                    hash = 31 * (31 * hash + cell) + id;
                    if (cells.size() >= SableTransfer.MAX_BLOCKS) break scan;
                }
        if (cells.isEmpty()) return null;
        hash = 31 * hash + box.minX() * 7 + box.minY() * 13 + box.minZ() * 17 + sx + sy * 3 + sz * 5;
        var payload = new ShipGhostPayload(ship.getUniqueId(), box.minX(), box.minY(), box.minZ(), sx, sy, sz,
                cells.toIntArray(), states.toIntArray());
        Snapshot snap = new Snapshot(payload, hash, now);
        SNAPSHOTS.put(ship, snap);
        return snap;
    }
}
