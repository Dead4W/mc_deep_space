package dev.dead4w.deepspace.planet;

import com.mojang.logging.LogUtils;
import dev.dead4w.deepspace.network.PlanetTilePayload;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

/**
 * The planet as seen from afar (PLAN.md 6.3, S5): a map of biomes and rough heights on a grid. Nothing is
 * generated: no chunks and no block columns. The biome comes from the climate sampler (a few noise samples), and
 * the height is an estimate:
 * <ul>
 *   <li>our own planets ask their terrain function ({@link MoonTerrain#height}, {@link MarsTerrain#height});</li>
 *   <li>multi-noise worlds (the Overworld) read it off the climate's {@code depth}, which is
 *       {@code offset + yGradient(-64 → 1.5, 320 → -1.5)}. That is zero at the base terrain height, so
 *       h ≈ y + 128 · depth(y).</li>
 * </ul>
 * A sample costs microseconds, not the ~2 ms of a real height.
 * <p>
 * Tiles have {@link #N}×{@link #N} cells. Levels 0..3 get finer: levels 0..{@link #PREMADE} (the globes) are made
 * with the world, planet after planet on all cores ({@link GenProgress} shows it). The finer levels
 * are asked for by clients near them and made by a few low-priority background threads: coarse levels first,
 * nearest first. Tiles are kept on disk in the world folder.
 */
@EventBusSubscriber(modid = dev.dead4w.deepspace.DeepSpace.MOD_ID)
public final class PlanetTiles {
    private PlanetTiles() {}

    private static final Logger LOG = LogUtils.getLogger();
    /** Cells per tile side. */
    public static final int N = 64;
    /**
     * Blocks between samples, per level, roughly: a planet's real size is no power of two, so its tiles are a little
     * wider or narrower ({@link #spacing}). The ratios between levels are exact.
     */
    public static final int[] SPACING = {1024, 128, 32, 8};
    /** Bump when the generator changes, so old tiles on disk are not used. */
    private static final String VERSION = "v9";
    /** Extra samples around each tile (shared with the neighbours): the client smooths colours and works out normals
     * across tile edges with them, so neighbouring tiles agree exactly along the seam. */
    public static final int APRON = 2;
    /** Samples per tile side, apron included. */
    public static final int W = N + 1 + 2 * APRON;

    public record Key(ResourceKey<Level> dim, int level, int tx, int tz) {}

    /**
     * Estimated ground height (under water: the sea floor) and biome network id per sample; W×W samples,
     * sample (i, j) of the tile (0..N) at index (j + APRON) · W + i + APRON.
     */
    public record Tile(short[] height, short[] biome) {
        public static final int SAMPLES = W * W;

        public byte[] pack() {
            byte[] raw = new byte[SAMPLES * 4];
            for (int i = 0; i < SAMPLES; i++) {
                raw[i * 2] = (byte) (height[i] >> 8);
                raw[i * 2 + 1] = (byte) height[i];
                raw[SAMPLES * 2 + i * 2] = (byte) (biome[i] >> 8);
                raw[SAMPLES * 2 + i * 2 + 1] = (byte) biome[i];
            }
            Deflater d = new Deflater(6);
            d.setInput(raw);
            d.finish();
            byte[] buf = new byte[raw.length + 64];
            int n = d.deflate(buf);
            d.end();
            return Arrays.copyOf(buf, n);
        }

        public static Tile unpack(byte[] data) {
            byte[] raw = new byte[SAMPLES * 4];
            Inflater inf = new Inflater();
            inf.setInput(data);
            try {
                inf.inflate(raw);
            } catch (DataFormatException e) {
                throw new IllegalArgumentException(e);
            } finally {
                inf.end();
            }
            short[] h = new short[SAMPLES], b = new short[SAMPLES];
            for (int i = 0; i < SAMPLES; i++) {
                h[i] = (short) ((raw[i * 2] << 8) | (raw[i * 2 + 1] & 0xFF));
                b[i] = (short) ((raw[SAMPLES * 2 + i * 2] << 8) | (raw[SAMPLES * 2 + i * 2 + 1] & 0xFF));
            }
            return new Tile(h, b);
        }
    }

    /**
     * Tiles around the globe at a level (x wraps every this many tiles): at level 0 a multiple of 4 (whole rows of
     * tiles from pole to pole) near C / (N · 1024).
     */
    public static int tilesAround(Planet p, int level) {
        int n0 = 4 * Math.max(1, Math.round(p.circumference() / (4f * N * SPACING[0])));
        return n0 * (SPACING[0] / SPACING[level]);
    }

