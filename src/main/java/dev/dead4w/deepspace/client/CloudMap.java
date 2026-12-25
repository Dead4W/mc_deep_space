package dev.dead4w.deepspace.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.planet.Planet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import org.lwjgl.opengl.GL11;

import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;

/**
 * Where the clouds are over a planet: one map of cloud cover for its whole sphere, baked once (in the background)
 * into a texture laid out as the planet's map ({@code u = x / C}, {@code v = ½ + z / (C / 2)}: longitude and
 * latitude, see {@link Planet#toSpace}). The same map makes the clouds seen from space ({@code planet_air.fsh}), the
 * flat layer seen from below and the 3D clouds round the camera ({@code clouds.fsh}), so they all agree; shaders
 * add the small detail. The weather of a real planet in broad strokes: a cloudy belt at the equator, clear
 * subtropics (the deserts), the storm tracks of the middle latitudes, and weather systems drifting with the wind.
 *
 * <p>Red: the cover (0 clear, 1 overcast); green: how tall the clouds grow there (towers in the tropics, flat
 * sheets in the storm tracks).
 */
public final class CloudMap {
    private CloudMap() {}

    static final int W = 4096, H = 2048;
    /** The clouds' height over sea level (map blocks), the middle of their layer. */
    public static final double HEIGHT = 3_000;
    /** The layer: cloud bases this far below {@link #HEIGHT}, the tallest tops this far above. */
    public static final double BELOW = 500, ABOVE = 1_200;
    /** The wind: map blocks a tick the clouds drift east. */
    static final double WIND = 0.6;

    private static CompletableFuture<NativeImage> baking;
    private static DynamicTexture texture;

