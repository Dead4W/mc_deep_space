package dev.dead4w.deepspace.dh;

import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiDistantGeneratorMode;
import com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiWorldGenerationStep;
import com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiWorldGeneratorReturnType;
import com.seibel.distanthorizons.api.interfaces.block.IDhApiBiomeWrapper;
import com.seibel.distanthorizons.api.interfaces.block.IDhApiBlockStateWrapper;
import com.seibel.distanthorizons.api.interfaces.override.worldGenerator.IDhApiWorldGenerator;
import com.seibel.distanthorizons.api.interfaces.world.IDhApiLevelWrapper;
import com.seibel.distanthorizons.api.objects.data.DhApiTerrainDataPoint;
import com.seibel.distanthorizons.api.objects.data.IDhApiFullDataSource;
import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.planet.Planet;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Distant Horizons' generator on our planets: LODs straight from the planet's terrain functions ({@link LodSampler}),
 * no chunks generated (the approach of Instant Horizons, for sphere-wrapped planets and our own terrain).
 * <p>
 * DH asks for square sections of 64×64 columns at any detail level (a column 2^d blocks wide). Ground heights are
 * sampled on a grid of at most 33×33 points per section and upsampled; on the Moon and Mars, whose ground is one
 * cheap call, every column is sampled. Each column becomes: rock, the biome's under-layer and top block (bare rock
 * on steep slopes, the floor under water), water up to sea level (ice where frozen), a tree canopy in wooded biomes,
 * and air above. When a player goes there, DH replaces this with the real chunks.
 */
public final class PlanetLodGenerator implements IDhApiWorldGenerator {
    /** Detail levels asked for straight from us (DH downsamples nothing): up to sections of 262 144 blocks. */
    static final byte LARGEST_DETAIL = 12;

    private final IDhApiLevelWrapper wrapper;
    private final LodSampler sampler;
    private final IDhApiBlockStateWrapper air;
    private final Map<BlockState, IDhApiBlockStateWrapper> blocks = new ConcurrentHashMap<>();
    private final Map<Holder<Biome>, IDhApiBiomeWrapper> biomes = new ConcurrentHashMap<>();
    private final boolean validate = Boolean.getBoolean("deep_space.dhValidate");

    /** Sections made and the time spent (ns), for the log and {@code /deepspace lod}. */
    static final AtomicLong SECTIONS = new AtomicLong(), NANOS = new AtomicLong();

    public PlanetLodGenerator(IDhApiLevelWrapper wrapper, ServerLevel level, Planet planet) {
        this.wrapper = wrapper;
        this.sampler = new LodSampler(level, planet);
        this.air = DhApi.Delayed.wrapperFactory.getAirBlockStateWrapper();
    }

    @Override
    public byte getSmallestDataDetailLevel() {
        return 0;
    }

    @Override
    public byte getLargestDataDetailLevel() {
        return LARGEST_DETAIL;
    }

    @Override
    public EDhApiWorldGeneratorReturnType getReturnType() {
        return EDhApiWorldGeneratorReturnType.API_DATA_SOURCES;
    }

    @Override
    public boolean runApiValidation() {
        return validate;
    }

    @Override
    public CompletableFuture<Void> generateLod(int chunkPosMinX, int chunkPosMinZ, int lodPosX, int lodPosZ, byte detailLevel,
                                              IDhApiFullDataSource pooledFullDataSource, EDhApiDistantGeneratorMode generatorMode,
                                              ExecutorService worldGeneratorThreadPool, Consumer<IDhApiFullDataSource> resultConsumer) {
        return CompletableFuture.runAsync(() -> {
            long t0 = System.nanoTime();
            try {
                fill(chunkPosMinX * 16, chunkPosMinZ * 16, detailLevel, pooledFullDataSource);
            } catch (RuntimeException e) {
                DeepSpace.LOG.error("Planet LOD failed at chunk {} {} detail {}", chunkPosMinX, chunkPosMinZ, detailLevel, e);
                throw e;
            }
            NANOS.addAndGet(System.nanoTime() - t0);
            long n = SECTIONS.incrementAndGet();
            if (Long.bitCount(n) == 1)
                DeepSpace.LOG.info("Planet LODs: {} sections, {} ms each on average", n, NANOS.get() / n / 1_000_000.0);
            resultConsumer.accept(pooledFullDataSource);
        }, worldGeneratorThreadPool);
    }

