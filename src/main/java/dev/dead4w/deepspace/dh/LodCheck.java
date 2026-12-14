package dev.dead4w.deepspace.dh;

import dev.dead4w.deepspace.planet.Planet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** {@code /deepspace lod}: how close the LOD ground is to the real one, and how fast it is made (no DH needed). */
public final class LodCheck {
    private LodCheck() {}

    /**
     * Compares {@link LodSampler#height} with the ground of chunks already generated within {@code radius} chunks
     * (heightmap OCEAN_FLOOR: the top block that blocks motion), every 4th block; then times sections. With
     * {@code load}, chunks are loaded (and generated where missing): use within an area already generated.
     */
    public static List<String> run(ServerLevel level, ChunkPos at, int radius, boolean load) {
        List<String> out = new ArrayList<>();
        Planet p = Planet.of(level.dimension());
        if (p == null) {
            out.add(level.dimension().location() + " is not a planet");
            return out;
        }
        LodSampler s = new LodSampler(level, p);
        List<Integer> err = new ArrayList<>();
        List<String> worst = new ArrayList<>();
        long t0 = System.nanoTime();
        int samples = 0;
        for (int cx = at.x - radius; cx <= at.x + radius; cx++)
            for (int cz = at.z - radius; cz <= at.z + radius; cz++) {
                var c = level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, load);
                if (!(c instanceof LevelChunk chunk)) continue;
                for (int i = 0; i < 16; i += 4)
                    for (int j = 0; j < 16; j += 4) {
                        int x = cx * 16 + i, z = cz * 16 + j;
                        int real = ground(chunk, x, chunk.getHeight(Heightmap.Types.OCEAN_FLOOR, i, j), z);
                        int lod = s.height(x, z);
                        err.add(lod - real);
                        if (Math.abs(lod - real) > 10 && worst.size() < 6)
                            worst.add(x + " " + z + ": lod " + lod + ", real " + real + " ("
                                    + net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(chunk.getBlockState(new net.minecraft.core.BlockPos(x, real, z)).getBlock())
                                    + ") " + s.biome(x, real, z).unwrapKey().map(k -> k.location().getPath()).orElse("?"));
                        samples++;
                    }
            }
        long t1 = System.nanoTime();
        if (err.isEmpty()) out.add("no generated chunks within " + radius);
        else {
            int[] e = err.stream().mapToInt(Integer::intValue).toArray();
            int[] a = Arrays.stream(e).map(Math::abs).sorted().toArray();
            double mean = Arrays.stream(e).average().orElse(0);
            long within2 = Arrays.stream(a).filter(v -> v <= 2).count();
            out.add(String.format(Locale.ROOT, "%d columns: |error| median %d, p90 %d, max %d; within ±2: %.1f%%; mean signed %+.2f; %.1f µs a column",
                    e.length, a[a.length / 2], a[a.length * 9 / 10], a[a.length - 1], 100.0 * within2 / e.length, mean,
                    (t1 - t0) / 1000.0 / samples));
        }
        out.addAll(worst);
        // whole sections, as DH asks for them (64×64 columns)
        for (int detail : new int[]{0, 2, 4, 6, 8}) {
            int col = 1 << detail;
            long a = System.nanoTime();
            int n = 4;
            for (int k = 0; k < n; k++)
                PlanetLodGenerator.section(s, at.x * 16 + k * 64 * col, at.z * 16, 64, col);
            out.add(String.format(Locale.ROOT, "section detail %d (%d blocks): %.1f ms", detail, 64 * col,
                    (System.nanoTime() - a) / 1e6 / n));
        }
        long made = PlanetLodGenerator.SECTIONS.get();
        if (made > 0) out.add(String.format(Locale.ROOT, "DH asked for %d sections so far, %.1f ms each", made,
                PlanetLodGenerator.NANOS.get() / 1e6 / made));
        return out;
    }

    /** The ground under (x, top, z): down through trees (logs, leaves, Dynamic Trees' branches) and plants. */
    static int ground(LevelChunk chunk, int x, int top, int z) {
        var pos = new net.minecraft.core.BlockPos.MutableBlockPos(x, top, z);
        while (pos.getY() > chunk.getMinBuildHeight()) {
            var st = chunk.getBlockState(pos);
            var id = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(st.getBlock());
            boolean tree = st.is(net.minecraft.tags.BlockTags.LOGS) || st.is(net.minecraft.tags.BlockTags.LEAVES)
                    || id.getNamespace().equals("dynamictrees") || st.isAir() || !st.getFluidState().isEmpty()
                    || st.is(net.minecraft.tags.BlockTags.REPLACEABLE_BY_TREES) || st.is(net.minecraft.world.level.block.Blocks.SNOW);
            if (!tree) break;
            pos.move(0, -1, 0);
        }
        return pos.getY();
    }
}