    /** The map's texture, or 0 while it is being baked. */
    public static int id() {
        if (texture != null) return texture.getId();
        if (baking == null) baking = CompletableFuture.supplyAsync(CloudMap::bake);
        if (!baking.isDone()) return 0;
        NativeImage img = baking.join();
        texture = new DynamicTexture(img);
        texture.setFilter(true, false);
        RenderSystem.bindTexture(texture.getId());
        RenderSystem.texParameter(GL11.GL_TEXTURE_2D, org.lwjgl.opengl.GL12.GL_TEXTURE_MAX_LEVEL, 12);
        org.lwjgl.opengl.GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
        RenderSystem.texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR);
        RenderSystem.texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_REPEAT);
        RenderSystem.texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, 0x812F); // GL_CLAMP_TO_EDGE
        DeepSpace.LOG.info("Cloud map baked ({}x{})", W, H);
        return texture.getId();
    }

    // ---- the clouds' shapes ------------------------------------------------------------------------------------------

    /** The shape texture: its size (texels), and the map blocks it spans before it repeats. */
    static final int DW = 1024;
    public static final double PERIOD = 16_384;

    private static CompletableFuture<NativeImage> bakingShapes;
    private static DynamicTexture shapes;

    /**
     * The shapes of the clouds, baked once: a field of cumulus cells (Perlin-Worley noise, as for real-looking
     * clouds: round heaps that gather in clumps and streets, holes between), repeating every {@link #PERIOD} blocks.
     * Red: the field (where it is over the threshold of the cover, a cloud: see {@code clouds.fsh}); green: smaller
     * puffs, for the edges; blue: where clouds tower (a slow field: most stay low heaps, some grow tall). Mipmapped: it is seen from far off too (from space). 0 while it is being baked.
     */
    public static int shapes() {
        if (shapes != null) return shapes.getId();
        if (bakingShapes == null) bakingShapes = CompletableFuture.supplyAsync(CloudMap::bakeShapes);
        if (!bakingShapes.isDone()) return 0;
        shapes = new DynamicTexture(bakingShapes.join());
        shapes.setFilter(true, true);
        RenderSystem.bindTexture(shapes.getId());
        RenderSystem.texParameter(GL11.GL_TEXTURE_2D, org.lwjgl.opengl.GL12.GL_TEXTURE_MAX_LEVEL, 10);
        org.lwjgl.opengl.GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
        RenderSystem.texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR);
        RenderSystem.texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_REPEAT);
        RenderSystem.texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL11.GL_REPEAT);
        return shapes.getId();
    }

    private static NativeImage bakeShapes() {
        long t0 = System.nanoTime();
        float[] field = new float[DW * DW], puffs = new float[DW * DW], towers = new float[DW * DW];
        IntStream.range(0, DW).parallel().forEach(j -> {
            for (int i = 0; i < DW; i++) {
                double u = (i + 0.5) / DW, v = (j + 0.5) / DW;
                // billowy noise (periodic), carved by cells: Worley at 3 sizes
                double perlin = periodicFbm(u, v, 8, 5, 11);
                double w = 0.625 * worley(u, v, 11, 1) + 0.25 * worley(u, v, 23, 2) + 0.125 * worley(u, v, 47, 3);
                field[j * DW + i] = (float) clamp((perlin - (w - 1)) / (1 - (w - 1)) - 0.35);
                puffs[j * DW + i] = (float) (0.6 * worley(u, v, 90, 4) + 0.4 * worley(u, v, 180, 5));
                towers[j * DW + i] = (float) periodicFbm(u, v, 6, 4, 31);
            }
        });
        normalize(field);
        normalize(puffs);
        normalize(towers);
        NativeImage img = new NativeImage(DW, DW, false);
        for (int j = 0; j < DW; j++)
            for (int i = 0; i < DW; i++) {
                int r = (int) (field[j * DW + i] * 255), g = (int) (puffs[j * DW + i] * 255), bl = (int) (towers[j * DW + i] * 255);
                img.setPixelRGBA(i, j, 0xFF000000 | (bl << 16) | (g << 8) | r);
            }
        DeepSpace.LOG.info("Cloud shapes: {} ms", (System.nanoTime() - t0) / 1_000_000);
        return img;
    }

    /** To a spread the shaders' thresholds are made for: mean ½, deviation 0.16. */
    private static void normalize(float[] a) {
        double sum = 0, sq = 0;
        for (float f : a) {
            sum += f;
            sq += f * f;
        }
        double mean = sum / a.length, sd = Math.sqrt(Math.max(1e-9, sq / a.length - mean * mean));
        for (int i = 0; i < a.length; i++) a[i] = (float) clamp(0.5 + (a[i] - mean) / sd * 0.16);
    }

    /** 1 at the points of n × n cells (one each, repeating), down to 0 a cell away. */
    private static double worley(double u, double v, int n, int seed) {
        double x = u * n, y = v * n;
        int cx = (int) Math.floor(x), cy = (int) Math.floor(y);
        double best = 9;
        for (int dy = -1; dy <= 1; dy++)
            for (int dx = -1; dx <= 1; dx++) {
                int gx = cx + dx, gy = cy + dy;
                int wx = Math.floorMod(gx, n), wy = Math.floorMod(gy, n);
                double px = gx + hash(wx, wy, seed), py = gy + hash(wx, wy, seed + 100);
                double d = (px - x) * (px - x) + (py - y) * (py - y);
                if (d < best) best = d;
            }
        return 1 - clamp(Math.sqrt(best));
    }

    /** Value noise fbm repeating over [0, 1)²: lattice n, doubling. */
    private static double periodicFbm(double u, double v, int n, int octaves, int seed) {
        double sum = 0, a = 0.5, norm = 0;
        for (int o = 0; o < octaves; o++) {
            sum += a * periodicNoise(u * n, v * n, n, seed + o);
            norm += a;
            n *= 2;
            a *= 0.5;
        }
        return sum / norm;
    }

    private static double periodicNoise(double x, double y, int n, int seed) {
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y);
        double fx = x - ix, fy = y - iy;
        fx = fx * fx * (3 - 2 * fx);
        fy = fy * fy * (3 - 2 * fy);
        int x0 = Math.floorMod(ix, n), x1 = Math.floorMod(ix + 1, n), y0 = Math.floorMod(iy, n), y1 = Math.floorMod(iy + 1, n);
        return lerp(lerp(hash(x0, y0, seed), hash(x1, y0, seed), fx), lerp(hash(x0, y1, seed), hash(x1, y1, seed), fx), fy);
    }

    /** How far the clouds have drifted (map blocks east) by now. */
    public static double drift(float partialTick) {
        var level = Minecraft.getInstance().level;
        return level == null ? 0 : (level.getGameTime() + partialTick) * WIND;
    }

    private static NativeImage bake() {
        long t0 = System.nanoTime();
        NativeImage img = new NativeImage(W, H, false);
        IntStream.range(0, H).parallel().forEach(j -> {
            double lat = Math.PI / 2 - Math.PI * (j + 0.5) / H, cl = Math.cos(lat), sl = Math.sin(lat);
            for (int i = 0; i < W; i++) {
                double lon = 2 * Math.PI * (i + 0.5) / W;
                double x = cl * Math.cos(lon), y = sl, z = -cl * Math.sin(lon);
                int[] c = cell(x, y, z, lat);
                img.setPixelRGBA(i, j, 0xFF000000 | (c[1] << 8) | c[0]);
            }
        });
        DeepSpace.LOG.info("Cloud map: {} ms", (System.nanoTime() - t0) / 1_000_000);
        return img;
    }

    /** Cover and tallness at a direction on the sphere (0..255 each). */
    private static int[] cell(double x, double y, double z, double lat) {
        // weather systems: big swirls (a warped field), their cloud bands
        double wx = fbm(x * 2.2 + 5.1, y * 2.2, z * 2.2, 4), wy = fbm(x * 2.2, y * 2.2 + 9.7, z * 2.2, 4),
                wz = fbm(x * 2.2, y * 2.2, z * 2.2 + 3.3, 4);
        double f = fbm(x * 5 + wx * 2.2, y * 5 + wy * 2.2, z * 5 + wz * 2.2, 6);
        // the belts by latitude: wet at the equator and in the storm tracks, dry in the subtropics, so-so at the poles
        double a = Math.abs(Math.toDegrees(lat));
        double belt = 0.15 * Math.exp(-a * a / 60) - 0.22 * Math.exp(-(a - 25) * (a - 25) / 70)
                + 0.12 * Math.exp(-(a - 55) * (a - 55) / 120) - 0.04 * Math.exp(-(a - 85) * (a - 85) / 40);
        double cover = clamp((f - 0.5) * 3.0 + 0.40 + belt);
        // tall where it is warm and wet (the tropics), low and flat in the storm tracks and at the poles
        double tall = clamp(0.25 + 0.6 * Math.exp(-a * a / 300) + 0.3 * (fbm(x * 9, y * 9, z * 9, 3) - 0.5));
        return new int[]{(int) (cover * 255), (int) (tall * 255)};
    }

    private static double clamp(double v) {
        return v < 0 ? 0 : v > 1 ? 1 : v;
    }

    // value noise in 3D: the same kind the shaders use for the detail
    private static double fbm(double x, double y, double z, int octaves) {
        double v = 0, a = 0.5, norm = 0;
        for (int i = 0; i < octaves; i++) {
            v += a * noise(x, y, z);
            norm += a;
            x = x * 2.03 + 1.7;
            y = y * 2.03 + 9.2;
            z = z * 2.03 + 3.1;
            a *= 0.5;
        }
        return v / norm;
    }

    private static double noise(double x, double y, double z) {
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y), iz = (int) Math.floor(z);
        double fx = x - ix, fy = y - iy, fz = z - iz;
        fx = fx * fx * (3 - 2 * fx);
        fy = fy * fy * (3 - 2 * fy);
        fz = fz * fz * (3 - 2 * fz);
        double x00 = lerp(hash(ix, iy, iz), hash(ix + 1, iy, iz), fx), x10 = lerp(hash(ix, iy + 1, iz), hash(ix + 1, iy + 1, iz), fx);
        double x01 = lerp(hash(ix, iy, iz + 1), hash(ix + 1, iy, iz + 1), fx), x11 = lerp(hash(ix, iy + 1, iz + 1), hash(ix + 1, iy + 1, iz + 1), fx);
        return lerp(lerp(x00, x10, fy), lerp(x01, x11, fy), fz);
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    private static double hash(int x, int y, int z) {
        long h = x * 0x9E3779B97F4A7C15L ^ y * 0xC2B2AE3D27D4EB4FL ^ z * 0x165667B19E3779F9L;
        h ^= h >>> 31;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 29;
        return (h >>> 11) * 0x1.0p-53;
    }
}
