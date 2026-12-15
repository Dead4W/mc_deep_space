package dev.dead4w.deepspace.planet;

import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.sable.SableAsteroids;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import org.joml.Vector3d;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.*;

/**
 * Space keeps no blocks in its world (PLAN.md 6.3 S6): empty chunks are neither generated with anything nor saved.
 * Everything solid out there is a Sable sub-level:
 * <ul>
 *   <li>Asteroids are made from the seed ({@link Asteroids}) as sub-levels when a player first comes within
 *       {@link #RANGE}. Then they are kept like ships, and each is made only once.</li>
 *   <li>A block set down in empty space becomes a grid of its own.</li>
 * </ul>
 */
@EventBusSubscriber(modid = DeepSpace.MOD_ID)
public final class SpaceAsteroids {
    private SpaceAsteroids() {}

    /** Asteroids within this distance of a player are made. */
    static final int RANGE = 1200;

    /** Asteroid cubes already made, and their sub-level. */
    static final class Data extends SavedData {
        final Map<Long, UUID> made = new HashMap<>();

        static Data get(ServerLevel level) {
            return level.getDataStorage().computeIfAbsent(new Factory<>(Data::new, Data::load), "deep_space_asteroids");
        }

        static Data load(CompoundTag tag, HolderLookup.Provider reg) {
            Data d = new Data();
            for (Tag t : tag.getList("made", Tag.TAG_COMPOUND)) {
                CompoundTag c = (CompoundTag) t;
                d.made.put(c.getLong("cell"), c.getUUID("id"));
            }
            return d;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider reg) {
            ListTag list = new ListTag();
            made.forEach((cell, id) -> {
                CompoundTag c = new CompoundTag();
                c.putLong("cell", cell);
                c.putUUID("id", id);
                list.add(c);
            });
            tag.put("made", list);
            return tag;
        }
    }

    /**
     * Asteroids to make, nearest first. The shape is worked out on a background thread; the blocks are set on the
     * main thread, {@link #PER_TICK} a tick (a big asteroid is ~100 000 blocks), one asteroid at a time. An asteroid
     * is made in the sector its centre is in, once a player in that sector comes near.
     */
    private record Job(ResourceKey<Level> sector, Asteroids.Asteroid asteroid) {}

    private static final Map<Long, Job> QUEUE = new LinkedHashMap<>();
    private static final List<GlobalPos> LOOSE = new ArrayList<>();
    static final int PER_TICK = 20_000;
    private static java.util.concurrent.CompletableFuture<SableAsteroids.Shape> shaping;
    private static Job shapingJob;
    private static SableAsteroids.Build building;
    private static ResourceKey<Level> buildingSector;
    private static long buildingCell;

    private static List<ServerLevel> sectors(MinecraftServer server) {
        List<ServerLevel> out = new ArrayList<>();
        for (ServerLevel l : server.getAllLevels()) if (Space.is(l) && Space.frame(l.dimension()) == null) out.add(l);
        return out;
    }

    @SubscribeEvent
    static void tick(ServerTickEvent.Post e) {
        MinecraftServer server = e.getServer();
        if (!LOOSE.isEmpty()) {
            for (GlobalPos p : LOOSE) {
                ServerLevel l = server.getLevel(p.dimension());
                if (l != null) SableAsteroids.assembleSingle(l, p.pos());
            }
            LOOSE.clear();
        }
        if (server.getTickCount() % 100 == 50)
            for (ServerLevel level : sectors(server)) {
                Set<UUID> keep = new HashSet<>(Data.get(level).made.values());
                if (building != null) keep.add(building.id());
                int n = SableAsteroids.removeUnknown(level, keep);
                if (n > 0) com.mojang.logging.LogUtils.getLogger().info("Removed {} half-built asteroid(s) in {}", n, level.dimension().location());
            }
        if (building != null) {
            ServerLevel level = server.getLevel(buildingSector);
            if (level == null) {
                building = null;
                return;
            }
            if (building.step(PER_TICK)) {
                if (building.removed()) { // try again later
                    com.mojang.logging.LogUtils.getLogger().warn("Asteroid build cut short: sub-level {} was put away", building.id());
                    building = null;
                    return;
                }
                Data data = Data.get(level);
                data.made.put(buildingCell, building.id());
                data.setDirty();
                int strays = SableAsteroids.removeStrays(level, building.asteroid(), data.made.values());
                com.mojang.logging.LogUtils.getLogger().info("Asteroid made: sub-level {} at {} in {}{}", building.id(),
                        SableAsteroids.position(level, building.id()), level.dimension().location(),
                        strays > 0 ? " (" + strays + " half-built removed)" : "");
                building = null;
            }
            return;
        }
        if (shaping != null) {
            if (!shaping.isDone()) return;
            SableAsteroids.Shape shape = shaping.getNow(null);
            shaping = null;
            Job job = shapingJob;
            ServerLevel level = server.getLevel(job.sector());
            long cell = Asteroids.cell(job.asteroid());
            if (shape != null && level != null && !Data.get(level).made.containsKey(cell)) {
                building = SableAsteroids.start(level, shape);
                buildingSector = job.sector();
                buildingCell = cell;
            }
            return;
        }
        if (server.getTickCount() % 20 == 0) {
            QUEUE.clear();
            List<Job> want = new ArrayList<>();
            for (ServerLevel level : sectors(server)) {
                if (level.players().isEmpty()) continue;
                Data data = Data.get(level);
                for (ServerPlayer p : level.players()) {
                    Vector3d g = Space.toGlobal(level.dimension(), p.getX(), p.getY(), p.getZ());
                    for (Asteroids.Asteroid a : Asteroids.within(level.getSeed(), (long) Math.floor(g.x), (int) Math.floor(g.y),
                            (long) Math.floor(g.z), RANGE, dev.dead4w.deepspace.planet.Asteroids.MIN_Y, dev.dead4w.deepspace.planet.Asteroids.MAX_Y))
                        if (Space.sectorOf(null, new Vector3d(a.x(), a.y(), a.z())).equals(level.dimension())
                                && !data.made.containsKey(Asteroids.cell(a)))
                            want.add(new Job(level.dimension(), a));
                }
            }
            want.sort(Comparator.comparingDouble(j -> nearest(server.getLevel(j.sector()), j.asteroid())));
            for (Job j : want) QUEUE.putIfAbsent(Asteroids.cell(j.asteroid()), j);
        }
        Iterator<Map.Entry<Long, Job>> it = QUEUE.entrySet().iterator();
        if (!it.hasNext()) return;
        Job job = it.next().getValue();
        it.remove();
        shape(job);
    }

