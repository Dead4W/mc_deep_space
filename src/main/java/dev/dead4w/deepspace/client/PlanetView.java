package dev.dead4w.deepspace.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.mojang.blaze3d.shaders.FogShape;
import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.network.PlanetRequestPayload;
import dev.dead4w.deepspace.network.PlanetTilePayload;
import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.PlanetTiles;
import dev.dead4w.deepspace.planet.Transfer;
import dev.dead4w.deepspace.planet.Sun;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import net.minecraft.util.Mth;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.*;
import org.lwjgl.opengl.GL11;

import java.io.IOException;
import java.lang.Math;
import java.util.*;

/**
 * Planets from afar (PLAN.md 6.3, S5): one mesh of the globe from the server's height/biome tiles
 * ({@link PlanetTiles}), drawn right after the sky with its own depth range. On the planet it is the curved
 * ground past the render distance (the real chunks are drawn over it); in space, the globe. Both views use the
 * same mesh and the same frame at the point under the viewer, so they match where one world hands over to the other.
 * <p>
 * Three levels of detail around the point under the viewer, as a quadtree, out to {@link #RING}: 8 blocks out to
 * 7.5 km, 32 out to 30 km, 128 out to 120 km, the globe (1024) everywhere; each
 * finer level only below {@link #ALT}. Until a globe tile comes, a plain placeholder (sea blue, or the planet's
 * grey) stands in. A finer tile is drawn as soon as
 * it is here and its mesh is built; the coarser tile under it then leaves out just that part (it is meshed in parts
 * the size of the finer tiles, {@link #parts}). Every mesh hangs a skirt down from its edges, so the steps where
 * two levels meet show no gaps. A finer level overlaps the coarser one: over the outer ~70% of its ring it morphs
 * into it (height, colour and light), so where it ends it is already the coarser surface. Colours are smoothed over
 * the neighbours (the tiles carry a shared apron), so scattered biome samples blend instead of making a speckle.
 * <p>
 * On a planet with Distant Horizons drawing, DH's far terrain (ours: {@code dh.PlanetLodGenerator}) is the ground:
 * the planet you stand on is not drawn from this mesh at all, only the other bodies in its sky.
 */
@EventBusSubscriber(modid = DeepSpace.MOD_ID, value = Dist.CLIENT)
public final class PlanetView {
    private PlanetView() {}

    /** Per level: how far around the point under the viewer it is drawn, and above what height it is not used. */
    static final double[] RING = {Double.MAX_VALUE, 120_000, 30_000, 7_500};
    /** Above these heights a level of detail is not used. */
    static final double[] ALT = {Double.MAX_VALUE, 400_000, 100_000, 20_000};
    /** Up to this height (× DH's distance) DH's whole circle of ground is drawn: the mesh leaves it a hole. */
    static final double DH_HIGH = 0.6;
    static final int LEVELS = PlanetTiles.SPACING.length;

    private static ShaderInstance shader;
    /**
     * Position, colour, UV0 (step to the coarser surface, its colour), UV1/UV2 (the coarser surface's normal: x y, z,
     * as shorts of ±32767) and the normal.
     */
    static final VertexFormat FORMAT = DefaultVertexFormat.NEW_ENTITY;

    private static final class ClientTile {
        final Planet planet;
        final int level, tx, tz;
        PlanetTiles.Tile data;
        VertexBuffer vb;
        /** The same mesh in K×K parts, each the size of one finer tile (only once a finer tile covers some of it). */
        VertexBuffer[] parts;
        long used;
        /** When the mesh was built: a new tile fades in from the coarser surface. */
        long born;

        void close() {
            if (vb != null) vb.close();
            vb = null;
            if (parts != null) for (VertexBuffer b : parts) b.close();
            parts = null;
        }

        ClientTile(Planet planet, int level, int tx, int tz) {
            this.planet = planet;
            this.level = level;
            this.tx = tx;
            this.tz = tz;
        }
    }

    // (fastutil's: a Long's own hash of these keys is much the same for whole rows of tiles, thousands looked up a frame)
    private static final Map<ResourceKey<Level>, Long2ObjectOpenHashMap<ClientTile>> TILES = new HashMap<>();
    /** Tile → when it was asked for (asked again if nothing came in a while). */
    private static final Map<ResourceKey<Level>, Long2LongOpenHashMap> ASKED = new HashMap<>();
    private static final ByteBufferBuilder BYTES = new ByteBufferBuilder(1 << 20);

    static long key(int level, int tx, int tz) {
        return ((long) level << 48) | ((tx & 0xFFFFFFL) << 24) | (tz & 0xFFFFFFL);
    }

    // ---- setup ---------------------------------------------------------------------------------------------------

    public static void shaders(RegisterShadersEvent e) {
        try {
            e.registerShader(new ShaderInstance(e.getResourceProvider(), DeepSpace.id("planet"),
                    FORMAT), s -> shader = s);
            e.registerShader(new ShaderInstance(e.getResourceProvider(), DeepSpace.id("planet_air"),
                    DefaultVertexFormat.POSITION), s -> airShader = s);
            e.registerShader(new ShaderInstance(e.getResourceProvider(), DeepSpace.id("skylight"),
                    DefaultVertexFormat.POSITION), s -> PlanetSkyRenderer.skyShader = s);
            e.registerShader(new ShaderInstance(e.getResourceProvider(), DeepSpace.id("stars"),
                    DefaultVertexFormat.POSITION_COLOR), s -> PlanetSkyRenderer.starShader = s);
        } catch (IOException ex) {
            throw new RuntimeException(ex);
        }
    }

    public static void receive(PlanetTilePayload p) {
        ResourceKey<Level> dim = ResourceKey.create(Registries.DIMENSION, p.dim());
        Planet planet = Planet.of(dim);
        if (planet == null) return;
        int tx = PlanetTiles.wrapTx(planet, p.level(), p.tx());
        Map<Long, ClientTile> here = TILES.computeIfAbsent(dim, d -> new Long2ObjectOpenHashMap<>());
        ClientTile t = here.computeIfAbsent(key(p.level(), tx, p.tz()), k -> new ClientTile(planet, p.level(), tx, p.tz()));
        t.data = PlanetTiles.Tile.unpack(p.data());
        t.close();
        t.used = System.currentTimeMillis();
        GRIDS.remove(t);
        // A polar row's filter extends across longitude tile boundaries.
        if (polarTile(t)) {
            for (int dx : new int[]{-1, 1}) {
                ClientTile adjacent = TILES.get(dim).get(key(0, PlanetTiles.wrapTx(planet, 0, tx + dx), t.tz));
                if (adjacent != null) {
                    adjacent.close();
                    GRIDS.remove(adjacent);
                }
            }
        }
        // finer tiles under it morph into it: their meshes are stale
        if (p.level() + 1 < LEVELS) {
            int k = parts(p.level());
            Map<Long, ClientTile> m = TILES.get(dim);
            for (int j = 0; j < k; j++)
                for (int i = 0; i < k; i++) {
                    ClientTile c = m.get(key(p.level() + 1, PlanetTiles.wrapTx(planet, p.level() + 1, tx * k + i), p.tz() * k + j));
                    if (c != null) {
                        c.close();
                        GRIDS.remove(c);
                    }
                }
        }
    }

