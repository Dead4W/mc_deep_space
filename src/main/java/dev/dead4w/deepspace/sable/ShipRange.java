package dev.dead4w.deepspace.sable;

import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.DeepSpaceConfig;
import dev.dead4w.deepspace.planet.Space;
import dev.ryanhcode.sable.SableConfig;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Loaded ships in space stay loaded and networked out to {@link DeepSpaceConfig#SHIP_RANGE} from any player in
 * space, measured in global positions: a player near a sector's edge (or a sphere of influence's) keeps the ships
 * just over it, in the other level, loaded too ({@link ShipGhosts} shows them). Sable on its own keeps a ship only
 * while the chunks under it are loaded, that is within a player's view distance.
 */
@EventBusSubscriber(modid = DeepSpace.MOD_ID)
public final class ShipRange {
    private ShipRange() {}

    /** Holds the chunks under a ship block ticking (Sable's "loaded enough"); refreshed well before it times out. */
    private static final TicketType<ChunkPos> TICKET =
            TicketType.create("deep_space_ship_range", Comparator.comparingLong(ChunkPos::toLong), 40);
    private static final int REFRESH = 10;

    /** Where players in space are, globally (a self-test's observers too, {@link #observe}). */
    private static List<Vector3d> viewers = List.of();
    /** Observers without a player: space level and position in it (the self-test, {@code ShipRangeTest}). */
    private record Observer(ResourceKey<Level> level, Vector3d at) {}

    private static final List<Observer> OBSERVERS = new ArrayList<>();

    public static void observe(ResourceKey<Level> level, Vector3d at) {
        OBSERVERS.add(new Observer(level, at));
    }

    public static void stopObserving() {
        OBSERVERS.clear();
    }

    /** Sable's tracking range in {@code level}: the ship range in space. */
    public static double tracking(Level level, double sable) {
        return Space.is(level) ? Math.max(sable, DeepSpaceConfig.shipRange()) : sable;
    }

    public static double tracking(Level level) {
        return tracking(level, SableConfig.SUB_LEVEL_TRACKING_RANGE.getAsDouble());
    }

    /** Asteroids are sub-levels too ({@link SableAsteroids}); they come and go with the asteroid fields. */
    public static boolean ship(ServerSubLevel s) {
        return !s.isRemoved() && !"Asteroid".equals(s.getName());
    }

    /** Is a player in space (in any space level, or a self-test observer) within the ship range of this ship? */
    public static boolean watched(ServerSubLevel ship) {
        if (viewers.isEmpty() || !ship(ship) || !Space.is(ship.getLevel())) return false;
        Vector3d g = Space.toGlobal(ship.getLevel().dimension(), ship.logicalPose().position());
        double r = DeepSpaceConfig.shipRange();
        for (Vector3d v : viewers) {
            if (v.distanceSquared(g) < r * r) return true;
        }
        return false;
    }

    @SubscribeEvent
    static void tick(ServerTickEvent.Pre e) {
        var server = e.getServer();
        List<Vector3d> list = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (Space.is(p.level())) list.add(Space.toGlobal(p.level().dimension(), p.getX(), p.getY(), p.getZ()));
        }
        for (Observer o : OBSERVERS) list.add(Space.toGlobal(o.level, o.at));
        viewers = list;
        if (list.isEmpty() || server.getTickCount() % REFRESH != 0) return;
        for (ServerLevel level : server.getAllLevels()) {
            if (!Space.is(level) || !(SubLevelContainer.getContainer(level) instanceof ServerSubLevelContainer container)) continue;
            for (ServerSubLevel ship : container.getAllSubLevels()) {
                if (watched(ship) && !FastShips.chunkless(ship)) hold(level, ship);
            }
        }
    }

    private static void hold(ServerLevel level, ServerSubLevel ship) {
        var b = ship.boundingBox();
        int x0 = Mth.floor(b.minX() - 1) >> 4, x1 = Mth.floor(b.maxX() + 1) >> 4;
        int z0 = Mth.floor(b.minZ() - 1) >> 4, z1 = Mth.floor(b.maxZ() + 1) >> 4;
        // A runaway bounding box must not load a continent of chunks.
        if ((long) (x1 - x0 + 1) * (z1 - z0 + 1) > 256) return;
        var chunks = level.getChunkSource();
        for (int x = x0; x <= x1; x++)
            for (int z = z0; z <= z1; z++) {
                ChunkPos pos = new ChunkPos(x, z);
                // distance 1: ticket level 32, block ticking (forced, so the ticking tracker counts it too)
                chunks.addRegionTicket(TICKET, pos, 1, pos, true);
            }
    }
}
