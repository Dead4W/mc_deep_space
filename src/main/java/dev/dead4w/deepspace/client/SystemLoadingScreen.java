package dev.dead4w.deepspace.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.planet.GenProgress;
import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.PlanetTiles;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.progress.StoringChunkProgressListener;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * The loading screens of the solar system: making a new world (single player: the server's stages as they go —
 * the spawn area, then each planet's map) and joining one (the planets' maps coming from the server). The sun
 * flares up, the orbits are drawn, and each planet appears as its map is made: a turning globe whose surface fills
 * in tile by tile, from the same map the planets are drawn with in game.
 */
@net.neoforged.fml.common.EventBusSubscriber(modid = DeepSpace.MOD_ID, value = net.neoforged.api.distmarker.Dist.CLIENT)
public final class SystemLoadingScreen {
    private SystemLoadingScreen() {}

    /** Vanilla's world loading screen → ours. */
    @net.neoforged.bus.api.SubscribeEvent
    static void opening(net.neoforged.neoforge.client.event.ScreenEvent.Opening e) {
        if (e.getNewScreen() != null && e.getNewScreen().getClass() == LevelLoadingScreen.class) {
            StoringChunkProgressListener l = Minecraft.getInstance().getProgressListener();
            if (l != null) e.setNewScreen(new Creating(l));
        }
    }

    /** The next "waiting for the level" screen is the first of this connection (not a respawn). */
    private static boolean fresh = true;

    @net.neoforged.bus.api.SubscribeEvent
    static void loggedOut(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut e) {
        fresh = true;
    }

    /** Our screen for joining a world, or null (a respawn: vanilla's). */
    public static @Nullable ReceivingLevelScreen joining(BooleanSupplier ready, ReceivingLevelScreen.Reason reason) {
        if (!fresh) return null;
        fresh = false;
        return new Joining(ready, reason);
    }

    /** The sun's line: it flares up in the first moment. */
    private static Stage sunStage(Scene scene) {
        return new Stage(Component.translatable("loading.deep_space.sun"), Mth.clamp(scene.time() / 1.4f, 0, 1), null);
    }

    // ---- the two screens ----------------------------------------------------------------------------------------

    /** Making (or opening) a single player world: the server runs in this game, its progress is read directly. */
    public static final class Creating extends LevelLoadingScreen {
        private final StoringChunkProgressListener chunks;
        private final Scene scene = new Scene();

        public Creating(StoringChunkProgressListener chunks) {
            super(chunks);
            this.chunks = chunks;
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            List<Stage> stages = new ArrayList<>();
            stages.add(sunStage(scene));
            int spawn = Mth.clamp(chunks.getProgress(), 0, 100);
            boolean mapsBegun = GenProgress.of(Planet.OVERWORLD) != null;
            stages.add(new Stage(Component.translatable("loading.deep_space.spawn"), mapsBegun ? 1 : SingleplayerStartup.spawnProgress(spawn / 100f), null));
            for (Planet p : Planet.ordered()) {
                int[] c = GenProgress.of(p);
                stages.add(new Stage(name(p), c == null ? 0 : c[1] == 0 ? 1 : (float) c[0] / c[1], p));
            }
            scene.render(g, width, height, font, stages, Component.translatable("loading.deep_space.creating"), mapsBegun ? null : chunks);
        }

        @Override
        public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {}

        @Override
        public void removed() {
            super.removed();
            scene.close();
        }
    }

    /** Joining a world: the server sends the planets' maps; the screen stays until they are here (at most 10 s more). */
    public static final class Joining extends ReceivingLevelScreen {
        private final BooleanSupplier ready;
        private final long opened = Util.getMillis();
        private final Scene scene = new Scene();
        private long asked;

        public Joining(BooleanSupplier ready, Reason reason) {
            super(ready, reason);
            this.ready = ready;
        }