    /** A tile from the client's cache, or null if it has not come. */
    static PlanetTiles.Tile tile(Planet p, int level, int tx, int tz) {
        Map<Long, ClientTile> m = TILES.get(p.dimension());
        ClientTile t = m == null ? null : m.get(key(level, tx, tz));
        return t == null ? null : t.data;
    }

    /** Asks the server for the tiles of a planet's whole globe that are not here (each again after 20 s); how many are here. */
    static int askGlobe(Planet p) {
        var have = TILES.computeIfAbsent(p.dimension(), d -> new Long2ObjectOpenHashMap<>());
        var asked = ASKED.computeIfAbsent(p.dimension(), d -> new Long2LongOpenHashMap());
        int n =PlanetTiles.tilesAround(p, 0), here = 0;
        long now = System.currentTimeMillis();
        List<int[]> ask = new ArrayList<>();
        for (int tz = -n / 4; tz < n / 4; tz++)
            for (int tx = -n / 2; tx < n / 2; tx++) {
                long k = key(0, tx, tz);
                ClientTile t = have.get(k);
                if (t != null && t.data != null) {
                    here++;
                    continue;
                }
                if (now - asked.get(k) > 20_000) { // 0, long ago, if never asked for
                    asked.put(k, now);
                    ask.add(new int[]{0, tx, tz});
                }
            }
        if (!ask.isEmpty() && Minecraft.getInstance().getConnection() != null)
            PacketDistributor.sendToServer(new PlanetRequestPayload(p.dimension().location(), ask));
        return here;
    }

    @SubscribeEvent
    static void loggedOut(ClientPlayerNetworkEvent.LoggingOut e) {
        SeamHorizon.clear();
        RenderSystem.recordRenderCall(() -> {
            for (var m : TILES.values()) for (ClientTile t : m.values()) t.close();
            TILES.clear();
            for (VertexBuffer vb : BASES.values()) vb.close();
            BASES.clear();
            ASKED.clear();
            PATCHES.clear();
        });
    }

    // ---- what the viewer sees ------------------------------------------------------------------------------------

    /**
     * The viewer relative to a planet: position in space, the map point under it, height above its sea level, the
     * frame at that point, and whether the viewer stands in this planet's own dimension.
     */
    record View(Planet planet, boolean onPlanet, Vector3d space, double x, double z, double alt, Matrix3d frame) {
        /** {@link HighView#flat}: 1 the ground is drawn as the map, 0 as the globe. */
        double flat() {
            return onPlanet ? HighView.flat(planet, alt + planet.seaLevel()) : 0;
        }
    }

    /** Where the camera is in space, and the space directions of the viewer's world axes (columns). */
    record Eye(Vector3d space, Matrix3d world, @org.jetbrains.annotations.Nullable Planet home) {}

    static Eye eye(ClientLevel level, Vec3 cam) {
        Planet home = Planet.of(level.dimension());
        if (home == null) return new Eye(dev.dead4w.deepspace.planet.Space.toGlobal(level.dimension(), cam.x, cam.y, cam.z), new Matrix3d(), null);
        return new Eye(home.toSpace(cam.x, cam.y, cam.z), SkyEase.frame(level, home, cam), home);
    }

    static View view(Planet p, Eye eye, Vec3 cam) {
        boolean on = p == eye.home();
        double x, z;
        if (on) {
            x = p.wrapX(cam.x);
            z = cam.z;
        } else {
            Vector3d m = p.fromSpace(eye.space());
            x = m.x;
            z = m.z;
        }
        double alt = p.mapY(eye.space().distance(p.center())) - p.seaLevel(); // in map blocks
        return new View(p, on, eye.space(), x, z, alt, p.frame(x, z));
    }

    static View view(Planet p, boolean onPlanet, Vec3 cam) {
        ClientLevel level = Minecraft.getInstance().level;
        return view(p, eye(level, cam), cam);
    }

    /** Planets to draw from this level: on a planet or in space, all of them (the others are in its sky). */
    static List<Planet> planets(ClientLevel level) {
        if (Planet.of(level.dimension()) != null || dev.dead4w.deepspace.planet.Space.is(level.dimension())) return List.copyOf(Planet.all());
        return List.of();
    }

    // ---- tiles wanted ------------------------------------------------------------------------------------------

    /** Which tiles ({@link #around}): their bounds, and the quarter of a tile the viewer is over (their order). */
    private record Patch(int x0, int x1, int z0, int z1, long qx, long qz, List<int[]> tiles) {}

    private record PatchOf(Planet planet, int level, double r, int image) {}

    /** Hundreds of tiles, sorted: kept until the viewer has moved a quarter of a tile (render thread). */
    private static final Map<PatchOf, Patch> PATCHES = new HashMap<>();

    /**
     * Tiles of a level within {@code r} blocks (on the map, x widened for latitude on the globe) of the point under
     * the viewer, also over a pole while the map is drawn. Not to be changed: the list is kept.
     */
    static List<int[]> around(View v, int level, double r) {
        Planet p = v.planet;
        List<int[]> here = around(v, level, r, 0);
        if (v.flat() <= 0 || Math.abs(v.z) + r <= p.quarterC()) return here;
        List<int[]> all = new ArrayList<>(here);
        for (int n = -1; n <= 1; n += 2) all.addAll(around(v, level, r, n));
        return all;
    }

    /**
     * The ground goes on over the poles, so on the flat map there are more images of the map north and south of it:
     * image {@code n} is {@code n} map heights away, every odd one mirrored in z and half the way round the planet.
     * (The real map is turned in narrow strips there, {@link Planet#STRIP}: near a pole that is nearly the same ground.)
     */
    private static List<int[]> around(View v, int level, double r, int n) {
        Planet p = v.planet;
        double size = PlanetTiles.N * PlanetTiles.spacing(p, level);
        double sizeZ = PlanetTiles.N * PlanetTiles.spacingZ(p, level);
        double vx = n == 0 ? v.x : p.wrapX(v.x + p.halfC()), vz = n == 0 ? v.z : (double) n * p.mapHeight() - v.z;
        double cos = Math.max(0.3, Math.cos(p.latitude(v.z))), flat = v.flat();
        double rx = Math.min(r * (flat + (1 - flat) / cos), p.halfC());
        int x0 = (int) Math.floor((vx - rx) / size), x1 = (int) Math.floor((vx + rx) / size);
        int columns = PlanetTiles.tilesAround(p, level);
        x1 = Math.min(x1, x0 + columns - 1);
        int pole = columns / 4;
        int z0 = Math.max(-pole, (int) Math.floor((vz - r) / sizeZ));
        int z1 = Math.min(pole - 1, (int) Math.floor((vz + r) / sizeZ));
        long qx = (long) Math.floor(vx / size * 4), qz = (long) Math.floor(vz / sizeZ * 4);
        var of = new PatchOf(p, level, r, n);
        Patch kept = PATCHES.get(of);
        if (kept != null && kept.x0 == x0 && kept.x1 == x1 && kept.z0 == z0 && kept.z1 == z1 && kept.qx == qx && kept.qz == qz)
            return kept.tiles;
        List<int[]> out = new ArrayList<>();
        for (int tz = z0; tz <= z1; tz++)
            for (int tx = x0; tx <= x1; tx++) out.add(new int[]{level, PlanetTiles.wrapTx(p, level, tx), tz});
        // nearest first
        out.sort(Comparator.comparingDouble(t -> {
            double dx = (t[1] + 0.5) * size - vx, dz = (t[2] + 0.5) * sizeZ - vz;
            dx = p.wrapX(dx);
            return dx * dx + dz * dz;
        }));
        PATCHES.put(of, new Patch(x0, x1, z0, z1, qx, qz, out));
        return out;
    }