    /** Blocks between samples of a planet's tiles at a level. */
    public static double spacing(Planet p, int level) {
        return (double) p.circumference() / ((double) N * tilesAround(p, level));
    }

    /** The globe keeps twice as many columns as rows regardless of the map aspect ratio. */
    public static double spacingZ(Planet p, int level) {
        return 2.0 * p.mapHeight() / (N * tilesAround(p, level));
    }

    /** Tile index wrapped into [-n/2, n/2). */
    public static int wrapTx(Planet p, int level, int tx) {
        int n = tilesAround(p, level);
        return Math.floorMod(tx + n / 2, n) - n / 2;
    }

    // ---- server state --------------------------------------------------------------------------------------------

    private static MinecraftServer server;
    /** The tiles' folder, resolved once on the server thread: Minecraft's own lookup is not safe across threads. */
    private static volatile Path root;
    /** Packed tiles recently used (bytes ready to send). */
    private static final Map<Key, byte[]> MEMORY = Collections.synchronizedMap(new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Key, byte[]> e) {
            return size() > 4096;
        }
    });

    /** A tile to make: coarse levels first, then nearest to the player who asked. */
    private record Job(Key key, double priority, long order, CompletableFuture<byte[]> done) implements Comparable<Job> {
        @Override
        public int compareTo(Job o) {
            int c = Double.compare(priority, o.priority);
            return c != 0 ? c : Long.compare(order, o.order);
        }
    }

    private static final PriorityBlockingQueue<Job> QUEUE = new PriorityBlockingQueue<>();
    private static final Map<Key, CompletableFuture<byte[]>> PENDING = new ConcurrentHashMap<>();
    private static final java.util.concurrent.atomic.AtomicLong ORDER = new java.util.concurrent.atomic.AtomicLong();
    private static final List<Thread> workers = new ArrayList<>();
    private static volatile boolean running;
    /**
     * Levels made with the world, before anyone can join: the globe only. Level 1 (128 blocks) of the whole Overworld
     * would be 8192 tiles, so it is made around whoever comes near, like the finer ones.
     */
    public static final int PREMADE = 0;

    @SubscribeEvent
    static void started(ServerStartedEvent e) {
        server = e.getServer();
        root = server.getWorldPath(LevelResource.ROOT).resolve("deep_space_planet").resolve(VERSION);
        // the look from orbit is wanted by everyone who looks from afar: made with the world, before anyone can join
        long t0 = System.nanoTime();
        int all = 0, madeAll = 0;
        List<Planet> planets = new ArrayList<>();
        for (Planet p : Planet.ordered()) if (server.getLevel(p.dimension()) != null) planets.add(p);
        for (Planet p : planets) {
            List<Key> keys = new ArrayList<>();
            for (int level = 0; level <= PREMADE; level++) {
                int n = tilesAround(p, level);
                for (int tz = -n / 4; tz < n / 4; tz++)
                    for (int tx = -n / 2; tx < n / 2; tx++) keys.add(new Key(p.dimension(), level, tx, tz));
            }
            GenProgress.begin(p, keys.size());
        }
        for (Planet p : planets) {
            List<Key> keys = new ArrayList<>();
            for (int level = 0; level <= PREMADE; level++) {
                int n = tilesAround(p, level);
                for (int tz = -n / 4; tz < n / 4; tz++)
                    for (int tx = -n / 2; tx < n / 2; tx++) keys.add(new Key(p.dimension(), level, tx, tz));
            }
            long t1 = System.nanoTime();
            java.util.concurrent.atomic.AtomicInteger made = new java.util.concurrent.atomic.AtomicInteger();
            java.util.concurrent.atomic.AtomicInteger done = new java.util.concurrent.atomic.AtomicInteger();
            int total = keys.size();
            keys.parallelStream().forEach(k -> {
                byte[] data = load(k);
                if (data == null) {
                    data = compute(k).pack();
                    save(k, data);
                    made.incrementAndGet();
                }
                if (k.level() == 0) MEMORY.put(k, data); // the finer ones are read from disk when asked for
                GenProgress.step(p);
                int d = done.incrementAndGet();
                if (d * 4 / total != (d - 1) * 4 / total && d < total)
                    LOG.info("Planet map {}: {}%", p.dimension().location(), d * 100 / total);
            });
            LOG.info("Planet map {}: {} tiles ({} made) in {} ms", p.dimension().location(), total, made.get(),
                    (System.nanoTime() - t1) / 1_000_000);
            all += total;
            madeAll += made.get();
        }
        GenProgress.finish();
        LOG.info("Planet globes ready: {} tiles ({} made) in {} ms", all, madeAll, (System.nanoTime() - t0) / 1_000_000);

        // finer tiles: a few low-priority threads, as clients ask
        running = true;
        int threads = Math.clamp(Runtime.getRuntime().availableProcessors() / 8, 1, 4);
        for (int i = 0; i < threads; i++) {
            Thread t = new Thread(PlanetTiles::work, "deep_space planet tiles #" + i);
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            t.start();
            workers.add(t);
        }
    }

    @SubscribeEvent
    static void stopping(ServerStoppingEvent e) {
        running = false;
        for (Thread t : workers) t.interrupt();
        workers.clear();
        server = null;
        root = null;
        QUEUE.clear();
        MEMORY.clear();
        PENDING.clear();
        GenProgress.reset();
    }

    /** A tile of the map if it is in memory (the loading screen of a single player game shows the globes from it). */
    public static @org.jetbrains.annotations.Nullable Tile peek(Key key) {
        byte[] m = MEMORY.get(key);
        return m == null ? null : Tile.unpack(m);
    }

    private static void work() {
        while (!Thread.currentThread().isInterrupted()) {
            Job j;
            try {
                j = QUEUE.take();
            } catch (InterruptedException e) {
                return;
            }
            try {
                byte[] data = load(j.key());
                if (data == null) {
                    yieldToServer();
                    data = compute(j.key()).pack();
                    save(j.key(), data);
                }
                MEMORY.put(j.key(), data);
                PENDING.remove(j.key());
                j.done().complete(data);
            } catch (Throwable t) {
                PENDING.remove(j.key());
                j.done().completeExceptionally(t);
                LOG.warn("Planet tile {} failed", j.key(), t);
            }
        }
    }

    /** The tile, packed: from memory, disk, or queued for the background thread with this priority. */
    public static CompletableFuture<byte[]> get(Key key, double priority) {
        byte[] m = MEMORY.get(key);
        if (m != null) return CompletableFuture.completedFuture(m);
        if (!running) return CompletableFuture.failedFuture(new IllegalStateException("no server"));
        return PENDING.computeIfAbsent(key, k -> {
            CompletableFuture<byte[]> f = new CompletableFuture<>();
            QUEUE.add(new Job(k, priority, ORDER.incrementAndGet(), f));
            return f;
        });
    }

    /** Background work waits (up to 3 s a tile) while the server is behind: the tick and chunk generation come first. */
    private static void yieldToServer() {
        MinecraftServer srv = server;
        for (int i = 0; i < 60 && srv != null && srv.getAverageTickTimeNanos() > 40_000_000L; i++) {
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private static Path file(Key k) {
        Planet p = Planet.of(k.dim());
        return root.resolve(p.circumference() + "x" + p.mapHeight())
                .resolve(k.dim().location().getNamespace() + "_" + k.dim().location().getPath())
                .resolve(k.level() + "_" + k.tx() + "_" + k.tz() + ".bin");
    }

    private static byte[] load(Key k) {
        try {
            Path f = file(k);
            return Files.exists(f) ? Files.readAllBytes(f) : null;
        } catch (IOException e) {
            return null;
        }
    }

    private static void save(Key k, byte[] data) {
        try {
            Path f = file(k);
            Files.createDirectories(f.getParent());
            Files.write(f, data);
        } catch (IOException e) {
            LOG.warn("Could not save planet tile {}", k, e);
        }
    }

    /** Same quart alignment and quantization as Climate.Sampler.sample, skipping the five unused fields. */
    public static int baseHeight(Climate.Sampler sampler, int qx, int sea, int qz) {
        var at = new DensityFunction.SinglePointContext(QuartPos.toBlock(qx),
                QuartPos.toBlock(QuartPos.fromBlock(sea)), QuartPos.toBlock(qz));
        long depth = Climate.quantizeCoord((float) sampler.depth().compute(at));
        return Math.round(sea + 128 * Climate.unquantizeCoord(depth));
    }

    /** Samples the climate (and our terrain functions): thread-safe, the same calls world generation makes. */
    static Tile compute(Key k) {
        ServerLevel level = server.getLevel(k.dim());
        Planet p = Planet.of(k.dim());
        if (level == null || p == null) throw new IllegalArgumentException("not a planet: " + k.dim());
        var src = level.getChunkSource();
        var rs = src.randomState();
        var source = src.getGenerator().getBiomeSource();
        var sampler = rs.sampler();
        var biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
        // our terrain function, wherever other mods' wrappers put it in the tree
        DensityFunction[] found = new DensityFunction[1];
        rs.router().initialDensityWithoutJaggedness().mapAll(f -> {
            if (f instanceof MoonTerrain || f instanceof MarsTerrain) found[0] = f;
            return f;
        });
        DensityFunction terrain = found[0];
        int sea = p.seaLevel();
        double s = spacing(p, k.level()), sz = spacingZ(p, k.level());
        short[] h = new short[Tile.SAMPLES], b = new short[Tile.SAMPLES];
        for (int j = -APRON; j <= N + APRON; j++)
            for (int i = -APRON; i <= N + APRON; i++) {
                int x = (int) Math.round((k.tx() * N + i) * s), z = (int) Math.round((k.tz() * N + j) * sz);
                int qx = QuartPos.fromBlock(x), qz = QuartPos.fromBlock(z);
                int y;
                Holder<Biome> biome;
                if (terrain instanceof MoonTerrain t) y = (int) Math.round(t.height(x, z));
                else if (terrain instanceof MarsTerrain t) y = (int) Math.round(t.height(x, z));
                else y = Integer.MIN_VALUE;
                if (y == Integer.MIN_VALUE && source instanceof MultiNoiseBiomeSource multi) {
                    // depth at sea level → base height; the biome is then read at that height (at the surface, not
                    // a cave biome under a mountain)
                    y = baseHeight(sampler, qx, sea, qz);
                    y = Math.max(level.getMinBuildHeight(), Math.min(level.getMaxBuildHeight() - 1, y));
                    biome = multi.getNoiseBiome(sampler.sample(qx, QuartPos.fromBlock(Math.max(y, sea)), qz));
                } else {
                    if (y == Integer.MIN_VALUE) y = sea + 1;
                    biome = source.getNoiseBiome(qx, QuartPos.fromBlock(Math.max(y, sea)), qz, sampler);
                }
                int idx = (j + APRON) * W + i + APRON;
                h[idx] = (short) y;
                b[idx] = (short) biomes.getId(biome.value());
            }
        return new Tile(h, b);
    }

    // ---- requests from clients -----------------------------------------------------------------------------------

    /** A client wants these tiles of a planet. Far-off requests (not near the player) are ignored, except level 0. */
    public static void request(ServerPlayer player, ResourceKey<Level> dim, List<int[]> tiles) {
        Planet p = Planet.of(dim);
        if (p == null || dim != p.dimension() || !running) return;
        // where the player is on this planet's map: from the planet itself, from space, or from another planet
        // (its sky shows this one: the whole globe is asked for from there)
        double px, pz;
        Planet home = Planet.of(player.level().dimension());
        if (home == p) {
            px = player.getX();
            pz = player.getZ();
        } else if (dev.dead4w.deepspace.planet.Space.is(player.level().dimension()) || home != null) {
            var space = home != null ? home.toSpace(player.getX(), player.getY(), player.getZ())
                    : dev.dead4w.deepspace.planet.Space.toGlobal(player.level().dimension(), player.getX(), player.getY(), player.getZ());
            var m = p.fromSpace(space);
            px = m.x;
            pz = m.z;
        } else return;
        int count = 0;
        for (int[] t : tiles) {
            if (++count > 256) break;
            int lvl = t[0];
            if (lvl < 0 || lvl >= SPACING.length) continue;
            double size = N * spacing(p, lvl), sizeZ = N * spacingZ(p, lvl);
            int tx = wrapTx(p, lvl, t[1]), tz = t[2];
            double x = (tx + 0.5) * size, z = (tz + 0.5) * sizeZ;
            // straight, or over the nearer pole
            double dist = Math.min(Math.hypot(p.wrapX(x - px), z - pz),
                    Math.hypot(p.wrapX(x + p.halfC() - px), p.mapHeight() - Math.abs(z + pz)));
            if (Math.abs(tz + 0.5) > tilesAround(p, lvl) / 4.0 || lvl > 0 && dist > 280_000) continue;
            Key key = new Key(dim, lvl, tx, tz);
            // coarse levels first; within a level, nearest first
            get(key, lvl * 1e7 + dist).thenAccept(data -> {
                MinecraftServer srv = server;
                if (srv != null) srv.execute(() -> {
                    if (!player.hasDisconnected())
                        PacketDistributor.sendToPlayer(player, new PlanetTilePayload(dim.location(), lvl, t[1], tz, data));
                });
            });
        }
    }
}