    private static void shape(Job job) {
        shapingJob = job;
        Asteroids.Asteroid a = job.asteroid();
        shaping = java.util.concurrent.CompletableFuture.supplyAsync(() -> SableAsteroids.Shape.of(a));
    }

    /** A half-built asteroid is finished before the world is saved (or it would be made twice). */
    @SubscribeEvent
    static void stopping(net.neoforged.neoforge.event.server.ServerStoppingEvent e) {
        ServerLevel level = building == null ? null : e.getServer().getLevel(buildingSector);
        if (level != null && !building.removed()) {
            building.step(Integer.MAX_VALUE);
            Data data = Data.get(level);
            data.made.put(buildingCell, building.id());
            data.setDirty();
        }
        building = null;
    }

    @SubscribeEvent
    static void stopped(net.neoforged.neoforge.event.server.ServerStoppedEvent e) {
        QUEUE.clear();
        LOOSE.clear();
        shaping = null;
        shapingJob = null;
        building = null;
    }

    /** Squared distance from the nearest player of the sector (asteroid positions are global). */
    private static double nearest(ServerLevel level, Asteroids.Asteroid a) {
        Vector3d c = SableAsteroids.local(level, a);
        double best = Double.MAX_VALUE;
        for (ServerPlayer p : level.players()) best = Math.min(best, p.distanceToSqr(c.x, c.y, c.z));
        return best;
    }

    @SubscribeEvent
    static void placed(BlockEvent.EntityPlaceEvent e) {
        if (e.getLevel() instanceof ServerLevel level && Space.is(level)
                && !SableAsteroids.plotChunk(level, new net.minecraft.world.level.ChunkPos(e.getPos())))
            LOOSE.add(GlobalPos.of(level.dimension(), e.getPos().immutable())); // after the placing is done
    }

    /** Debug: makes the nearest asteroid of this sector not made yet within 2000 blocks. */
    public static String makeNearest(ServerLevel level, BlockPos pos) {
        if (!Space.is(level)) return "not in space";
        if (Space.frame(level.dimension()) != null) return "no asteroids near a planet: only in the sun's space";
        Data data = Data.get(level);
        Vector3d g = Space.toGlobal(level.dimension(), pos.getX(), pos.getY(), pos.getZ());
        Asteroids.Asteroid best = null;
        double bestD = Double.MAX_VALUE;
        for (Asteroids.Asteroid a : Asteroids.within(level.getSeed(), (long) Math.floor(g.x), (int) Math.floor(g.y), (long) Math.floor(g.z), 2000,
                dev.dead4w.deepspace.planet.Asteroids.MIN_Y, dev.dead4w.deepspace.planet.Asteroids.MAX_Y)) {
            if (data.made.containsKey(Asteroids.cell(a)) || !Space.sectorOf(null, new Vector3d(a.x(), a.y(), a.z())).equals(level.dimension()))
                continue;
            double d = g.distanceSquared(a.x(), a.y(), a.z());
            if (d < bestD) {
                bestD = d;
                best = a;
            }
        }
        if (best == null) return "no asteroid left within 2000";
        if (shaping != null || building != null) return "busy with another asteroid";
        shape(new Job(level.dimension(), best));
        Vector3d c = SableAsteroids.local(level, best);
        return "asteroid r" + Math.round(best.r()) + " at " + (int) c.x + " " + (int) c.y + " " + (int) c.z + " queued";
    }

    /** The asteroid's sub-level, when it was made (for the ore scanner). */
    public static UUID made(ServerLevel level, Asteroids.Asteroid a) {
        return Data.get(level).made.get(Asteroids.cell(a));
    }
}