    private static double ring(Planet p, int level) {
        // Limit the number of fine tiles when the planet is smaller than the original rings.
        double step = Math.min(PlanetTiles.spacing(p, level), PlanetTiles.spacingZ(p, level));
        return Math.min(RING[level], PlanetTiles.N * step * 15);
    }

    /** Near the poles of the globe the rings would need every longitude: finer levels only as far as the map is drawn. */
    private static double fine(View v) {
        return Math.abs(v.planet.latitude(v.z)) > Math.toRadians(70) ? v.flat() : 1;
    }

    static boolean useLevel(View v, int level) {
        return fine(v) > 0 && v.alt < ALT[level] * ring(v.planet, level) / RING[level];
    }

    /** The images of the map ({@link #around}) the viewer can see: the first and the last. */
    private static int[] images(View v) {
        if (v.flat() <= 0) return new int[]{0, 0};
        Planet p = v.planet;
        double r = p.mapRadius(), h = p.mapHeight();
        // to the horizon and the mountains behind it, and some more: the ground moves while it turns into the globe
        double reach = 1.5 * r * (Math.acos(r / (r + Math.max(0, v.alt))) + Math.acos(r / (r + 400)));
        return new int[]{(int) Math.min(0, Math.floor((v.z - reach) / h + 0.5)), (int) Math.max(0, Math.floor((v.z + reach) / h + 0.5))};
    }

    /** Where a tile's samples are on image {@code n} of the map, from the viewer ({@code planet.vsh}: Tile). */
    private static void tile(View v, ClientTile ct, int n) {
        Planet p = v.planet;
        int cells = PlanetTiles.N, a = PlanetTiles.APRON;
        double s = PlanetTiles.spacing(p, ct.level), sz = PlanetTiles.spacingZ(p, ct.level);
        boolean mirrored = (n & 1) != 0;
        double x = p.wrapX((ct.tx + 0.5) * cells * s + (mirrored ? p.halfC() : 0) - v.x) - (cells / 2.0 + a) * s;
        double z = (double) (ct.tz * cells - a) * sz;
        if (mirrored) {
            z = -z;
            sz = -sz;
        }
        z += (double) n * p.mapHeight() - v.z;
        double k = Planet.SIZE; // map blocks → the mesh's
        shader.safeGetUniform("Tile").set((float) (x * k), (float) (z * k), (float) (s * k), (float) (sz * k));
        // images over the poles slide under the map itself on the way to the globe, where they are the same ground
        shader.safeGetUniform("Sink").set((float) (Math.min(Math.abs(n), 3) * Math.min(600, p.mapRadius() * 0.01) * k));
    }

    /** Asks the server for missing tiles; true when every tile of the list is here and has a mesh. */
    static boolean want(View v, List<int[]> tiles, List<int[]> ask, long now) {
        var have = TILES.computeIfAbsent(v.planet.dimension(), d -> new Long2ObjectOpenHashMap<>());
        var asked = ASKED.computeIfAbsent(v.planet.dimension(), d -> new Long2LongOpenHashMap());
        boolean all = true;
        for (int[] t : tiles) {
            long k = key(t[0], t[1], t[2]);
            ClientTile ct = have.get(k);
            if (ct != null && ct.data != null) {
                ct.used = now;
                if (ct.vb == null) all = false;
                continue;
            }
            all = false;
            if (now - asked.get(k) > 20_000) { // 0, long ago, if never asked for
                asked.put(k, now);
                ask.add(t);
            }
        }
        return all;
    }

    /**
     * How far around the camera the real chunks are here (blocks): the planet mesh is left out only inside that, so
     * where chunks have not come yet (flying fast, a new world) the mesh shows instead of the void.
     */
    static double loadedRadius(ClientLevel level, Vec3 cam, int renderDistance) {
        int cx = Mth.floor(cam.x) >> 4, cz = Mth.floor(cam.z) >> 4;
        var chunks = level.getChunkSource();
        int r = 0;
        outer:
        for (int d = 1; d < renderDistance; d++) {
            for (int a = 0; a < 16; a++) {
                double ang = a * Math.PI / 8;
                int x = cx + (int) Math.round(Math.cos(ang) * d), z = cz + (int) Math.round(Math.sin(ang) * d);
                if (!chunks.hasChunk(x, z)) break outer;
            }
            r = d;
        }
        return Math.max(0, r * 16 - 24);
    }

    // ---- drawing -----------------------------------------------------------------------------------------------

    /** Tile meshes built this frame, and the most per frame (each a few ms). */
    private static int built;
    static final int BUILDS = 8;
    /** How far a mesh's skirt hangs down, per level (past the largest step between two levels' heights there). */
    static final float[] SKIRT = {2500, 600, 200, 80};

    /** Finer tiles per coarser tile side, from this level to the next. */
    static int parts(int level) {
        return PlanetTiles.SPACING[level] / PlanetTiles.SPACING[level + 1];
    }

