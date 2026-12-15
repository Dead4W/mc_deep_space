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

    /** Where the bodies are now: distances, the Moon's phase, the sun's declination (the season) and the spheres of influence. */
    public static List<String> bodies(ServerLevel level) {
        List<String> out = new ArrayList<>();
        double t = Planet.time(), km = 1 / Planet.PER_KM;
        out.add(String.format(java.util.Locale.ROOT, "day %.2f (day time %d)", Planet.days(t), level.getDayTime()));
        org.joml.Vector3d e = Planet.OVERWORLD.center(), m = Planet.MOON.center(), mars = Planet.MARS.center();
        out.add(String.format(java.util.Locale.ROOT, "earth: %.5f AU from the sun; sun declination %.2f°", e.length() / Planet.AU,
                Math.toDegrees(Math.asin(Planet.OVERWORLD.spin().transformTranspose(Sun.dirFrom(e)).y))));
        // phase: lit share of the disc seen from the Earth (the angle sun-Moon-Earth)
        double phase = Sun.dirFrom(m).angle(new org.joml.Vector3d(e).sub(m).normalize());
        out.add(String.format(java.util.Locale.ROOT, "moon: %.0f km from the earth, %.0f%% lit", e.distance(m) * km,
                (1 + Math.cos(phase)) / 2 * 100));
        out.add(String.format(java.util.Locale.ROOT, "mars: %.4f AU from the sun, %.4f AU from the earth", mars.length() / Planet.AU,
                mars.distance(e) / Planet.AU));
        for (Planet p : Planet.ordered())
            out.add(String.format(java.util.Locale.ROOT, "%s: R %.0f blocks (%.1f km), C %d, sphere of influence %.0f blocks",
                    p.name(), p.radius(), p.radius() * km, p.circumference(), p.soi()));
        return out;
    }

    /** The next eclipses (within two years); solar ones with the map point where the shadow's axis touches down. */
    public static List<String> eclipses() {
        List<String> out = new ArrayList<>();
        double now = Planet.time();
        for (Eclipses.Eclipse e : Eclipses.find(now, 730)) {
            String where = e.solar() ? String.format(java.util.Locale.ROOT, ", seen best at overworld x %.0f z %.0f", e.x(), e.z()) : "";
            out.add(String.format(java.util.Locale.ROOT, "%s %s: in %.2f days (day time %d)%s", e.kind(), e.solar() ? "solar" : "lunar",
                    (e.time() - now) / 24000, Math.round(e.time()), where));
        }
        if (out.isEmpty()) out.add("no eclipse within two years");
        return out;
    }

    /**
     * Sets the clock of every level to {@code lead} ticks before the next solar or lunar eclipse (as /time set does);
     * for a solar one says where to stand.
     */
    public static List<String> goToEclipse(ServerLevel level, boolean solar, int lead, boolean zenith,
                                           @org.jetbrains.annotations.Nullable net.minecraft.server.level.ServerPlayer player) {
        List<String> out = new ArrayList<>();
        // the next total one; "zenith": of the total solar ones within ten years, the one with the sun highest
        Eclipses.Eclipse next = null;
        for (Eclipses.Eclipse e : Eclipses.find(Planet.time() + lead, zenith ? 3653 : 1500)) {
            if (e.solar() != solar || !e.total()) continue;
            if (!zenith) {
                next = e;
                break;
            }
            if (next == null || e.sunUp() > next.sunUp()) next = e;
        }
        if (next == null) {
            out.add("no total " + (solar ? "solar" : "lunar") + " eclipse found");
            return out;
        }
        long time = Math.round(next.time()) - lead;
        for (ServerLevel l : level.getServer().getAllLevels()) l.setDayTime(time);
        Planet.serverTime(time);
        out.add(String.format(java.util.Locale.ROOT, "day time set to %d: %s %s eclipse in %d ticks", time, next.kind(),
                solar ? "solar" : "lunar", lead));
        if (solar && player != null) {
            // there, a little above the ground, looking at the sun
            ServerLevel ow = level.getServer().overworld();
            org.joml.Vector3d sun = Sun.local(Planet.OVERWORLD, next.x(), next.z());
            float yaw = (float) Math.toDegrees(Math.atan2(-sun.x, sun.z)), pitch = (float) -Math.toDegrees(Math.asin(sun.y));
            player.teleportTo(ow, next.x(), 260, next.z(), yaw, pitch);
            out.add(String.format(java.util.Locale.ROOT, "you are at x %.0f z %.0f, the sun %.1f° up", next.x(), next.z(),
                    Math.toDegrees(Math.asin(sun.y))));
        } else if (solar) out.add(String.format(java.util.Locale.ROOT, "stand at: /execute in minecraft:overworld run tp @s %.0f 200 %.0f",
                next.x(), next.z()));
        else out.add("the Moon is up wherever it is night on the overworld");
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
