package dev.dead4w.deepspace.planet;

import net.minecraft.core.QuartPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.List;

/** {@code /se planet seam}: terrain heights straight from the generator (no chunks) on both sides of the seams. */
public final class PlanetDebug {
    private PlanetDebug() {}

    static int height(ServerLevel level, int x, int z) {
        var src = level.getChunkSource();
        return src.getGenerator().getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, src.randomState());
    }

    static String biome(ServerLevel level, int x, int y, int z) {
        var src = level.getChunkSource();
        return src.getGenerator().getBiomeSource()
                .getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z), src.randomState().sampler())
                .unwrapKey().map(k -> k.location().getPath()).orElse("?");
    }

    private static String row(ServerLevel level, int x0, int z0, int dx, int dz, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(height(level, x0 + i * dx, z0 + i * dz)).append(i == n / 2 - 1 ? " | " : " ");
        return sb.toString().trim();
    }

    public static List<String> seam(ServerLevel level) {
        Planet p = Planet.of(level.dimension());
        List<String> out = new ArrayList<>();
        if (p == null) {
            out.add("not a planet: " + level.dimension().location());
            return out;
        }
        int h = p.halfC(), q = p.quarterC();
        out.add("planet C=" + p.circumference() + " R=" + Math.round(p.radius()));
        for (int z : new int[]{0, 1000, -60000}) {
            // the same columns, read as the end of the map and as the start (x - C): must be equal
            out.add("x seam z=" + z + ": " + row(level, h - 8, z, 2, 0, 8) + "  =  " + row(level, -h - 8, z, 2, 0, 8)
                    + "  biome " + biome(level, h - 1, 64, z) + "/" + biome(level, -h, 64, z));
        }
        for (int x : new int[]{0, 50000}) {
            // walking north over the pole: z from -q+8 to -q-8 at x, then the same ground from the other side
            out.add("north pole x=" + x + ": " + row(level, x, -q + 8, 0, -2, 8)
                    + "  =  " + row(level, x + h, -q - 8, 0, 2, 8));
        }
        out.add("equator x=0..: " + row(level, 0, 0, 16, 0, 12) + "  biome " + biome(level, 0, 64, 0));
        return out;
    }

    /** Air by height (ours and Sable's) and gravity in space by distance. */
    public static List<String> air(ServerLevel level) {
        List<String> out = new ArrayList<>();
        Planet p = Planet.OVERWORLD;
        ServerLevel ow = level.getServer().overworld();
        StringBuilder sb = new StringBuilder("air y:");
        for (int y : new int[]{0, 63, 200, 400, 600, 900, 1100, 1199, 1250}) {
            double sable = net.neoforged.fml.ModList.get().isLoaded("sable")
                    ? dev.ryanhcode.sable.physics.config.dimension_physics.DimensionPhysicsData.getAirPressure(ow, new org.joml.Vector3d(0, y, 0)) : -1;
            sb.append(String.format(java.util.Locale.ROOT, " %d=%.2f/%.2f", y, Air.density(ow, y), sable));
        }
        out.add(sb.toString());
        sb = new StringBuilder("space g by altitude:");
        for (double alt : new double[]{1200, 5000, 20000, 50000, 100000, 150000}) {
            var g = SpaceGravity.at(p.toSpace(0, alt + p.seaLevel(), 0), new org.joml.Vector3d());
            sb.append(String.format(java.util.Locale.ROOT, " %.0f=%.2f", alt, g.length()));
        }
        sb.append(String.format(java.util.Locale.ROOT, "; pull ends at altitude %.0f", SpaceGravity.reach(p) - p.radius()));
        out.add(sb.toString());
        return out;
    }

    /** ASCII height map around (x, z): w × h samples {@code step} apart; darker = lower; min/max shown. */
    public static List<String> map(ServerLevel level, int x0, int z0, int step, int w, int h) {
        String ramp = " .:-=+*#%@";
        int[][] v = new int[h][w];
        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        for (int j = 0; j < h; j++)
            for (int i = 0; i < w; i++) {
                v[j][i] = height(level, x0 + (i - w / 2) * step, z0 + (j - h / 2) * step);
                lo = Math.min(lo, v[j][i]);
                hi = Math.max(hi, v[j][i]);
            }
        List<String> out = new ArrayList<>();
        out.add("height " + lo + ".." + hi + ", step " + step);
        for (int[] row : v) {
            StringBuilder sb = new StringBuilder();
            for (int a : row) sb.append(ramp.charAt(hi == lo ? 0 : (a - lo) * (ramp.length() - 1) / (hi - lo)));
            out.add(sb.toString());
        }
        return out;
    }

    /** The local sun along the equator and up to the pole: height, sky darkness, sky light at the surface. */
    public static List<String> sun(ServerLevel level) {
        List<String> out = new ArrayList<>();
        Planet p = Planet.of(level.dimension());
        if (p == null) {
            out.add("not a planet");
            return out;
        }
        out.add("day time " + level.getDayTime() + ", vanilla sky darken " + level.getSkyDarken());
        int c = p.circumference();
        for (double[] at : new double[][]{{0, 0}, {c / 8.0, 0}, {c / 4.0, 0}, {c / 2.0 - 1, 0}, {-c / 4.0, 0}, {0, -c / 5.0}}) {
            int x = (int) at[0], z = (int) at[1];
            int y = height(level, x, z) + 1;
            var pos = new net.minecraft.core.BlockPos(x, y, z);
            String light = level.hasChunkAt(pos) ? String.valueOf(level.getMaxLocalRawBrightness(pos)) : "-";
            out.add(String.format("x %d z %d: sun %.2f darken %d day %s light %s", x, z, Sun.height(level, x, z),
                    Sun.skyDarken(level, x, z), Sun.isDay(level, x, z), light));
        }
        return out;
    }
}