    /** The section's columns: block x/z of its corner, detail level. */
    void fill(int bx, int bz, byte detail, IDhApiFullDataSource out) {
        int width = out.getWidthInDataColumns(), col = 1 << detail;
        Section s = section(sampler, bx, bz, width, col);
        List<DhApiTerrainDataPoint> points = new ArrayList<>(8);
        for (int rz = 0; rz < width; rz++)
            for (int rx = 0; rx < width; rx++) {
                points.clear();
                column(s, rx, rz, points);
                out.setApiDataPointColumn(rx, rz, EDhApiWorldGenerationStep.SURFACE, points);
            }
    }

    // ---- sampling ----------------------------------------------------------------------------------------------

    /** Rectangular sampling grid with one extra point on each side for slopes. */
    record Section(int bx, int bz, int col, int x0, int z0, int stepX, int stepZ, int nx, int nz,
                   int[] h, Holder<Biome>[] biome) {
        /** Ground height at block (x, z), bilinear between grid points. */
        double height(double x, double z) {
            double fx = (x - x0) / stepX, fz = (z - z0) / stepZ;
            int i = Math.max(0, Math.min(nx - 2, (int) Math.floor(fx))), j = Math.max(0, Math.min(nz - 2, (int) Math.floor(fz)));
            double u = fx - i, v = fz - j;
            double a = h[j * nx + i], b = h[j * nx + i + 1], c = h[(j + 1) * nx + i], d = h[(j + 1) * nx + i + 1];
            return (a * (1 - u) + b * u) * (1 - v) + (c * (1 - u) + d * u) * v;
        }

        Holder<Biome> biomeAt(double x, double z) {
            int i = (int) Math.round((x - x0) / stepX), j = (int) Math.round((z - z0) / stepZ);
            return biome[Math.max(0, Math.min(nz - 1, j)) * nx + Math.max(0, Math.min(nx - 1, i))];
        }
    }

    @SuppressWarnings("unchecked")
    static Section section(LodSampler sampler, int bx, int bz, int width, int col) {
        int span = width * col;
        // analytic ground: every column (at its centre); else at most 33×33 points, 4 blocks apart at the closest
        // (vanilla interpolates its noise over 4-block cells anyway)
        int step = sampler.analytic() ? col : Math.max(4, Math.max(col, span / 32));
        int off = sampler.analytic() ? col / 2 : 0;
        // Longitude contracts near the poles. Keep the full north-south grid and
        // thin east-west samples only when even the widest parallel in the
        // padded section is at least 16 times smaller than the equator.
        int stepX = step;
        if (sampler.planet == Planet.OVERWORLD && !Boolean.getBoolean("deep_space.flatWorld")) {
            int pole = sampler.planet.quarterC();
            long distance = Math.max(Math.abs(Math.abs((long) bz) - pole),
                    Math.abs(Math.abs((long) bz + span) - pole)) + step;
            if (distance * 16 <= sampler.planet.mapRadius()) stepX *= 4;
        }
        int nx = span / stepX + 3, nz = span / step + 3;
        int x0 = bx - stepX + off, z0 = bz - step + off;
        int[] h = new int[nx * nz];
        Holder<Biome>[] biome = new Holder[nx * nz];
        for (int j = 0; j < nz; j++)
            for (int i = 0; i < nx; i++) {
                int x = x0 + i * stepX, z = z0 + j * step;
                int y = sampler.height(x, z);
                h[j * nx + i] = y;
                biome[j * nx + i] = sampler.biome(x, y, z);
            }
        return new Section(bx, bz, col, x0, z0, stepX, step, nx, nz, h, biome);
    }

    // ---- columns -----------------------------------------------------------------------------------------------

    private static final BlockState STONE = Blocks.STONE.defaultBlockState(), WATER = Blocks.WATER.defaultBlockState(),
            ICE = Blocks.ICE.defaultBlockState();