        private boolean globes() {
            if (Minecraft.getInstance().getSingleplayerServer() != null) return true; // the same maps, already made
            for (Planet p : Planet.ordered()) if (PlanetView.askGlobe(p) < total(p)) return false;
            return true;
        }

        @Override
        public void tick() {
            long t = Util.getMillis() - opened;
            boolean here = ready.getAsBoolean();
            if (t > 30_000 || here && t > 1200 && (globes() || t > 10_000)) onClose();
        }

        @Override
        public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            List<Stage> stages = new ArrayList<>();
            stages.add(sunStage(scene));
            boolean sp = Minecraft.getInstance().getSingleplayerServer() != null;
            for (Planet p : Planet.ordered()) {
                int here = sp ? total(p) : Util.getMillis() - asked > 1000 ? PlanetView.askGlobe(p) : count(p);
                stages.add(new Stage(name(p), (float) here / total(p), p));
            }
            if (Util.getMillis() - asked > 1000) asked = Util.getMillis();
            stages.add(new Stage(Component.translatable("loading.deep_space.terrain"), ready.getAsBoolean() ? 1 : 0, null));
            scene.render(g, width, height, font, stages, Component.translatable("loading.deep_space.joining"), null);
        }

        @Override
        public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {}

        @Override
        public void removed() {
            super.removed();
            scene.close();
        }
    }

    private static int total(Planet p) {
        int n = PlanetTiles.tilesAround(p, 0);
        return n * (n / 2);
    }

    private static int count(Planet p) {
        int n = PlanetTiles.tilesAround(p, 0), c = 0;
        for (int tz = -n / 4; tz < n / 4; tz++)
            for (int tx = -n / 2; tx < n / 2; tx++) if (PlanetView.tile(p, 0, tx, tz) != null) c++;
        return c;
    }

    static Component name(Planet p) {
        return Component.translatable("loading.deep_space.planet." + p.dimension().location().getPath());
    }

    /** A line of the list: its name, how far (0..1), and the planet it makes (null: not a planet). */
    record Stage(Component name, float done, @Nullable Planet planet) {}

    // ---- the picture --------------------------------------------------------------------------------------------

    /** What one screen draws: textures of the globes, the stars, and when each thing appeared. */
    static final class Scene {
        private final long start = Util.getMillis();
        private final Map<Planet, Globe> globes = new HashMap<>();
        private final Map<Integer, Long> doneAt = new HashMap<>();
        private float shownTotal;

        float time() {
            return (Util.getMillis() - start) / 1000f;
        }

        void close() {
            for (Globe gl : globes.values()) gl.close();
            globes.clear();
        }

        void render(GuiGraphics g, int w, int h, Font font, List<Stage> stages, Component title,
                    @Nullable StoringChunkProgressListener chunks) {
            float t = (Util.getMillis() - start) / 1000f;
            g.fill(0, 0, w, h, 0xFF02030A);
            stars(g, w, h, t);

            // the system, on the left two thirds: tilted orbits (an ellipse 0.42 as high as wide)
            float sx = w * 0.36f, sy = h * 0.52f;
            float unit = Math.min(w * 0.30f, h * 0.62f); // 1 AU on the screen... squeezed: r ∝ d^0.6
            float sunR = Math.max(10, unit * 0.11f);
            float ignite = ease(Mth.clamp(t / 1.4f, 0, 1));
            // orbits first (behind everything)
            for (Planet p : Planet.ordered()) {
                if (p == Planet.MOON) continue;
                float r = orbit(p, unit);
                float appear = ease(Mth.clamp((t - 0.6f) / 1.2f, 0, 1));
                ellipse(g, sx, sy, r, r * 0.42f, 0x2F6FA8FF, appear);
            }
            // planets behind the sun (upper half of their orbit) are drawn before it
            List<Runnable> front = new ArrayList<>();
            for (int i = 0; i < stages.size(); i++) {
                Stage s = stages.get(i);
                if (s.planet() == null) continue;
                Planet p = s.planet();
                if (s.done() >= 1 && !doneAt.containsKey(i)) doneAt.put(i, Util.getMillis());
                float[] at = place(p, sx, sy, unit, t);
                float pr = size(p, unit);
                // appears once its stage begins (or with the sun, while joining)
                boolean begun = s.done() > 0 || i == firstOpen(stages);
                Globe gl = globes.computeIfAbsent(p, Globe::new);
                if (begun && gl.since == 0) gl.since = Util.getMillis();
                if (gl.since == 0) continue;
                float a = ease(Mth.clamp((Util.getMillis() - gl.since) / 900f, 0, 1));
                Long done = doneAt.get(i);
                float pulse = done == null ? 0 : Math.max(0, 1 - (Util.getMillis() - done) / 700f);
                int idx = i;
                Runnable draw = () -> {
                    gl.refresh();
                    float rr = pr * (0.3f + 0.7f * a);
                    if (p.water() || p.air() > 0) halo(g, at[0], at[1], rr, p.water() ? 0x5AA0FF : 0xFF9A6A, 0.35f * a);
                    sphere(g, gl, at[0], at[1], rr, t * (float) (2 * Math.PI / (p == Planet.MOON ? 60 : 24)),
                            new Vector3f(sx - at[0], -(sy - at[1]), unit * 0.25f).normalize(), a);
                    float d = stages.get(idx).done();
                    if (d < 1) arc(g, at[0], at[1], rr + 4, d, 0xFFFFD36B, a, t);
                    if (pulse > 0) ring(g, at[0], at[1], rr + 2 + (1 - pulse) * 18, 0xFFFFFFFF, pulse * 0.8f);
                    g.drawCenteredString(Minecraft.getInstance().font, name(p), (int) at[0], (int) (at[1] + rr + 6),
                            colour(0xFFFFFF, a * 0.8f));
                };
                if (at[1] < sy) draw.run();
                else front.add(draw);
            }
            sun(g, sx, sy, sunR * (0.2f + 0.8f * ignite), t, ignite);
            for (Runnable r : front) r.run();

            // the list on the right
            int lx = (int) (w * 0.70f), ly = (int) (h * 0.30f);
            g.drawString(font, title, lx, ly - 22, 0xFFFFFFFF);
            float total = 0;
            for (int i = 0; i < stages.size(); i++) {
                Stage s = stages.get(i);
                total += Mth.clamp(s.done(), 0, 1);
                int y = ly + i * 22;
                boolean open = i == firstOpen(stages);
                int c = s.done() >= 1 ? 0xFF8CE08C : open ? 0xFFFFE08A : 0xFF6A7088;
                String mark = s.done() >= 1 ? "✔" : open ? spinner(t) : "·";
                g.drawString(font, mark, lx - 12, y, c);
                g.drawString(font, s.name(), lx, y, c);
                int bw = Math.min(140, w - lx - 16);
                g.fill(lx, y + 11, lx + bw, y + 13, 0x40FFFFFF);
                g.fill(lx, y + 11, lx + (int) (bw * Mth.clamp(s.done(), 0, 1)), y + 13, c);
                if (open && s.done() > 0 && s.done() < 1)
                    g.drawString(font, (int) (s.done() * 100) + "%", lx + bw + 4, y + 7, 0xFFB0B8D0);
            }
            if (chunks != null) LevelLoadingScreen.renderChunks(g, chunks, lx + 40, ly + stages.size() * 22 + 40, 2, 0);
            // all of it, smoothly
            float want = total / stages.size();
            shownTotal += (want - shownTotal) * 0.12f;
            int bx = w / 6, bw = w * 2 / 3, by = h - 18;
            g.fill(bx, by, bx + bw, by + 3, 0x30FFFFFF);
            g.fill(bx, by, bx + (int) (bw * shownTotal), by + 3, 0xFFFFC85A);
            g.drawCenteredString(font, (int) (shownTotal * 100) + "%", w / 2, by - 11, 0xFFD8DCE8);
        }

        private static int firstOpen(List<Stage> stages) {
            for (int i = 0; i < stages.size(); i++) if (stages.get(i).done() < 1) return i;
            return -1;
        }

        private static String spinner(float t) {
            return "◐◓◑◒".substring((int) (t * 8) % 4, (int) (t * 8) % 4 + 1);
        }
    }

    // ---- where things go --------------------------------------------------------------------------------------

    /** Orbit radius on the screen: real distance from the sun, squeezed (d^0.6) so Mars and the Overworld both fit. */
    static float orbit(Planet p, float unit) {
        return unit * (float) Math.pow(p.center().length() / Planet.AU, 0.6);
    }

    static float size(Planet p, float unit) {
        return Math.max(5, unit * 0.06f * (float) Math.pow(p.radius() / Planet.OVERWORLD.radius(), 0.6));
    }

    /** Where a planet is drawn: on its tilted orbit at its real bearing from the sun; the Moon beside the Overworld. */
    static float[] place(Planet p, float sx, float sy, float unit, float t) {
        if (p == Planet.MOON) {
            float[] e = place(Planet.OVERWORLD, sx, sy, unit, t);
            double a = Math.atan2(p.center().z() - Planet.OVERWORLD.center().z(), p.center().x() - Planet.OVERWORLD.center().x()) + t * 0.05;
            float r = size(Planet.OVERWORLD, unit) * 2.6f;
            return new float[]{e[0] + (float) Math.cos(a) * r, e[1] + (float) Math.sin(a) * r * 0.42f};
        }
        // slowly drifting, so the picture lives
        double a = Math.atan2(p.center().z(), p.center().x()) + t * 0.02 - 0.5;
        float r = orbit(p, unit);
        return new float[]{sx + (float) Math.cos(a) * r, sy + (float) Math.sin(a) * r * 0.42f};
    }

    // ---- drawing -----------------------------------------------------------------------------------------------

    private static final RandomSource RND = RandomSource.create(4242);
    private static final float[] STARS = new float[600 * 4];

    static {
        for (int i = 0; i < 600; i++) {
            STARS[i * 4] = RND.nextFloat();
            STARS[i * 4 + 1] = RND.nextFloat();
            STARS[i * 4 + 2] = RND.nextFloat() * 6.28f;
            STARS[i * 4 + 3] = 0.3f + RND.nextFloat() * RND.nextFloat();
        }
    }

    private static void stars(GuiGraphics g, int w, int h, float t) {
        for (int i = 0; i < 600; i++) {
            float b = STARS[i * 4 + 3] * (0.65f + 0.35f * Mth.sin(t * 1.7f + STARS[i * 4 + 2]));
            int x = (int) (STARS[i * 4] * w), y = (int) (STARS[i * 4 + 1] * h);
            int c = colour(i % 7 == 0 ? 0xFFD8B0 : i % 5 == 0 ? 0xB8C8FF : 0xFFFFFF, b);
            g.fill(x, y, x + 1, y + 1, c);
        }
    }

    private static float ease(float x) {
        return 1 - (1 - x) * (1 - x) * (1 - x);
    }

    static int colour(int rgb, float alpha) {
        return Mth.clamp((int) (alpha * 255), 0, 255) << 24 | rgb & 0xFFFFFF;
    }

    private static void fan(GuiGraphics g, float cx, float cy, float r0, float r1, int c0, int c1, int segs) {
        Matrix4f m = g.pose().last().pose();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i <= segs; i++) {
            float a = (float) (i * 2 * Math.PI / segs), c = Mth.cos(a), s = Mth.sin(a);
            bb.addVertex(m, cx + c * r1, cy + s * r1, 0).setColor(c1);
            bb.addVertex(m, cx + c * r0, cy + s * r0, 0).setColor(c0);
        }
        BufferUploader.drawWithShader(bb.buildOrThrow());
    }

    private static void sun(GuiGraphics g, float x, float y, float r, float t, float a) {
        RenderSystem.disableCull();
        // corona: soft glow that breathes, then rays turning slowly
        float breathe = 1 + 0.06f * Mth.sin(t * 2.1f);
        fan(g, x, y, r, r * 3.2f * breathe, colour(0xFFB040, 0.45f * a), colour(0xFF6010, 0), 64);
        Matrix4f m = g.pose().last().pose();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.blendFunc(com.mojang.blaze3d.platform.GlStateManager.SourceFactor.SRC_ALPHA,
                com.mojang.blaze3d.platform.GlStateManager.DestFactor.ONE);
        BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i < 14; i++) {
            float ang = t * 0.15f + i * (float) (2 * Math.PI / 14), len = r * (2.2f + 0.7f * Mth.sin(t * 1.3f + i * 2.1f));
            float wd = 0.09f;
            bb.addVertex(m, x + Mth.cos(ang - wd) * r * 0.9f, y + Mth.sin(ang - wd) * r * 0.9f, 0).setColor(colour(0xFFD070, 0.35f * a));
            bb.addVertex(m, x + Mth.cos(ang + wd) * r * 0.9f, y + Mth.sin(ang + wd) * r * 0.9f, 0).setColor(colour(0xFFD070, 0.35f * a));
            bb.addVertex(m, x + Mth.cos(ang) * len, y + Mth.sin(ang) * len, 0).setColor(colour(0xFF8020, 0));
        }
        BufferUploader.drawWithShader(bb.buildOrThrow());
        RenderSystem.defaultBlendFunc();
        // the disc: white-hot middle to orange edge
        fan(g, x, y, 0, r, colour(0xFFF8E0, a), colour(0xFFA030, a), 64);
        fan(g, x, y, r, r * 1.08f, colour(0xFFA030, a), colour(0xFF7010, 0), 64);
        RenderSystem.enableCull();
    }

    private static void halo(GuiGraphics g, float x, float y, float r, int rgb, float a) {
        RenderSystem.disableCull();
        fan(g, x, y, r * 0.98f, r * 1.25f, colour(rgb, a), colour(rgb, 0), 48);
        RenderSystem.enableCull();
    }

    private static void ring(GuiGraphics g, float x, float y, float r, int argb, float a) {
        RenderSystem.disableCull();
        fan(g, x, y, r, r + 1.5f, colour(argb, a), colour(argb, a), 48);
        RenderSystem.enableCull();
    }

    /** Progress around a globe: a bright arc, its head glinting. */
    private static void arc(GuiGraphics g, float x, float y, float r, float done, int argb, float a, float t) {
        Matrix4f m = g.pose().last().pose();
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
        int segs = 64;
        float a0 = -(float) Math.PI / 2;
        // a faint whole ring, then the done part
        for (int i = 0; i <= segs; i++) {
            float ang = a0 + i * (float) (2 * Math.PI / segs);
            bb.addVertex(m, x + Mth.cos(ang) * (r + 1.5f), y + Mth.sin(ang) * (r + 1.5f), 0).setColor(colour(0xFFFFFF, 0.12f * a));
            bb.addVertex(m, x + Mth.cos(ang) * r, y + Mth.sin(ang) * r, 0).setColor(colour(0xFFFFFF, 0.12f * a));
        }
        BufferUploader.drawWithShader(bb.buildOrThrow());
        int n = Math.max(1, (int) (segs * done));
        bb = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i <= n; i++) {
            float ang = a0 + i * (float) (2 * Math.PI * done / n);
            float glint = 0.55f + 0.45f * (float) i / n;
            bb.addVertex(m, x + Mth.cos(ang) * (r + 2), y + Mth.sin(ang) * (r + 2), 0).setColor(colour(argb, glint * a));
            bb.addVertex(m, x + Mth.cos(ang) * r, y + Mth.sin(ang) * r, 0).setColor(colour(argb, glint * a));
        }
        BufferUploader.drawWithShader(bb.buildOrThrow());
        RenderSystem.enableCull();
    }

    private static void ellipse(GuiGraphics g, float x, float y, float rx, float ry, int argb, float a) {
        int segs = 128;
        int shown = (int) (segs * a);
        if (shown < 1) return;
        Matrix4f m = g.pose().last().pose();
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
        for (int i = 0; i <= shown; i++) {
            float ang = (float) (i * 2 * Math.PI / segs), c = Mth.cos(ang), s = Mth.sin(ang);
            // the far half fainter
            int col = colour(argb, ((argb >>> 24) / 255f) * (s < 0 ? 0.55f : 1f));
            bb.addVertex(m, x + c * (rx + 0.6f), y + s * (ry + 0.6f), 0).setColor(col);
            bb.addVertex(m, x + c * (rx - 0.6f), y + s * (ry - 0.6f), 0).setColor(col);
        }
        BufferUploader.drawWithShader(bb.buildOrThrow());
        RenderSystem.enableCull();
    }

    /**
     * A turning, sunlit globe with the planet's map on it: unit sphere (body directions as {@link Planet#body}),
     * turned by {@code spin} and tilted towards the viewer; only the near half is drawn.
     */
    private static void sphere(GuiGraphics g, Globe gl, float cx, float cy, float r, float spin, Vector3f sun, float a) {
        Matrix4f m = g.pose().last().pose();
        RenderSystem.disableCull();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
        RenderSystem.setShaderTexture(0, gl.id);
        BufferBuilder bb = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR);
        int la = 24, lo = 48;
        float tilt = 0.38f, ct = Mth.cos(tilt), st = Mth.sin(tilt);
        float[][] pts = new float[(la + 1) * (lo + 1)][];
        for (int j = 0; j <= la; j++)
            for (int i = 0; i <= lo; i++) {
                double lat = Math.PI / 2 - Math.PI * j / la, lon = -Math.PI + 2 * Math.PI * i / lo;
                double cl = Math.cos(lat);
                double bx = cl * Math.cos(lon), by = Math.sin(lat), bz = -cl * Math.sin(lon);
                // turn about +y, then tilt about x (the viewer looks along -z)
                double x1 = bx * Math.cos(spin) + bz * Math.sin(spin), z1 = -bx * Math.sin(spin) + bz * Math.cos(spin);
                double y2 = by * ct - z1 * st, z2 = by * st + z1 * ct;
                float lit = Math.max(0.07f, (float) (x1 * sun.x + y2 * sun.y + z2 * sun.z));
                lit = Math.min(1, lit * 1.15f + 0.05f);
                pts[j * (lo + 1) + i] = new float[]{cx + (float) x1 * r, cy - (float) y2 * r, (float) z2, (float) i / lo, (float) j / la, lit};
            }
        for (int j = 0; j < la; j++)
            for (int i = 0; i < lo; i++) {
                float[] p00 = pts[j * (lo + 1) + i], p10 = pts[j * (lo + 1) + i + 1], p01 = pts[(j + 1) * (lo + 1) + i],
                        p11 = pts[(j + 1) * (lo + 1) + i + 1];
                if (p00[2] + p10[2] + p01[2] + p11[2] < 0) continue; // the far side
                for (float[] q : new float[][]{p00, p10, p11, p00, p11, p01}) {
                    int c = (int) (q[5] * 255);
                    bb.addVertex(m, q[0], q[1], 0).setUv(q[3], q[4]).setColor(c, c, c, (int) (a * 255));
                }
            }
        BufferUploader.drawWithShader(bb.buildOrThrow());
        RenderSystem.enableCull();
    }

    /** A planet's map as a texture (equirectangular), filled in as the tiles of its globe come. */
    static final class Globe {
        static final int TW = 256, TH = 128;
        final Planet planet;
        final DynamicTexture tex = new DynamicTexture(TW, TH, false);
        final ResourceLocation id;
        long since, built;
        int have = -1;

        Globe(Planet p) {
            planet = p;
            id = DeepSpace.id("loading_globe_" + p.dimension().location().getPath());
            NativeImage img = tex.getPixels();
            if (img != null) {
                int c = abgr(p.water() ? 0x1E3F7A : 0x6E6A66);
                for (int y = 0; y < TH; y++) for (int x = 0; x < TW; x++) img.setPixelRGBA(x, y, c);
            }
            tex.upload();
            Minecraft.getInstance().getTextureManager().register(id, tex);
        }

        void close() {
            Minecraft.getInstance().getTextureManager().release(id);
        }

        /** Draws the tiles that have come since last time (a few times a second). */
        void refresh() {
            long now = Util.getMillis();
            if (now - built < 250) return;
            built = now;
            Minecraft mc = Minecraft.getInstance();
            var server = mc.getSingleplayerServer();
            Registry<Biome> biomes = server != null ? server.registryAccess().registryOrThrow(Registries.BIOME)
                    : mc.level != null ? mc.level.registryAccess().registryOrThrow(Registries.BIOME) : null;
            if (biomes == null) return;
            int n = PlanetTiles.tilesAround(planet, 0);
            PlanetTiles.Tile[] tiles = new PlanetTiles.Tile[n * (n / 2)];
            int count = 0;
            for (int tz = -n / 4; tz < n / 4; tz++)
                for (int tx = -n / 2; tx < n / 2; tx++) {
                    PlanetTiles.Tile t = server != null ? PlanetTiles.peek(new PlanetTiles.Key(planet.dimension(), 0, tx, tz))
                            : PlanetView.tile(planet, 0, tx, tz);
                    tiles[(tz + n / 4) * n + tx + n / 2] = t;
                    if (t != null) count++;
                }
            if (count == have) return;
            have = count;
            NativeImage img = tex.getPixels();
            if (img == null) return;
            int c = planet.circumference();
            double s = PlanetTiles.spacing(planet, 0), span = PlanetTiles.N * s;
            double sz = PlanetTiles.spacingZ(planet, 0), spanZ = PlanetTiles.N * sz;
            int sea = planet.water() ? planet.seaLevel() : Integer.MIN_VALUE;
            for (int py = 0; py < TH; py++)
                for (int px = 0; px < TW; px++) {
                    double x = ((px + 0.5) / TW - 0.5) * c, z = ((py + 0.5) / TH - 0.5) * planet.mapHeight();
                    int tx = (int) Math.floor(x / span), tz = (int) Math.floor(z / spanZ);
                    if (tz < -n / 4 || tz >= n / 4) continue;
                    PlanetTiles.Tile t = tiles[(tz + n / 4) * n + Math.floorMod(tx + n / 2, n)];
                    if (t == null) continue;
                    int i = Mth.clamp((int) Math.round((x - (double) tx * span) / s), 0, PlanetTiles.N);
                    int j = Mth.clamp((int) Math.round((z - (double) tz * spanZ) / sz), 0, PlanetTiles.N);
                    int idx = (j + PlanetTiles.APRON) * PlanetTiles.W + i + PlanetTiles.APRON;
                    Biome b = biomes.byId(t.biome()[idx]);
                    int rgb = PlanetColors.of(b, b == null ? null : biomes.getKey(b), t.height()[idx], sea, x, z);
                    img.setPixelRGBA(px, py, abgr(rgb));
                }
            tex.upload();
        }

        private static int abgr(int rgb) {
            return 0xFF000000 | (rgb & 0xFF) << 16 | (rgb & 0xFF00) | (rgb >> 16 & 0xFF);
        }
    }
}
