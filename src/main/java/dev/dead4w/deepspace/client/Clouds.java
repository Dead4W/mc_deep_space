package dev.dead4w.deepspace.client;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.enums.config.EDhApiDepthRange;
import com.seibel.distanthorizons.api.methods.events.DhApiEventRegister;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiBeforeApplyShaderRenderEvent;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiCancelableEventParam;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiRenderParam;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.SeamView;
import dev.dead4w.deepspace.planet.Sun;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.system.MemoryStack;

import java.io.IOException;
import java.nio.FloatBuffer;
import java.util.*;

/**
 * The clouds over the planet one stands on ({@code clouds.fsh}), {@link CloudMap#HEIGHT} over sea level: below
 * {@link #FLAT} only the flat layer (the cloud map, the small and far clouds thinner); from there to {@link #FULL}
 * the clouds round the camera turn 3D, and they make way for what flies through them (players, mobs, any entity):
 * a hole round it and a wake behind that slowly closes. All on the client. From space they are the air's shell's
 * ({@code planet_air.fsh}), from the same map.
 */
@EventBusSubscriber(modid = DeepSpace.MOD_ID, value = Dist.CLIENT)
public final class Clouds {
    private Clouds() {}

    /** Heights over sea level where the 3D clouds start to come, and where they are all there. */
    static final double FLAT = 1_500, FULL = 2_400;
    /** How long a wake takes to close (ticks), and how often a point of it is left (ticks). */
    static final int WAKE = 1200, EVERY = 5;
    static final int HOLES = 24;

    private static ShaderInstance shader, blit;
    private static VertexBuffer quad;
    /** The clouds at half resolution, before they are blurred onto the screen. */
    private static TextureTarget target;

    private static TextureTarget planetDepth;
    private static final Matrix4f planetInverse = new Matrix4f();
    private static boolean planetRendered;

    // PlanetView clears depth before vanilla draws. Keep the mesh depth with its own projection.
    static void capturePlanetDepth(Matrix4f projection, Matrix4f view) {
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        if (planetDepth == null)
            planetDepth = new TextureTarget(main.width, main.height, true, Minecraft.ON_OSX);
        else if (planetDepth.width != main.width || planetDepth.height != main.height)
            planetDepth.resize(main.width, main.height, Minecraft.ON_OSX);
        planetDepth.copyDepthFrom(main);
        main.bindWrite(false);
        planetInverse.set(projection).mul(view).invert();
        planetRendered = true;
    }

    private static final Matrix4f dhInverse = new Matrix4f();
    private static boolean dhRendered;

    static void initDepth() {
        DhApiEventRegister.on(DhApiBeforeApplyShaderRenderEvent.class, new DhApiBeforeApplyShaderRenderEvent() {
            @Override
            public void beforeRender(DhApiCancelableEventParam<DhApiRenderParam> event) {
                // DH stores rows first, JOML stores columns first.
                dhInverse.set(event.value.dhInverseMvmProjectionMatrix.getValuesAsArray()).transpose();
                dhRendered = true;
            }
        });
    }

    public static void shaders(RegisterShadersEvent e) {
        try {
            e.registerShader(new ShaderInstance(e.getResourceProvider(), DeepSpace.id("clouds"),
                    DefaultVertexFormat.POSITION), s -> shader = s);
            e.registerShader(new ShaderInstance(e.getResourceProvider(), DeepSpace.id("clouds_blit"),
                    DefaultVertexFormat.POSITION), s -> blit = s);
        } catch (IOException ex) {
            throw new RuntimeException(ex);
        }
    }

    /** How cloudy a planet is (0: no clouds): the Overworld's weather, Mars' rare thin ones. */
    public static float amount(Planet p) {
        return p.air() <= 0 ? 0 : p.water() ? 1f : 0.35f;
    }

    // ---- what flies through ----------------------------------------------------------------------------------------

    /** Per entity: where it went (x, y, z, tick), oldest first. */
    private static final Map<Integer, ArrayDeque<double[]>> TRAILS = new HashMap<>();