    @SubscribeEvent
    static void render(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY || shader == null) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) return;
        List<Planet> planets = planets(level);
        if (planets.isEmpty()) return;
        Camera camera = e.getCamera();
        Vec3 cam = camera.getPosition();
        Eye eye = eye(level, cam);
        long now = System.currentTimeMillis();
        built = 0;
        boolean surface = eye.home() != null && !Planet.isOrbit(level.dimension());
        // (chunks farther below the camera than the render distance are not drawn: no hole for them)
        int chunks = mc.options.getEffectiveRenderDistance();
        double hole = surface && cam.y - eye.home().seaLevel() < chunks * 16 ? loadedRadius(level, cam, chunks) : 0;

        // one depth range for all planets, so the ground hides a moon under the horizon
        double near = Double.MAX_VALUE, far = 0;
        List<View> views = new ArrayList<>();
        for (Planet p : planets) {
            View v = view(p, eye, cam);
            // the ground is Distant Horizons' here, as far as it draws; high up the horizon is farther than that,
            // and the mesh goes on round it (drawn outside DH's circle)
            if (surface && v.onPlanet && DhCurvature.rendering() && !SeamHorizon.waiting(p, cam)
                    && HighView.handover(cam.y) == 0) { // from there on the mesh lies under all of it
                double dh = DhCurvature.radius();
                if (Math.sqrt(2 * p.mapRadius() * Math.max(0, v.alt)) < dh) continue;
                // DH keeps its LODs by their distance from the camera, height included: from some thousands of blocks
                // up its ground thins out and goes (the far side of the planet would show through the hole). There
                // the mesh draws the ground; what DH still draws goes over it.
                if (v.alt < DH_HIGH * dh) hole = Math.max(hole, dh * 0.95);
            }
            double d = v.space.distance(p.center()), r = p.radius();
            if (!v.onPlanet && r < d * TINY) continue; // a point of light at most: PlanetSkyRenderer
            views.add(v);
            double horizon = d > r ? Math.sqrt(d * d - r * r) : 0;
            // as drawn: the planet underfoot in map blocks (shrunk, see draw), the others in space blocks
            far = Math.max(far, v.onPlanet ? horizon / Planet.SIZE + 60_000 : d + r);
            // (the air's shell stands above the ground: nearer, see air())
            double above = v.alt - 600 - (p.air() > 0 ? CloudMap.HEIGHT : 0);
            near = Math.min(near, Math.max(4, v.onPlanet ? Math.max(mc.options.getEffectiveRenderDistance() * 8, above * 0.5)
                    : above * 0.5 * Planet.SIZE));
        }
        Matrix4f proj = withDepth(e.getProjectionMatrix(), (float) near, (float) far);
        // planets seen through air fade into the sky by day, like the Moon in a blue sky
        float haze = eye.home() == null ? 0 : (float) (PlanetSky.skyLeft(level)
                * Mth.clamp(Sun.local(eye.home(), cam.x, cam.z).y * 3 + 0.4, 0, 1));

        for (View v : views) {
            Planet p = v.planet;
            List<int[]> ask = new ArrayList<>();
            // the whole globe
            List<int[]> globe = new ArrayList<>();
            int n = PlanetTiles.tilesAround(p, 0);
            for (int tz = -n / 4; tz < n / 4; tz++) for (int tx = -n / 2; tx < n / 2; tx++) globe.add(new int[]{0, tx, tz});
            want(v, globe, ask, now);
            // Build the globe before detail rings can consume the frame budget. Until its
            // tiles arrive, a single low-poly sphere covers the gaps, including the limb.
            var mine = TILES.computeIfAbsent(p.dimension(), d -> new Long2ObjectOpenHashMap<>());
            boolean incomplete = false;
            for (int[] t : globe) {
                long k = key(0, t[1], t[2]);
                ClientTile base = mine.computeIfAbsent(k, ignored -> new ClientTile(p, 0, t[1], t[2]));
                if (base.data != null && base.vb == null && built < BUILDS) {
                    build(base);
                    built++;
                }
                incomplete |= base.vb == null;
            }
            // finer tiles to draw: those here and meshed, nearest first; each only over a drawn tile of the level above
            List<LongSet> drawn = new ArrayList<>();
            drawn.add(LongSets.EMPTY_SET);
            for (int lvl = 1; lvl < LEVELS; lvl++) drawn.add(new LongOpenHashSet());
            for (int lvl = 1; lvl < LEVELS; lvl++) {
                if (!useLevel(v, lvl)) break;
                double r = ring(p, lvl);
                want(v, around(v, lvl, r + PlanetTiles.N * PlanetTiles.spacing(p, lvl)), ask, now);
                int k = parts(lvl - 1);
                for (int[] t : around(v, lvl, r)) {
                    ClientTile ct = mine.get(key(lvl, t[1], t[2]));
                    if (ct == null || ct.data == null) continue;
                    if (lvl > 1 && !drawn.get(lvl - 1).contains(key(lvl - 1, PlanetTiles.wrapTx(p, lvl - 1, Math.floorDiv(t[1], k)),
                            Math.floorDiv(t[2], k)))) continue;
                    if (ct.vb == null) {
                        if (built >= BUILDS) continue;
                        build(ct);
                        built++;
                    }
                    ct.used = now;
                    drawn.get(lvl).add(key(lvl, t[1], t[2]));
                }
            }
            if (!ask.isEmpty()) {
                // the asked-for tiles stay asked: the server answers in time
                for (int i = 0; i < ask.size(); i += 256)
                    PacketDistributor.sendToServer(new PlanetRequestPayload(p.dimension().location(),
                            new ArrayList<>(ask.subList(i, Math.min(ask.size(), i + 256)))));
            }
            draw(e, v, eye, proj, v.onPlanet ? 0 : haze, v.onPlanet ? hole : 0, drawn, incomplete);
        }
        if (views.stream().anyMatch(v -> v.onPlanet && Clouds.amount(v.planet) > 0))
            Clouds.capturePlanetDepth(proj, e.getModelViewMatrix());
        // the real world is drawn over the planets: forget their depth
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        if (now % 1000 < 20) evict(now);
    }

    private static void draw(RenderLevelStageEvent e, View v, Eye eye, Matrix4f proj, float haze,
                             double hole, List<LongSet> drawn, boolean incomplete) {
        Planet p = v.planet;
        Map<Long, ClientTile> tiles = TILES.get(p.dimension());
        if (tiles == null) return;
        // mesh (the body, from the centre) -> space (turned as now) -> map directions at the point under the viewer,
        // from the camera
        Matrix3d spin = p.spin();
        Matrix3d ft = new Matrix3d(v.frame).transpose();
        Vector3d t = new Vector3d(p.center()).sub(v.space);
        ft.transform(t);
        Matrix4f planetMat = new Matrix4f().set3x3(f(new Matrix3d(ft).mul(spin))).setTranslation((float) t.x, (float) t.y, (float) t.z);
        // the sun as seen by the mesh: in body directions
        Vector3d sun = spin.transformTranspose(Sun.dirFrom(p.center()));
        // ... then to the viewer's world axes: Wᵀ · frame (identity for the planet one stands on)
        Matrix4f mv = new Matrix4f(e.getModelViewMatrix());
        if (!v.onPlanet) mv.mul(new Matrix4f().set3x3(f(new Matrix3d(eye.world()).transpose().mul(v.frame))));
        // the planet one stands on is its map, SIZE times smaller than its globe in space: shrink the mesh about the
        // camera (angles kept: the horizon and what it hides stay), so it meets the chunks and DH's ground
        else mv.scale((float) (1 / Planet.SIZE));

        double orbit = orbitalBlend(v);
        float[] fog = fog(Minecraft.getInstance().level, v);
        // Fade fog density as well, keeping the ground clear at the crossing.
        fog[1] = (float) (1 / ((1 - orbit) / fog[1] + orbit / 2e9));
        fog = new float[]{fog[0] * (float) Planet.SIZE, fog[1] * (float) Planet.SIZE}; // map blocks → the mesh's
        float oldStart = RenderSystem.getShaderFogStart(), oldEnd = RenderSystem.getShaderFogEnd();
        FogShape oldShape = RenderSystem.getShaderFogShape();
        RenderSystem.setShaderFogStart(fog[0]);
        RenderSystem.setShaderFogEnd(fog[1]);
        RenderSystem.setShaderFogShape(FogShape.CYLINDER);

        shader.safeGetUniform("PlanetMat").set(planetMat);
        shader.safeGetUniform("SunDir").set((float) sun.x, (float) sun.y, (float) sun.z);
        shader.safeGetUniform("Ambient").set((float) (0.22 - 0.16 * orbit));
        shader.safeGetUniform("Haze").set(haze);
        // eclipses: the Moon in the Overworld's shadow, the Moon's shadow on the Overworld
        Planet occ = occluder(p);
        Vector3d oc = occ == null ? new Vector3d() : spin.transformTranspose(occ.center().sub(p.center()));
        shader.safeGetUniform("Occluder").set((float) oc.x, (float) oc.y, (float) oc.z, occ == null ? 0f : (float) occ.radius());
        shader.safeGetUniform("SunRadius").set((float) Sun.angularRadius(p.center()));
        shader.safeGetUniform("ShadowGlow").set(occ != null && occ.air() > 0 ? 1f : 0f);
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
        RenderSystem.disableCull();
        // on the planet the real chunks are drawn inside the render distance: leave that hole
        shader.safeGetUniform("Rings").set((float) (hole * Planet.SIZE), 1e9f); // map blocks → the mesh's
        long now = System.currentTimeMillis();
        int[] images = images(v);
        if (incomplete) {
            shader.safeGetUniform("Flat").set(0f); // a plain sphere either way
            shader.safeGetUniform("Morph").set(1e9f, 2e9f, 0f);
            VertexBuffer base = BASES.computeIfAbsent(p, PlanetView::baseSphere);
            base.bind();
            base.drawWithShader(mv, proj, shader);
        }
        shader.safeGetUniform("Flat").set((float) v.flat());
        for (ClientTile ct : tiles.values()) {
            if (ct.vb == null || (ct.level > 0 && !drawn.get(ct.level).contains(key(ct.level, ct.tx, ct.tz)))) continue;
            // parts of it under finer tiles that are drawn
            boolean[] covered = null;
            if (ct.level < LEVELS - 1 && !drawn.get(ct.level + 1).isEmpty()) {
                int k = parts(ct.level);
                for (int pj = 0; pj < k; pj++)
                    for (int pi = 0; pi < k; pi++)
                        if (drawn.get(ct.level + 1).contains(key(ct.level + 1,
                                PlanetTiles.wrapTx(p, ct.level + 1, ct.tx * k + pi), ct.tz * k + pj))) {
                            if (covered == null) covered = new boolean[k * k];
                            covered[pj * k + pi] = true;
                        }
            }
            morph(v, ct, now);
            if (covered != null && ct.parts == null) buildParts(ct); // cheap next to a whole tile, and needed now (else a hole)
            for (int n = images[0]; n <= images[1]; n++) {
                tile(v, ct, n);
                if (covered == null) {
                    ct.vb.bind();
                    ct.vb.drawWithShader(mv, proj, shader);
                    continue;
                }
                for (int i = 0; i < ct.parts.length; i++) {
                    if (covered[i]) continue;
                    ct.parts[i].bind();
                    ct.parts[i].drawWithShader(mv, proj, shader);
                }
            }
        }
        VertexBuffer.unbind();
        air(v, planetMat, mv, proj, spin, sun);
        RenderSystem.enableCull();
        RenderSystem.setShaderFogStart(oldStart);
        RenderSystem.setShaderFogEnd(oldEnd);
        RenderSystem.setShaderFogShape(oldShape);
    }

    // ---- air -----------------------------------------------------------------------------------------------------

    private static ShaderInstance airShader;
    private static VertexBuffer shell;
    /** The shell's radius over the ground's: at the clouds' height ({@link CloudMap#HEIGHT}), the air's glow too. */
    static double shell(Planet p) {
        return 1 + CloudMap.HEIGHT / p.mapRadius();
    }

    /**
     * A planet with air, seen from outside its air: a shell over the ground with its clouds and the blue of its sky,
     * glowing at the rim ({@code planet_air.fsh}). Clouds and colour per planet: the Overworld's white clouds and
     * blue air, Mars' thin pinkish haze.
     */
    private static void air(View v, Matrix4f planetMat, Matrix4f mv, Matrix4f proj, Matrix3d spin, Vector3d sun) {
        Planet p = v.planet;
        if (p.air() <= 0 || airShader == null) return;
        double ground = p.radius(), top = ground * shell(p);
        Vector3d cam = spin.transformTranspose(new Vector3d(v.space).sub(p.center()));
        if (cam.length() < top * 1.002) return; // inside the air: its sky is the sky renderer's
        if (shell == null) shell = sphere(96, 48);
        airShader.safeGetUniform("PlanetMat").set(planetMat);
        airShader.safeGetUniform("SunDir").set((float) sun.x, (float) sun.y, (float) sun.z);
        airShader.safeGetUniform("CamBody").set((float) cam.x, (float) cam.y, (float) cam.z);
        airShader.safeGetUniform("Ground").set((float) ground);
        airShader.safeGetUniform("Shell").set((float) top);
        boolean earth = p.water();
        airShader.safeGetUniform("AirColor").set(earth ? 0.30f : 0.85f, earth ? 0.55f : 0.60f, earth ? 1.0f : 0.50f);
        airShader.safeGetUniform("AirDensity").set((float) Math.min(1, 0.25 + 0.75 * p.air()));
        // the clouds from the cloud map; over the planet one stands on they are Clouds' (3D near, a layer far)
        int map = CloudMap.id();
        airShader.setSampler("Coverage", map);
        airShader.safeGetUniform("Clouds").set(v.onPlanet || map == 0 ? 0f : Clouds.amount(p));
        float partial = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
        airShader.safeGetUniform("Drift").set((float) (CloudMap.drift(partial) / p.circumference() % 1.0));
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(false);
        shell.bind();
        shell.drawWithShader(mv, proj, airShader);
        VertexBuffer.unbind();
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
    }

    private static final Map<Planet, VertexBuffer> BASES = new HashMap<>();

    /** A closed surface below the lowest terrain, using the same depth and lighting as the tiles. */
    private static VertexBuffer baseSphere(Planet p) {
        int color = p.water() ? 0xFF173968 : p == Planet.MARS ? 0xFFAC6041 : 0xFF888888;
        float radius = (float) p.spaceRadius(p.seaLevel() - 384);
        BufferBuilder bb = new BufferBuilder(BYTES, VertexFormat.Mode.QUADS, FORMAT);
        int lon = 128, lat = 64;
        for (int j = 0; j < lat; j++)
            for (int i = 0; i < lon; i++)
                for (int k = 0; k < 4; k++) {
                    Vector3f n = dir(i + (k == 1 || k == 2 ? 1 : 0), j + k / 2, lon, lat);
                    bb.addVertex(n.x * radius, n.y * radius, n.z * radius).setColor(color)
                            .setUv(0, 0).setUv1(0, 0).setUv2(0, 0).setNormal(n.x, n.y, n.z);
                }
        return upload(bb.buildOrThrow());
    }

    /** A unit sphere of triangles. */
    private static VertexBuffer sphere(int lon, int lat) {
        BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION);
        for (int j = 0; j < lat; j++)
            for (int i = 0; i < lon; i++) {
                Vector3f a = dir(i, j, lon, lat), b = dir(i + 1, j, lon, lat), c = dir(i + 1, j + 1, lon, lat), d = dir(i, j + 1, lon, lat);
                bb.addVertex(a.x, a.y, a.z);
                bb.addVertex(b.x, b.y, b.z);
                bb.addVertex(c.x, c.y, c.z);
                bb.addVertex(a.x, a.y, a.z);
                bb.addVertex(c.x, c.y, c.z);
                bb.addVertex(d.x, d.y, d.z);
            }
        VertexBuffer vb = new VertexBuffer(VertexBuffer.Usage.STATIC);
        vb.bind();
        vb.upload(bb.buildOrThrow());
        VertexBuffer.unbind();
        return vb;
    }

    private static Vector3f dir(int i, int j, int lon, int lat) {
        double a = 2 * Math.PI * i / lon, b = Math.PI * j / lat - Math.PI / 2;
        return new Vector3f((float) (Math.cos(b) * Math.cos(a)), (float) Math.sin(b), (float) (-Math.cos(b) * Math.sin(a)));
    }

    /** The body that can cast a shadow on this one: the largest seen from it of its parent and its moons. */
    static @org.jetbrains.annotations.Nullable Planet occluder(Planet p) {
        List<Planet> near = new ArrayList<>(Planet.children(p));
        if (p.parent() != null) near.add(p.parent());
        Planet best = null;
        double size = 0;
        Vector3d c = p.center();
        for (Planet q : near) {
            double k = q.radius() / q.center().distance(c);
            if (k > size) {
                size = k;
                best = q;
            }
        }
        return best;
    }

    /** How long a new tile takes to grow out of the coarser surface (ms). */
    static final float FADE_IN = 1200;

    /**
     * A finer level morphs into the coarser one (shape and colour) towards the edge of its ring, so no edge shows;
     * climbing towards the height where the level is dropped, the ring shrinks to nothing first. A tile just come
     * grows out of the coarser surface.
     */
    private static void morph(View v, ClientTile ct, long now) {
        if (ct.level == 0) {
            shader.safeGetUniform("Morph").set(1e9f, 2e9f, 0f);
            return;
        }
        double climb = Mth.clamp(2 * (1 - v.alt / (ALT[ct.level] * ring(ct.planet, ct.level) / RING[ct.level])), 0, 1) * fine(v);
        float end = (float) (ring(ct.planet, ct.level) * climb * Planet.SIZE), start = end * 0.3f; // the ring is in map blocks, the mesh in space
        float young = 1 - Mth.clamp((now - ct.born) / FADE_IN, 0, 1);
        shader.safeGetUniform("Morph").set(start, Math.max(end, start + 1), young * young * (3 - 2 * young));
    }

    /** A planet smaller than this (radius / distance, ≈ 0.06°) is not drawn as a globe. */
    static final double TINY = 0.001;

    /** The clock planets turn by: the drawn frame's day time. */
    @SubscribeEvent
    static void clock(net.neoforged.neoforge.client.event.RenderFrameEvent.Pre e) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != null) {
            float rate = level.getDayTimePerTick();
            Planet.clientTime(level.getDayTime() + e.getPartialTick().getGameTimeDeltaPartialTick(false)
                    * (rate < 0 ? 1f : rate));
        }
    }

    @SubscribeEvent
    static void clockTick(net.neoforged.neoforge.client.event.ClientTickEvent.Pre e) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != null) Planet.clientTime(level.getDayTime());
    }

    static Matrix3f f(Matrix3d m) {
        return new Matrix3f((float) m.m00, (float) m.m01, (float) m.m02, (float) m.m10, (float) m.m11, (float) m.m12,
                (float) m.m20, (float) m.m21, (float) m.m22);
    }

    /**
     * The game's projection (with view bobbing) but another depth range. The projection is perspective · bobbing
     * (B, affine: its last row is 0 0 0 1); its w row is −B₂, so the z row of the new perspective, c·B₂ + d·B₃, is
     * −c·(w row) + (0, 0, 0, d). Built so, not by scaling the old z row: that cancels numbers ~10⁸ in float and
     * loses a far body (the Moon at ~10⁷ blocks) to the clip planes.
     */
    static Matrix4f withDepth(Matrix4f proj, float n1, float f1) {
        double c = ((double) f1 + n1) / ((double) n1 - f1), d = 2.0 * f1 * n1 / ((double) n1 - f1);
        Matrix4f m = new Matrix4f(proj);
        // JOML mCR: column C, row R; row 2 is z, row 3 is w
        m.m02((float) (-c * proj.m03()));
        m.m12((float) (-c * proj.m13()));
        m.m22((float) (-c * proj.m23()));
        m.m32((float) (-c * proj.m33() + d));
        return m;
    }

    // ---- mesh ----------------------------------------------------------------------------------------------------

    /** Positions (from the planet's centre), colours and normals of a tile's samples, apron included. */
    private record Grid(float[] pos, int[] col, float[] nrm, float[] dh, int[] ccol, float[] cnrm) {}

    /** Grids of recent tiles: a finer tile's mesh needs its coarser tile's (a few dozen kB each). */
    private static final Map<ClientTile, Grid> GRIDS = new java.util.LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<ClientTile, Grid> e) {
            return size() > 256;
        }
    };

    private static Grid gridOf(ClientTile ct) {
        Grid g = GRIDS.get(ct);
        if (g == null) GRIDS.put(ct, g = grid(ct));
        return g;
    }

    /**
     * For each sample of a finer tile: where the coarser tile's mesh is at the same spot (the radial step to it) and
     * its colour and normal there, interpolated over the very triangles that mesh is drawn with. Morphing into them, a finer
     * tile meets the coarser one around it without a seam. Nothing to morph into while the coarser tile has not come.
     */
    private static void coarse(ClientTile ct, float[] pos, int[] col, float[] nrm, float[] dh, int[] ccol, float[] cnrm) {
        System.arraycopy(col, 0, ccol, 0, col.length);
        System.arraycopy(nrm, 0, cnrm, 0, nrm.length);
        if (ct.level == 0) return;
        Planet p = ct.planet;
        int k = parts(ct.level - 1), ptx = Math.floorDiv(ct.tx, k), ptz = Math.floorDiv(ct.tz, k);
        Map<Long, ClientTile> m = TILES.get(p.dimension());
        ClientTile parent = m == null ? null : m.get(key(ct.level - 1, PlanetTiles.wrapTx(p, ct.level - 1, ptx), ptz));
        if (parent == null || parent.data == null) return;
        Grid pg = gridOf(parent);
        int n = PlanetTiles.N, w = PlanetTiles.W, a = PlanetTiles.APRON;
        for (int j = 0; j < w; j++)
            for (int i = 0; i < w; i++) {
                int idx = j * w + i;
                // in the coarser tile's samples
                double fx = (double) (ct.tx * n + i - a) / k - (double) ptx * n + a;
                double fz = (double) (ct.tz * n + j - a) / k - (double) ptz * n + a;
                int i0 = Mth.clamp((int) Math.floor(fx), 0, w - 2), j0 = Mth.clamp((int) Math.floor(fz), 0, w - 2);
                float u = (float) Mth.clamp(fx - i0, 0, 1), v = (float) Mth.clamp(fz - j0, 0, 1);
                int p00 = j0 * w + i0, p10 = p00 + 1, p01 = p00 + w, p11 = p01 + 1;
                // the strip's triangles: (i,j) (i,j+1) (i+1,j) and (i,j+1) (i+1,j) (i+1,j+1)
                int o, b, c;
                float wb, wc;
                if (u + v <= 1) { o = p00; b = p10; c = p01; wb = u; wc = v; }
                else { o = p11; b = p01; c = p10; wb = 1 - u; wc = 1 - v; }
                float wo = 1 - wb - wc;
                float cx = 0, cy = 0, cz = 0, r = 0, gr = 0, bl = 0, nx = 0, ny = 0, nz = 0;
                int[] at = {o, b, c};
                float[] wt = {wo, wb, wc};
                for (int q = 0; q < 3; q++) {
                    cx += pg.pos[at[q] * 3] * wt[q];
                    cy += pg.pos[at[q] * 3 + 1] * wt[q];
                    cz += pg.pos[at[q] * 3 + 2] * wt[q];
                    int cc = pg.col[at[q]];
                    r += (cc >> 16 & 255) * wt[q];
                    gr += (cc >> 8 & 255) * wt[q];
                    bl += (cc & 255) * wt[q];
                    nx += pg.nrm[at[q] * 3] * wt[q];
                    ny += pg.nrm[at[q] * 3 + 1] * wt[q];
                    nz += pg.nrm[at[q] * 3 + 2] * wt[q];
                }
                float x = pos[idx * 3], y = pos[idx * 3 + 1], z = pos[idx * 3 + 2];
                dh[idx] = (float) (Math.sqrt(cx * cx + cy * cy + cz * cz) - Math.sqrt(x * x + y * y + z * z));
                ccol[idx] = 0xFF000000 | Math.round(r) << 16 | Math.round(gr) << 8 | Math.round(bl);
                float nl = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
                if (nl > 1e-6f) {
                    cnrm[idx * 3] = nx / nl;
                    cnrm[idx * 3 + 1] = ny / nl;
                    cnrm[idx * 3 + 2] = nz / nl;
                }
            }
    }

    private static boolean polarTile(ClientTile t) {
        return t.level == 0 && (polarRadius(t, 0) > 0 || polarRadius(t, PlanetTiles.W - 1) > 0);
    }

    // Near a pole the globe grid is a fan. Its first Earth row has samples
    // 6 blocks apart along the parallel but 1024 apart along the meridian.
    // Filter over half a meridian step, capped to one neighboring tile.
    private static int polarRadius(ClientTile ct, int row) {
        int samples = PlanetTiles.N * PlanetTiles.tilesAround(ct.planet, 0);
        double lat = (ct.tz * PlanetTiles.N + row - PlanetTiles.APRON) * (2 * Math.PI / samples);
        double scale = Math.abs(Math.cos(lat));
        return scale >= 0.25 ? 0 : Math.min(PlanetTiles.N - PlanetTiles.APRON, (int) (0.5 / scale));
    }

    private static void filterPolarRows(ClientTile ct, float[] pos, int[] col) {
        Planet p = ct.planet;
        int n = PlanetTiles.N, w = PlanetTiles.W, a = PlanetTiles.APRON;
        double step = PlanetTiles.spacing(p, 0), stepZ = PlanetTiles.spacingZ(p, 0);
        int sea = p.water() ? p.seaLevel() : Integer.MIN_VALUE;
        var biomes = Minecraft.getInstance().level.registryAccess().registryOrThrow(Registries.BIOME);
        var west = tile(p, 0, PlanetTiles.wrapTx(p, 0, ct.tx - 1), ct.tz);
        var east = tile(p, 0, PlanetTiles.wrapTx(p, 0, ct.tx + 1), ct.tz);
        int[] heights = new int[w + 2 * n], colors = new int[w + 2 * n];
        for (int j = 0; j < w; j++) {
            int radius = polarRadius(ct, j);
            if (radius == 0) continue;
            double z = (ct.tz * n + j - a) * stepZ;
            for (int i = -radius; i < w + radius; i++) {
                var data = i < a ? west : i >= n + a ? east : ct.data;
                int local = i < a ? i + n : i >= n + a ? i - n : i;
                if (data == null) {
                    data = ct.data;
                    local = Math.clamp(i, 0, w - 1);
                }
                int k = j * w + local;
                int h = data.height()[k];
                Biome b = biomes.byId(data.biome()[k]);
                heights[n + i] = Math.max(sea, h);
                double x = p.wrapX((ct.tx * n + i - a) * step);
                colors[n + i] = PlanetColors.of(b, b == null ? null : biomes.getKey(b), h, sea, x, z);
            }
            // Average visible surface heights and colors together, including shorelines.
            for (int i = 0; i < w; i++) {
                int r = 0, g = 0, b = 0, h = 0;
                for (int d = -radius; d <= radius; d++) {
                    int weight = radius + 1 - Math.abs(d);
                    int k = n + i + d, rgb = colors[k];
                    r += weight * (rgb >> 16 & 255);
                    g += weight * (rgb >> 8 & 255);
                    b += weight * (rgb & 255);
                    h += weight * heights[k];
                }
                int total = (radius + 1) * (radius + 1), idx = j * w + i;
                col[idx] = 0xFF000000 | r / total << 16 | g / total << 8 | b / total;
                Vector3d v = p.body((ct.tx * n + i - a) * step, h / (double) total, z);
                pos[idx * 3] = (float) v.x;
                pos[idx * 3 + 1] = (float) v.y;
                pos[idx * 3 + 2] = (float) v.z;
            }
        }
    }

    /** Distance of a sample from the planet's centre, map blocks. */
    private static double height(float[] pos, int idx) {
        double x = pos[idx * 3], y = pos[idx * 3 + 1], z = pos[idx * 3 + 2];
        return Math.sqrt(x * x + y * y + z * z) / Planet.SIZE;
    }

    private static Grid grid(ClientTile ct) {
        Planet p = ct.planet;
        int n = PlanetTiles.N, w = PlanetTiles.W, a = PlanetTiles.APRON;
        double s = PlanetTiles.spacing(p, ct.level), sz = PlanetTiles.spacingZ(p, ct.level);
        var biomes = Minecraft.getInstance().level.registryAccess().registryOrThrow(Registries.BIOME);
        float[] pos = new float[w * w * 3];
        int[] col = new int[w * w];
        Vector3d c = new Vector3d(p.center());
        int sea = p.water() ? p.seaLevel() : Integer.MIN_VALUE;
        for (int j = 0; j < w; j++)
            for (int i = 0; i < w; i++) {
                int idx = j * w + i;
                double x = (double) (ct.tx * n + i - a) * s, z = (double) (ct.tz * n + j - a) * sz;
                int h = ct.data == null ? (p.water() ? p.seaLevel() - 20 : p.seaLevel()) : ct.data.height()[idx];
                Vector3d v = p.body(x, p.water() ? Math.max(h, p.seaLevel()) : h, z); // the body: it turns when drawn
                pos[idx * 3] = (float) v.x;
                pos[idx * 3 + 1] = (float) v.y;
                pos[idx * 3 + 2] = (float) v.z;
                if (ct.data == null) { // placeholder until the tile comes
                    col[idx] = p.water() ? 0xFF2A5CA8 : 0xFF8A8A8A;
                    continue;
                }
                Biome b = biomes.byId(ct.data.biome()[idx]);
                col[idx] = PlanetColors.of(b, b == null ? null : biomes.getKey(b), h, sea, x, z);
            }
        // blend scattered biome samples with their neighbours (twice 3×3: the apron is two samples wide); the
        // shoreline stays sharp: water and land are blended only among themselves
        boolean[] wet = new boolean[w * w];
        for (int i = 0; i < w * w; i++) wet[i] = ct.data == null ? p.water() : ct.data.height()[i] < sea;
        for (int pass = 0; pass < a; pass++) {
            int[] out = col.clone();
            for (int j = 1; j < w - 1; j++)
                for (int i = 1; i < w - 1; i++) {
                    int idx = j * w + i, r = 0, g = 0, bl = 0, cnt = 0;
                    for (int dj = -1; dj <= 1; dj++)
                        for (int di = -1; di <= 1; di++) {
                            int o = idx + dj * w + di;
                            if (wet[o] != wet[idx]) continue;
                            int q = col[o], wt = di == 0 && dj == 0 ? 4 : di == 0 || dj == 0 ? 2 : 1;
                            r += (q >> 16 & 255) * wt;
                            g += (q >> 8 & 255) * wt;
                            bl += (q & 255) * wt;
                            cnt += wt;
                        }
                    out[idx] = 0xFF000000 | r / cnt << 16 | g / cnt << 8 | bl / cnt;
                }
            col = out;
        }
        if (ct.data != null && polarTile(ct)) filterPolarRows(ct, pos, col);
        float[] nrm = new float[w * w * 3];
        for (int j = 0; j < w; j++)
            for (int i = 0; i < w; i++) {
                int idx = j * w + i;
                int l = j * w + Math.max(i - 1, 0), r = j * w + Math.min(i + 1, w - 1);
                int u = Math.max(j - 1, 0) * w + i, dn = Math.min(j + 1, w - 1) * w + i;
                // the slopes the ground has on the map: on the globe it is squeezed together, near a pole to nothing
                double east = (height(pos, r) - height(pos, l)) / ((r - l) * s);
                double south = (height(pos, dn) - height(pos, u)) / ((dn - u) / w * sz);
                Vector3d m = p.bodyFrame((ct.tx * n + i - a) * s, (ct.tz * n + j - a) * sz)
                        .transform(new Vector3d(-east, 1, -south)).normalize();
                nrm[idx * 3] = (float) m.x;
                nrm[idx * 3 + 1] = (float) m.y;
                nrm[idx * 3 + 2] = (float) m.z;
            }
        float[] dh = new float[w * w];
        int[] ccol = new int[w * w];
        float[] cnrm = new float[w * w * 3];
        coarse(ct, pos, col, nrm, dh, ccol, cnrm);
        return new Grid(pos, col, nrm, dh, ccol, cnrm);
    }

    private static void build(ClientTile ct) {
        ct.vb = upload(mesh(gridOf(ct), ct.level, 0, 0, PlanetTiles.N));
        ct.born = System.currentTimeMillis();
    }

    private static void buildParts(ClientTile ct) {
        Grid g = gridOf(ct);
        int k = parts(ct.level), c = PlanetTiles.N / k;
        ct.parts = new VertexBuffer[k * k];
        for (int pj = 0; pj < k; pj++)
            for (int pi = 0; pi < k; pi++) ct.parts[pj * k + pi] = upload(mesh(g, ct.level, pi * c, pj * c, c));
    }

    private static VertexBuffer upload(MeshData mesh) {
        VertexBuffer vb = new VertexBuffer(VertexBuffer.Usage.STATIC);
        vb.bind();
        if (mesh != null) vb.upload(mesh);
        VertexBuffer.unbind();
        return vb;
    }

    /**
     * One triangle strip: the cells [i0, i0+c) × [j0, j0+c) of the tile, then a skirt down from each edge
     * (degenerate triangles join the pieces).
     */
    private static MeshData mesh(Grid g, int level, int i0, int j0, int c) {
        int w = PlanetTiles.W, a = PlanetTiles.APRON;
        BufferBuilder bb = new BufferBuilder(BYTES, VertexFormat.Mode.TRIANGLE_STRIP, FORMAT);
        Strip st = new Strip(bb, g, SKIRT[level]);
        for (int j = 0; j < c; j++) {
            int row = (j0 + j + a) * w + i0 + a, next = row + w;
            st.join(row, false);
            for (int i = 0; i <= c; i++) {
                st.v(row + i, false);
                st.v(next + i, false);
            }
            st.end();
        }
        // skirts, going round the edge
        int tl = (j0 + a) * w + i0 + a, tr = tl + c, bl = tl + c * w, br = bl + c;
        int[][] edges = {{tl, tr, 1}, {tr, br, w}, {br, bl, -1}, {bl, tl, -w}};
        for (int[] e : edges) {
            st.join(e[0], false);
            for (int idx = e[0]; ; idx += e[2]) {
                st.v(idx, false);
                st.v(idx, true);
                if (idx == e[1]) break;
            }
            st.end();
        }
        return bb.build();
    }

    /** Writes a triangle strip of pieces joined by degenerate triangles. */
    private static final class Strip {
        final BufferBuilder bb;
        final Grid g;
        final float skirt;
        boolean started;
        int lastIdx;
        boolean lastDown;

        Strip(BufferBuilder bb, Grid g, float skirt) {
            this.bb = bb;
            this.g = g;
            this.skirt = skirt;
        }

        /** Before a new piece: repeat the last vertex and the piece's first one. */
        void join(int idx, boolean down) {
            if (!started) return;
            v(lastIdx, lastDown);
            v(idx, down);
        }

        void v(int idx, boolean down) {
            float x = g.pos[idx * 3], y = g.pos[idx * 3 + 1], z = g.pos[idx * 3 + 2];
            if (down) {
                float l = (float) Math.sqrt(x * x + y * y + z * z), f = (l - skirt) / l;
                x *= f;
                y *= f;
                z *= f;
            }
            // UV0: the step along the radius to the coarser level's surface here, and its colour (24 bits: exact
            // in a float), UV1/UV2 its normal; the shader morphs into them towards the ring's edge
            bb.addVertex(x, y, z).setColor(g.col[idx]).setUv(g.dh[idx], g.ccol[idx] & 0xFFFFFF)
                    .setUv1(Math.round(g.cnrm[idx * 3] * 32767), Math.round(g.cnrm[idx * 3 + 1] * 32767))
                    .setUv2(Math.round(g.cnrm[idx * 3 + 2] * 32767), idx) // and which sample it is: its place on the map
                    .setNormal(g.nrm[idx * 3], g.nrm[idx * 3 + 1], g.nrm[idx * 3 + 2]);
            lastIdx = idx;
            lastDown = down;
        }

        void end() {
            started = true;
        }
    }

    private static void evict(long now) {
        for (var m : TILES.values())
            m.values().removeIf(t -> {
                if (t.level == 0 || now - t.used < 60_000) return false;
                t.close();
                GRIDS.remove(t);
                return true;
            });
        for (var m : ASKED.values()) m.values().removeIf(when -> now - when > 60_000);
    }

    // ---- haze ----------------------------------------------------------------------------------------------------

    // Reach space lighting by the lower arrival height so neither direction of transfer changes it.
    private static double orbitalBlend(View v) {
        if (!v.onPlanet) return 1;
        double arrival = v.planet.spaceY() * Planet.ENTRY_DOWN - v.planet.seaLevel();
        double t = Math.clamp((v.alt / arrival - 0.25) / 0.75, 0.0, 1.0);
        return t * t * (3 - 2 * t);
    }

    /** Fog start/end for terrain and the far planet: thinner air, farther haze; none in space. */
    public static float[] fog(Level level, View v) {
        if (!v.onPlanet) return new float[]{1e7f, 2e7f};
        double air = dev.dead4w.deepspace.planet.Air.thinning(v.planet, v.alt + v.planet.seaLevel()) * v.planet.air();
        return new float[]{0, (float) Math.min(2e6, 16_000 / Math.max(air, 0.008))};
    }

    /** The same for the camera now ({@link PlanetSky} feeds it to vanilla terrain fog). */
    public static float[] fogHere() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return null;
        Planet p = Planet.of(mc.level.dimension());
        if (p == null) return dev.dead4w.deepspace.planet.Space.is(mc.level.dimension()) ? new float[]{1e7f, 2e7f} : null;
        Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
        return fog(mc.level, view(p, eye(mc.level, cam), cam));
    }
}