    /** The column (rx, rz) of the section, bottom up, as DH data points (no gaps: air fills the rest). */
    void column(Section s, int rx, int rz, List<DhApiTerrainDataPoint> out) {
        LodSampler sm = sampler;
        double cx = s.bx() + rx * s.col() + (s.col() >> 1), cz = s.bz() + rz * s.col() + (s.col() >> 1);
        int h = (int) Math.round(s.height(cx, cz));
        Holder<Biome> biome = s.biomeAt(cx, cz);
        IDhApiBiomeWrapper bw = biome(biome);
        LodPalette.Ground g = LodPalette.ground(biome);
        // slope over a column either side (at least 2 blocks)
        double d = Math.max(2, s.col());
        double slope = Math.max(Math.abs(s.height(cx + d, cz) - s.height(cx - d, cz)),
                Math.abs(s.height(cx, cz + d) - s.height(cx, cz - d))) / (2 * d);
        boolean wet = sm.water && h < sm.sea - 1;
        boolean steep = slope > 1.2;
        BlockState top = wet ? g.floor() : steep ? g.steep() : g.top();
        int min = sm.minY, max = sm.maxY;
        int y = min;
        y = put(out, y, Math.max(min, h - 3), STONE, bw, 0);
        y = put(out, y, h, steep ? g.steep() : g.under(), bw, 0);
        // DH stores the incident light on the top face of each span. Air alone won't light
        // the surface. Attenuate skylight by the water depth above the seabed.
        int surfaceSky = wet ? Math.max(0, 15 - (sm.sea - h - 1)) : 15;
        y = put(out, y, h + 1, top, bw, surfaceSky);
        if (wet) {
            boolean ice = g.frozen();
            y = put(out, y, ice ? sm.sea - 1 : sm.sea, WATER, bw, 15);
            if (ice) y = put(out, y, sm.sea, ICE, bw, 15);
        } else if (!steep) {
            LodPalette.Trees t = LodPalette.trees(biome);
            if (t.cover() > 0) y = trees(out, y, h, cx, cz, s.col(), t, bw);
        }
        put(out, y, max, null, bw, 15);
    }

    /**
     * A tree canopy over the ground at {@code h}, if this spot is wooded: small columns group into crowns about 5
     * blocks wide (a trunk at the centre); wide columns are wooded or not by the biome's cover.
     */
    private int trees(List<DhApiTerrainDataPoint> out, int y, int h, double cx, double cz, int col, LodPalette.Trees t,
                      IDhApiBiomeWrapper bw) {
        long real = sampler.planet.column((int) Math.floor(cx), (int) Math.floor(cz));
        cx = net.minecraft.world.level.ChunkPos.getX(real);
        cz = net.minecraft.world.level.ChunkPos.getZ(real);
        long cellX, cellZ;
        boolean trunk;
        if (col < 4) {
            cellX = Math.floorDiv((long) Math.floor(cx), 5);
            cellZ = Math.floorDiv((long) Math.floor(cz), 5);
            trunk = Math.floorMod((long) Math.floor(cx), 5) == 2 && Math.floorMod((long) Math.floor(cz), 5) == 2;
        } else {
            cellX = (long) Math.floor(cx / col);
            cellZ = (long) Math.floor(cz / col);
            trunk = false;
        }
        long r = mix(cellX * 0x9E3779B97F4A7C15L ^ cellZ * 0xC2B2AE3D27D4EB4FL ^ sampler.level.getSeed());
        if ((r >>> 40) * 0x1.0p-24 >= t.cover()) return y;
        int top = h + t.minH() + (int) ((r >>> 8 & 0xFFFF) % (t.maxH() - t.minH() + 1));
        int bottom = Math.max(h + 1, top - t.depth());
        if (trunk) y = put(out, y, bottom, t.log(), bw, 15);
        else y = put(out, y, bottom, null, bw, 15);
        return put(out, y, top, t.leaves(), bw, 15);
    }

    /** Adds [from, to) of {@code state} (null: air), positions relative to the level's bottom; returns {@code to}. */
    private int put(List<DhApiTerrainDataPoint> out, int from, int to, BlockState state, IDhApiBiomeWrapper biome, int sky) {
        to = Math.min(to, sampler.maxY);
        if (to <= from) return from;
        IDhApiBlockStateWrapper b = state == null ? air : blocks.computeIfAbsent(state,
                st -> DhApi.Delayed.wrapperFactory.getBlockStateWrapper(new Object[]{st}, wrapper));
        out.add(DhApiTerrainDataPoint.create((byte) 0, 0, sky, from - sampler.minY, to - sampler.minY, b, biome));
        return to;
    }

    private IDhApiBiomeWrapper biome(Holder<Biome> b) {
        return biomes.computeIfAbsent(b, h -> DhApi.Delayed.wrapperFactory.getBiomeWrapper(new Object[]{h}, wrapper));
    }

    private static long mix(long z) {
        z = (z ^ (z >>> 33)) * 0xFF51AFD7ED558CCDL;
        z = (z ^ (z >>> 33)) * 0xC4CEB9FE1A85EC53L;
        return z ^ (z >>> 33);
    }

    @Override
    public void preGeneratorTaskStart() {}

    @Override
    public void close() {}
}
