package dev.dead4w.deepspace.sable;

import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.mixin.ServerPlayerRespawnAccessor;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.mixinterface.respawn_point.ServerPlayerRespawnExtension;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.tracking_points.SubLevelTrackingPointSavedData;
import dev.ryanhcode.sable.sublevel.tracking_points.TrackingPoint;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Sable keeps a player's place on a ship (where they logged out, the bed they sleep in) as a tracking point in the
 * saved data of the ship's level, and moves it along when the ship is saved somewhere else in that level. A ship
 * that moves into another level ({@link SableTransfer}: the next sector, a planet, space) is a new sub-level there,
 * and the old one's points were left behind: whoever was offline came back where the ship had left the level, and
 * respawned there. Move them with the ship, and remember where they went: the player's own save still names the
 * old level.
 */
@EventBusSubscriber(modid = DeepSpace.MOD_ID)
public final class ShipPoints extends SavedData {
    private static final String ID = "deep_space_ship_points";
    /** Tracking point (a player's UUID for the login point, a respawn point's own) to the level it moved to. */
    private final Map<UUID, ResourceKey<Level>> moved = new HashMap<>();

    private static ShipPoints get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(ShipPoints::new, ShipPoints::load, null), ID);
    }

    private static ShipPoints load(CompoundTag tag, HolderLookup.Provider provider) {
        var data = new ShipPoints();
        for (String key : tag.getAllKeys()) {
            data.moved.put(UUID.fromString(key), ResourceKey.create(Registries.DIMENSION,
                    ResourceLocation.parse(tag.getString(key))));
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        moved.forEach((id, level) -> tag.putString(id.toString(), level.location().toString()));
        return tag;
    }

    /** {@code src} became {@code dst}, its plot shifted by {@code shift}: its tracking points go with it. */
    public static void migrate(ServerLevel from, ServerSubLevel src, ServerLevel to, ServerSubLevel dst, Vec3i shift) {
        var fromData = SubLevelTrackingPointSavedData.getOrLoad(from);
        var toData = SubLevelTrackingPointSavedData.getOrLoad(to);
        var server = from.getServer();
        var points = get(server);
        int count = 0;
        // Read the entries before changing the map: Sable's (fastutil) entries are its own and cleared on removal.
        var found = new java.util.LinkedHashMap<UUID, TrackingPoint>();
        for (var e : fromData.getAllTrackingPoints()) found.put(e.getKey(), e.getValue());
        for (var e : found.entrySet()) {
            UUID id = e.getKey();
            TrackingPoint p = e.getValue();
            if (!p.inSubLevel() || !(src.getUniqueId().equals(p.subLevelID())
                    || Sable.HELPER.getContaining(from, p.point()) == src)) continue;
            Vector3d local = new Vector3d(p.point()).add(shift.getX(), shift.getY(), shift.getZ());
            Vector3d world = dst.logicalPose().transformPosition(new Vector3d(local));
            fromData.removeTrackingPoint(id);
            toData.setTrackingPoint(id, new TrackingPoint(true, dst.getUniqueId(), null, local, world));
            points.moved.put(id, to.dimension());
            count++;
            // A player online right now who sleeps aboard: their respawn follows at once.
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (id.equals(((ServerPlayerRespawnExtension) player).sable$getRespawnPoint()))
                    respawnAt(player, to.dimension(), local);
            }
        }
        if (count > 0) {
            points.setDirty();
            DeepSpace.LOG.info("{} tracking points moved with ship {} -> {} into {}", count, src.getUniqueId(),
                    dst.getUniqueId(), to.dimension().location());
        }
    }

    private static void respawnAt(ServerPlayer player, ResourceKey<Level> level, Vector3d local) {
        var respawn = (ServerPlayerRespawnAccessor) player;
        respawn.deep_space$setRespawnDimension(level);
        respawn.deep_space$setRespawnPosition(BlockPos.containing(local.x, local.y, local.z));
    }

    public static boolean has(MinecraftServer server, @Nullable ResourceKey<Level> key, UUID point) {
        ServerLevel level = key == null ? null : server.getLevel(key);
        return level != null && SubLevelTrackingPointSavedData.getOrLoad(level).getTrackingPoint(point) != null;
    }

    /**
     * The level to look for a tracking point in, when it moved away from {@code saved} (the level a player's save
     * names) with its ship; else null.
     */
    public static @Nullable ServerLevel movedTo(MinecraftServer server, UUID point, @Nullable ResourceKey<Level> saved) {
        if (has(server, saved, point)) return null;
        var key = get(server).moved.get(point);
        return has(server, key, point) ? server.getLevel(key) : null;
    }

    /** A respawn point aboard a ship that moved to another level while the player was offline. */
    @SubscribeEvent
    static void loggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        UUID point = ((ServerPlayerRespawnExtension) player).sable$getRespawnPoint();
        if (point == null) return;
        ServerLevel level = movedTo(player.server, point, player.getRespawnDimension());
        if (level == null) return;
        var p = SubLevelTrackingPointSavedData.getOrLoad(level).getTrackingPoint(point);
        respawnAt(player, level.dimension(), p.point());
        DeepSpace.LOG.info("Respawn point of {} followed its ship into {}", player.getName().getString(), level.dimension().location());
    }
}