    @SubscribeEvent
    static void tick(ClientTickEvent.Post e) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused()) return;
        Planet p = Planet.of(mc.level.dimension());
        if (p == null || amount(p) <= 0) {
            TRAILS.clear();
            return;
        }
        long now = mc.level.getGameTime();
        double lo = p.seaLevel() + CloudMap.HEIGHT - CloudMap.BELOW - 100, hi = p.seaLevel() + CloudMap.HEIGHT + CloudMap.ABOVE + 100;
        if (now % EVERY == 0)
            for (Entity en : mc.level.entitiesForRendering()) {
                if (en.getY() < lo || en.getY() > hi) continue;
                var trail = TRAILS.computeIfAbsent(en.getId(), k -> new ArrayDeque<>());
                double[] last = trail.peekLast();
                double r = radius(en);
                if (last == null || dist2(last, en.position()) > r * r * 0.5)
                    trail.add(new double[]{en.getX(), en.getY() + en.getBbHeight() / 2, en.getZ(), now, r});
            }
        for (var it = TRAILS.values().iterator(); it.hasNext(); ) {
            var trail = it.next();
            while (!trail.isEmpty() && now - trail.peekFirst()[3] > WAKE) trail.removeFirst();
            if (trail.isEmpty()) it.remove();
        }
    }

    private static double radius(Entity en) {
        return Math.max(en.getBbWidth(), en.getBbHeight()) * 1.5 + 10;
    }

    private static double dist2(double[] a, Vec3 b) {
        double dx = a[0] - b.x, dy = a[1] - b.y, dz = a[2] - b.z;
        return dx * dx + dy * dy + dz * dz;
    }

    /** The holes now, nearest first: camera-relative map position and radius (a wake narrows as it closes). */
    private static float[] holes(Planet p, Vec3 cam, long now, float partial) {
        var mc = Minecraft.getInstance();
        List<double[]> all = new ArrayList<>();
        double lo = p.seaLevel() + CloudMap.HEIGHT - CloudMap.BELOW - 100, hi = p.seaLevel() + CloudMap.HEIGHT + CloudMap.ABOVE + 100;
        for (Entity en : mc.level.entitiesForRendering()) {
            Vec3 at = en.getPosition(partial);
            if (at.y < lo || at.y > hi) continue;
            all.add(new double[]{at.x, at.y + en.getBbHeight() / 2, at.z, radius(en)});
        }
        for (var trail : TRAILS.values())
            for (double[] t : trail) {
                double left = 1 - (now - t[3]) / (double) WAKE;
                // the wake spreads a little, then fills in
                all.add(new double[]{t[0], t[1], t[2], t[4] * (0.6 + 0.8 * Math.sqrt(1 - left)) * Math.sqrt(left)});
            }
        all.removeIf(h -> h[3] < 1);
        // a wake goes on across the edge of the map
        for (double[] h : all) {
            var image = SeamView.image(p, h[0], h[2], cam.x, cam.z);
            if (image == null) continue;
            h[0] = image.x();
            h[2] = image.z();
        }
        all.sort(Comparator.comparingDouble(h -> (h[0] - cam.x) * (h[0] - cam.x) + (h[1] - cam.y) * (h[1] - cam.y) + (h[2] - cam.z) * (h[2] - cam.z)));
        int n = Math.min(HOLES, all.size());
        float[] out = new float[n * 4];
        for (int i = 0; i < n; i++) {
            double[] h = all.get(i);
            out[i * 4] = (float) (h[0] - cam.x);
            out[i * 4 + 1] = (float) (h[1] - p.seaLevel());
            out[i * 4 + 2] = (float) (h[2] - cam.z);
            out[i * 4 + 3] = (float) h[3];
        }
        return out;
    }

    // ---- over a pole ---------------------------------------------------------------------------------------------------

    /** The clouds lie on the map, and over a pole the map does not go on: those one sees stay, and others take their place. */
    private static final double SECONDS = 40;
    private static int sumX, sumZ;
    private static double left;
    private static long since;

    /** The camera has come over a pole. */
    static void turned(Planet p, SeamAfterimage.Shift by) {
        // back again before the old clouds were gone: the new ones are the old ones now
        boolean back = Math.floorMod(by.dx() - sumX, p.circumference()) == 0 && by.dz() == sumZ;
        left = back ? 1 - left() : 1;
        sumX = by.dx();
        sumZ = by.dz();
        since = System.nanoTime();
    }

    static void stay() {
        left = 0;
    }

    private static double left() {
        return left <= 0 ? 0 : Math.max(0, left - (System.nanoTime() - since) / (SECONDS * 1e9));
    }

    /** A place on the drifting map, and in the shapes that repeat over it a whole number of times. */
    private static float[] map(Planet p, double x, double z, float partial) {
        double c = p.circumference(), period = c / Math.max(1, Math.round(c / CloudMap.PERIOD));
        x -= CloudMap.drift(partial);
        x -= Math.floor(x / c) * c;
        return new float[]{(float) x, (float) z, (float) (x - Math.floor(x / period) * period), (float) (z - Math.floor(z / period) * period)};
    }

    // ---- drawing -----------------------------------------------------------------------------------------------------

    @SubscribeEvent
    static void render(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_WEATHER) return;
        boolean usePlanet = planetRendered;
        planetRendered = false;
        boolean useDh = dhRendered;
        dhRendered = false;
        if (shader == null) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null) return;
        Planet p = Planet.of(mc.level.dimension());
        if (p == null) return;
        float amount = amount(p);
        if (amount <= 0) return;
        int map = CloudMap.id();
        int shapes = CloudMap.shapes();
        if (map == 0 || shapes == 0) return;

        if (quad == null) {
            BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
            bb.addVertex(-1, -1, 0);
            bb.addVertex(1, -1, 0);
            bb.addVertex(1, 1, 0);
            bb.addVertex(-1, 1, 0);
            quad = new VertexBuffer(VertexBuffer.Usage.STATIC);
            quad.bind();
            quad.upload(bb.buildOrThrow());
            VertexBuffer.unbind();
        }

        float partial = e.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vec3 cam = e.getCamera().getPosition();
        double alt = cam.y - p.seaLevel();
        double c = p.circumference();
        float[] at = map(p, cam.x, cam.z, partial), before = map(p, sumX - cam.x, sumZ - cam.z, partial);
        Matrix4f viewProj = new Matrix4f(e.getProjectionMatrix()).mul(e.getModelViewMatrix());
        Matrix4f inv = new Matrix4f(viewProj).invert();
        Vector3d sun = Sun.local(p, cam.x + SkyEase.left(), cam.z);
        float three = (float) Math.max(0, Math.min(1, (alt - FLAT) / (FULL - FLAT)));
        three = three * three * (3 - 2 * three);
        long now = mc.level.getGameTime();
        float[] holes = three > 0 ? holes(p, cam, now, partial) : new float[0];

        shader.setSampler("Coverage", map);
        shader.setSampler("Shapes", shapes);
        shader.safeGetUniform("InvViewProj").set(inv);
        shader.safeGetUniform("CamAlt").set((float) alt);
        shader.safeGetUniform("Radius").set((float) p.mapRadius());
        shader.safeGetUniform("Circ").set((float) c);
        shader.safeGetUniform("CamMap").set(at[0], at[1]);
        shader.safeGetUniform("NoiseOrigin").set(at[2], at[3]);
        shader.safeGetUniform("TurnedMap").set(before[0], before[1], before[2], before[3]);
        shader.safeGetUniform("Turned").set((float) left());
        shader.safeGetUniform("Layer").set((float) CloudMap.HEIGHT, (float) (CloudMap.HEIGHT - CloudMap.BELOW),
                (float) (CloudMap.HEIGHT + CloudMap.ABOVE));
        shader.safeGetUniform("Mode").set(three, amount, (float) ((now + partial) / 20.0 % 100_000));
        shader.safeGetUniform("SunDir").set((float) sun.x, (float) sun.y, (float) sun.z);
        shader.safeGetUniform("HoleCount").set(holes.length / 4);

        // the clouds at half the screen's resolution into their own target (the world's depth ends each ray where
        // something stands in front), then blurred up onto the screen: the edges smoothed out, a quarter
        // of the work
        RenderTarget main = mc.getMainRenderTarget();
        int w = Math.max(1, main.width / 2), h = Math.max(1, main.height / 2);
        if (target == null) {
            target = new TextureTarget(w, h, false, Minecraft.ON_OSX);
            target.setFilterMode(GL11.GL_LINEAR);
        } else if (target.width != w || target.height != h) {
            target.resize(w, h, Minecraft.ON_OSX);
            target.setFilterMode(GL11.GL_LINEAR);
        }
        target.setClearColor(0, 0, 0, 0);
        target.clear(Minecraft.ON_OSX);
        target.bindWrite(true);
        shader.setSampler("SceneDepth", main.getDepthTextureId());
        shader.setSampler("PlanetDepth", usePlanet ? planetDepth.getDepthTextureId() : main.getDepthTextureId());
        shader.safeGetUniform("PlanetInvViewProj").set(planetInverse);
        shader.safeGetUniform("UsePlanetDepth").set(usePlanet ? 1 : 0);
        var proxy = DhApi.Delayed.renderProxy;
        var depth = useDh && proxy != null ? proxy.getDhDepthTextureGlId() : null;
        boolean valid = depth != null && depth.success && depth.payload != null && depth.payload > 0;
        shader.setSampler("DhDepth", valid ? depth.payload : main.getDepthTextureId());
        shader.safeGetUniform("DhInvViewProj").set(dhInverse);
        // Scale zero disables the second depth test when DH skipped this frame.
        float scale = !valid ? 0f : proxy.getDepthRange() == EDhApiDepthRange.ZERO_TO_POS_ONE ? 1f : 2f;
        shader.safeGetUniform("DhDepthParams").set(scale, valid ? proxy.getDepthDirection().farDepth : 1f);
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.disableBlend();
        shader.apply();
        if (holes.length > 0) {
            int loc = GL20.glGetUniformLocation(shader.getId(), "Holes");
            if (loc >= 0) try (MemoryStack st = MemoryStack.stackPush()) {
                FloatBuffer fb = st.mallocFloat(holes.length);
                fb.put(holes).flip();
                GL20.glUniform4fv(loc, fb);
            }
        }
        quad.bind();
        quad.draw();
        shader.clear();

        main.bindWrite(true);
        if (blit != null) {
            blit.setSampler("Clouds", target.getColorTextureId());
            blit.safeGetUniform("Texel").set(1f / w, 1f / h);
            RenderSystem.enableBlend();
            RenderSystem.blendFunc(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
            blit.apply();
            quad.draw();
            blit.clear();
        }
        VertexBuffer.unbind();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        if (!logged) {
            logged = true;
            DeepSpace.LOG.info("Clouds drawn: height {} over the sea, sun {} up, 3D {}", (int) alt, String.format("%.2f", sun.y), three);
        }
    }

    private static boolean logged;
}
