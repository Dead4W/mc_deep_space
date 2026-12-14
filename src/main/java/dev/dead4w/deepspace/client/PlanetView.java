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
 * Three levels of detail around the point under the viewer, as a quadtree: fine (32 blocks) tiles out to
 * {@link #RING}: 16 blocks out to 1.5 km, 64 out to 6 km, 256 out to 24 km, the globe (1024) everywhere; each
 * finer level only below {@link #ALT}. Until a globe tile comes, a plain placeholder (sea blue, or the planet's
 * grey) stands in. A finer tile is drawn as soon as
 * it is here and its mesh is built; the coarser tile under it then leaves out just that part (it is meshed in parts
 * the size of the finer tiles, {@link #parts}). Every mesh hangs a skirt down from its edges, so the steps where
 * two levels meet show no gaps. Colours are smoothed over the neighbours (the tiles carry a shared apron), so
 * scattered biome samples blend instead of making a speckle.
 * <p>
 * On a planet with Distant Horizons drawing, DH's far terrain (ours: {@code dh.PlanetLodGenerator}) is the ground
 * out to DH's range; there only the globe and the 256-block level are kept, as the backdrop past that range.
 */
@EventBusSubscriber(modid = DeepSpace.MOD_ID, value = Dist.CLIENT)
public final class PlanetView {
    private PlanetView() {}

    /** Per level: how far around the point under the viewer it is drawn, and above what height it is not used. */
    static final double[] RING = {Double.MAX_VALUE, 24_000, 6_000, 1_500};
    /** On a planet with Distant Horizons drawing, the levels from this one down are left to DH. */
    static final int DH_COARSEST = 2;
    /** Above these heights a level of detail is not used. */
    static final double[] ALT = {Double.MAX_VALUE, 80_000, 20_000, 4_000};
    static final int LEVELS = PlanetTiles.SPACING.length;

    private static ShaderInstance shader;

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

    private static final Map<ResourceKey<Level>, Map<Long, ClientTile>> TILES = new HashMap<>();
    /** Tile → when it was asked for (asked again if nothing came in a while). */
    private static final Map<ResourceKey<Level>, Map<Long, Long>> ASKED = new HashMap<>();
    private static final ByteBufferBuilder BYTES = new ByteBufferBuilder(1 << 20);

    static long key(int level, int tx, int tz) {
        return ((long) level << 48) | ((tx & 0xFFFFFFL) << 24) | (tz & 0xFFFFFFL);
    }

    // ---- setup ---------------------------------------------------------------------------------------------------

    public static void shaders(RegisterShadersEvent e) {
        try {
            e.registerShader(new ShaderInstance(e.getResourceProvider(), DeepSpace.id("planet"),
                    DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL), s -> shader = s);
        } catch (IOException ex) {
            throw new RuntimeException(ex);
        }
    }

    public static void receive(PlanetTilePayload p) {
        ResourceKey<Level> dim = ResourceKey.create(Registries.DIMENSION, p.dim());
        Planet planet = Planet.of(dim);
        if (planet == null) return;
        int tx = PlanetTiles.wrapTx(planet, p.level(), p.tx());
        ClientTile t = TILES.computeIfAbsent(dim, d -> new HashMap<>())
                .computeIfAbsent(key(p.level(), tx, p.tz()), k -> new ClientTile(planet, p.level(), tx, p.tz()));
        t.data = PlanetTiles.Tile.unpack(p.data());
        t.close();
        t.used = System.currentTimeMillis();
        GRIDS.remove(t);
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
        Map<Long, ClientTile> have = TILES.computeIfAbsent(p.dimension(), d -> new HashMap<>());
        Map<Long, Long> asked = ASKED.computeIfAbsent(p.dimension(), d -> new HashMap<>());
        int n = PlanetTiles.tilesAround(p, 0), here = 0;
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
                Long when = asked.get(k);
                if (when == null || now - when > 20_000) {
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
        RenderSystem.recordRenderCall(() -> {
            for (var m : TILES.values()) for (ClientTile t : m.values()) t.close();
            TILES.clear();
            ASKED.clear();
        });
    }

    // ---- what the viewer sees ------------------------------------------------------------------------------------

    /**
     * The viewer relative to a planet: position in space, the map point under it, height above its sea level, the
     * frame at that point, and whether the viewer stands in this planet's own dimension.
     */
    record View(Planet planet, boolean onPlanet, Vector3d space, double x, double z, double alt, Matrix3d frame) {}

    /** Where the camera is in space, and the space directions of the viewer's world axes (columns). */
    record Eye(Vector3d space, Matrix3d world, @org.jetbrains.annotations.Nullable Planet home) {}

    static Eye eye(ClientLevel level, Vec3 cam) {
        Planet home = Planet.of(level.dimension());
        if (home == null) return new Eye(dev.dead4w.deepspace.planet.Space.toGlobal(level.dimension(), cam.x, cam.y, cam.z), new Matrix3d(), null);
        return new Eye(home.toSpace(cam.x, cam.y, cam.z), home.frame(cam.x, cam.z), home);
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
        double alt = eye.space().distance(p.center()) - p.radius();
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

    /** Tiles of a level within {@code r} blocks (on the map, x widened for latitude) of the point under the viewer. */
    static List<int[]> around(View v, int level, double r) {
        Planet p = v.planet;
        int size = PlanetTiles.N * PlanetTiles.SPACING[level];
        double cos = Math.max(0.3, Math.cos(2 * Math.PI * v.z / p.circumference()));
        double rx = Math.min(r / cos, p.halfC());
        List<int[]> out = new ArrayList<>();
        int x0 = (int) Math.floor((v.x - rx) / size), x1 = (int) Math.floor((v.x + rx) / size);
        int z0 = (int) Math.floor((v.z - r) / size), z1 = (int) Math.floor((v.z + r) / size);
        for (int tz = z0; tz <= z1; tz++)
            for (int tx = x0; tx <= x1; tx++) out.add(new int[]{level, PlanetTiles.wrapTx(p, level, tx), tz});
        // nearest first
        out.sort(Comparator.comparingDouble(t -> {
            double dx = (t[1] + 0.5) * size - v.x, dz = (t[2] + 0.5) * size - v.z;
            dx = p.wrapX(dx);
            return dx * dx + dz * dz;
        }));
        return out;
    }

    static boolean useLevel(View v, int level) {
        double lat = Math.abs(2 * Math.PI * v.z / v.planet.circumference());
        if (lat > Math.toRadians(70)) return false; // near the poles the rings would need every longitude: globe only
        // on the planet Distant Horizons draws the ground out to its range: only the coarse levels stay, past it
        if (level >= DH_COARSEST && v.onPlanet && DhCurvature.rendering()) return false;
        return v.alt < ALT[level];
    }

    /** Asks the server for missing tiles; true when every tile of the list is here and has a mesh. */
    static boolean want(View v, List<int[]> tiles, List<int[]> ask, long now) {
        Map<Long, ClientTile> have = TILES.computeIfAbsent(v.planet.dimension(), d -> new HashMap<>());
        Map<Long, Long> asked = ASKED.computeIfAbsent(v.planet.dimension(), d -> new HashMap<>());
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
            Long when = asked.get(k);
            if (when == null || now - when > 20_000) {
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
    static final int BUILDS = 6;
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
        double hole = eye.home() != null ? loadedRadius(level, cam, mc.options.getEffectiveRenderDistance()) : 0;

        // one depth range for all planets, so the ground hides a moon under the horizon
        double near = Double.MAX_VALUE, far = 0;
        List<View> views = new ArrayList<>();
        for (Planet p : planets) {
            View v = view(p, eye, cam);
            double d = v.space.distance(p.center()), r = p.radius();
            if (!v.onPlanet && r < d * TINY) continue; // a point of light at most: PlanetSkyRenderer
            views.add(v);
            double horizon = d > r ? Math.sqrt(d * d - r * r) : 0;
            far = Math.max(far, v.onPlanet ? horizon + 30_000 : d + r);
            near = Math.min(near, Math.max(4, Math.max(v.onPlanet ? mc.options.getEffectiveRenderDistance() * 8 : 0,
                    (v.alt - 600) * 0.5)));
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
            // missing globe tiles: placeholders, so the planet is whole from the first frame
            Map<Long, ClientTile> mine = TILES.computeIfAbsent(p.dimension(), d -> new HashMap<>());
            for (int[] t : globe) mine.computeIfAbsent(key(0, t[1], t[2]), k -> new ClientTile(p, 0, t[1], t[2]));
            // finer tiles to draw: those here and meshed, nearest first; each only over a drawn tile of the level above
            List<Set<Long>> drawn = new ArrayList<>();
            drawn.add(Set.of());
            for (int lvl = 1; lvl < LEVELS; lvl++) drawn.add(new HashSet<>());
            for (int lvl = 1; lvl < LEVELS; lvl++) {
                if (!useLevel(v, lvl)) break;
                double r = RING[lvl];
                want(v, around(v, lvl, r + PlanetTiles.N * PlanetTiles.SPACING[lvl]), ask, now);
                Map<Long, ClientTile> have = TILES.get(p.dimension());
                int k = parts(lvl - 1);
                for (int[] t : around(v, lvl, r)) {
                    ClientTile ct = have.get(key(lvl, t[1], t[2]));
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
            draw(e, v, eye, proj, v.onPlanet ? 0 : haze, v.onPlanet ? hole : 0, drawn);
        }
        // the real world is drawn over the planets: forget their depth
        RenderSystem.clear(GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
        if (now % 1000 < 20) evict(now);
    }

    private static void draw(RenderLevelStageEvent e, View v, Eye eye, Matrix4f proj, float haze,
                             double hole, List<Set<Long>> drawn) {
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

        float[] fog = v.onPlanet ? fog(Minecraft.getInstance().level, v) : new float[]{1e9f, 2e9f};
        float oldStart = RenderSystem.getShaderFogStart(), oldEnd = RenderSystem.getShaderFogEnd();
        FogShape oldShape = RenderSystem.getShaderFogShape();
        RenderSystem.setShaderFogStart(fog[0]);
        RenderSystem.setShaderFogEnd(fog[1]);
        RenderSystem.setShaderFogShape(FogShape.CYLINDER);

        shader.safeGetUniform("PlanetMat").set(planetMat);
        shader.safeGetUniform("SunDir").set((float) sun.x, (float) sun.y, (float) sun.z);
        shader.safeGetUniform("Ambient").set(v.onPlanet ? 0.22f : 0.06f);
        shader.safeGetUniform("Haze").set(haze);
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
        RenderSystem.disableCull();
        // on the planet the real chunks are drawn inside the render distance: leave that hole
        shader.safeGetUniform("Rings").set((float) hole, 1e9f);
        long now = System.currentTimeMillis();
        for (ClientTile ct : tiles.values()) {
            if (ct.level > 0 && (ct.data == null || !drawn.get(ct.level).contains(key(ct.level, ct.tx, ct.tz)))) continue;
            if (ct.vb == null) {
                if (built >= BUILDS) continue;
                build(ct);
                built++;
            }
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
            if (covered == null) {
                ct.vb.bind();
                ct.vb.drawWithShader(mv, proj, shader);
                continue;
            }
            if (ct.parts == null) buildParts(ct); // cheap next to a whole tile, and needed now (else a hole)
            for (int i = 0; i < ct.parts.length; i++) {
                if (covered[i]) continue;
                ct.parts[i].bind();
                ct.parts[i].drawWithShader(mv, proj, shader);
            }
        }
        VertexBuffer.unbind();
        RenderSystem.enableCull();
        RenderSystem.setShaderFogStart(oldStart);
        RenderSystem.setShaderFogEnd(oldEnd);
        RenderSystem.setShaderFogShape(oldShape);
    }

    /** How long a new tile takes to grow out of the coarser surface (ms). */
    static final float FADE_IN = 700;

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
        double climb = Mth.clamp((ALT[ct.level] - v.alt) / (0.3 * ALT[ct.level]), 0, 1);
        float end = (float) (RING[ct.level] * 0.95 * climb), start = end * 0.55f;
        float young = 1 - Mth.clamp((now - ct.born) / FADE_IN, 0, 1);
        shader.safeGetUniform("Morph").set(start, Math.max(end, start + 1), young * young * (3 - 2 * young));
    }

    /** A planet smaller than this (radius / distance, ≈ 0.06°) is not drawn as a globe. */
    static final double TINY = 0.001;

    /** The clock planets turn by: the drawn frame's day time. */
    @SubscribeEvent
    static void clock(net.neoforged.neoforge.client.event.RenderFrameEvent.Pre e) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != null) Planet.clientTime(level.getDayTime() + e.getPartialTick().getGameTimeDeltaPartialTick(false));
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
     * The game's projection (with view bobbing) but another depth range: only the z row of the perspective changes,
     * so swap it by M = P(near, far) · P(0.05, vanilla far)⁻¹, which is the identity except for that row.
     */
    static Matrix4f withDepth(Matrix4f proj, float n1, float f1) {
        float n0 = 0.05f, f0 = Minecraft.getInstance().gameRenderer.getDepthFar();
        float c0 = (f0 + n0) / (n0 - f0), d0 = 2 * f0 * n0 / (n0 - f0);
        float c1 = (f1 + n1) / (n1 - f1), d1 = 2 * f1 * n1 / (n1 - f1);
        Matrix4f m = new Matrix4f();
        // z' = (d1/d0) z + (d1 c0 / d0 - c1) w   (JOML mCR: the w term is column 3, row 2)
        m.m22(d1 / d0);
        m.m32(d1 * c0 / d0 - c1);
        return m.mul(proj);
    }

    // ---- mesh ----------------------------------------------------------------------------------------------------

    /** Positions (from the planet's centre), colours and normals of a tile's samples, apron included. */
    private record Grid(float[] pos, int[] col, float[] nrm, float[] dh, int[] ccol) {}

    /** Grids of recent tiles: a finer tile's mesh needs its coarser tile's (a few dozen kB each). */
    private static final Map<ClientTile, Grid> GRIDS = new java.util.LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<ClientTile, Grid> e) {
            return size() > 48;
        }
    };

    private static Grid gridOf(ClientTile ct) {
        Grid g = GRIDS.get(ct);
        if (g == null) GRIDS.put(ct, g = grid(ct));
        return g;
    }

    /**
     * For each sample of a finer tile: where the coarser tile's mesh is at the same spot (the radial step to it) and
     * its colour there, interpolated over the very triangles that mesh is drawn with. Morphing into them, a finer
     * tile meets the coarser one around it without a seam. Nothing to morph into while the coarser tile has not come.
     */
    private static void coarse(ClientTile ct, float[] pos, int[] col, float[] dh, int[] ccol) {
        System.arraycopy(col, 0, ccol, 0, col.length);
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
                float cx = 0, cy = 0, cz = 0, r = 0, gr = 0, bl = 0;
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
                }
                float x = pos[idx * 3], y = pos[idx * 3 + 1], z = pos[idx * 3 + 2];
                dh[idx] = (float) (Math.sqrt(cx * cx + cy * cy + cz * cz) - Math.sqrt(x * x + y * y + z * z));
                ccol[idx] = 0xFF000000 | Math.round(r) << 16 | Math.round(gr) << 8 | Math.round(bl);
            }
    }

    private static Grid grid(ClientTile ct) {
        Planet p = ct.planet;
        int n = PlanetTiles.N, s = PlanetTiles.SPACING[ct.level], w = PlanetTiles.W, a = PlanetTiles.APRON;
        var biomes = Minecraft.getInstance().level.registryAccess().registryOrThrow(Registries.BIOME);
        float[] pos = new float[w * w * 3];
        int[] col = new int[w * w];
        Vector3d c = new Vector3d(p.center());
        int sea = p.water() ? p.seaLevel() : Integer.MIN_VALUE;
        for (int j = 0; j < w; j++)
            for (int i = 0; i < w; i++) {
                int idx = j * w + i;
                double x = (double) (ct.tx * n + i - a) * s, z = (double) (ct.tz * n + j - a) * s;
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
        float[] nrm = new float[w * w * 3];
        for (int j = 0; j < w; j++)
            for (int i = 0; i < w; i++) {
                int idx = j * w + i;
                int l = j * w + Math.max(i - 1, 0), r = j * w + Math.min(i + 1, w - 1);
                int u = Math.max(j - 1, 0) * w + i, dn = Math.min(j + 1, w - 1) * w + i;
                // normal = (towards +x) × (towards -z): up for flat ground
                float ex = pos[r * 3] - pos[l * 3], ey = pos[r * 3 + 1] - pos[l * 3 + 1], ez = pos[r * 3 + 2] - pos[l * 3 + 2];
                float nx = pos[u * 3] - pos[dn * 3], ny = pos[u * 3 + 1] - pos[dn * 3 + 1], nz = pos[u * 3 + 2] - pos[dn * 3 + 2];
                Vector3f m = new Vector3f(ey * nz - ez * ny, ez * nx - ex * nz, ex * ny - ey * nx);
                if (m.lengthSquared() < 1e-12f) m.set(pos[idx * 3], pos[idx * 3 + 1], pos[idx * 3 + 2]); // pole row
                m.normalize();
                nrm[idx * 3] = m.x;
                nrm[idx * 3 + 1] = m.y;
                nrm[idx * 3 + 2] = m.z;
            }
        float[] dh = new float[w * w];
        int[] ccol = new int[w * w];
        coarse(ct, pos, col, dh, ccol);
        return new Grid(pos, col, nrm, dh, ccol);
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
        BufferBuilder bb = new BufferBuilder(BYTES, VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_TEX_COLOR_NORMAL);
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
            // in a float); the shader morphs into them towards the ring's edge
            bb.addVertex(x, y, z).setUv(g.dh[idx], g.ccol[idx] & 0xFFFFFF).setColor(g.col[idx])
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
