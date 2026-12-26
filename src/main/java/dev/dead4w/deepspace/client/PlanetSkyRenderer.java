package dev.dead4w.deepspace.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.Sun;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import org.joml.*;

import java.lang.Math;

/**
 * The sky of planets and space (PLAN.md 6.3): vanilla's dome and colours, but the sun and the stars stand where they
 * are in space ({@link Sun}), seen from the viewer's place on the planet. The Moon and other planets are not drawn
 * here: they are real globes ({@link PlanetView}), lit by the same sun, so their phases and eclipses come by themselves.
 */
public final class PlanetSkyRenderer {
    private PlanetSkyRenderer() {}

    /** The dome; the stars seen through air (to magnitude 6); the fainter ones and the Milky Way, seen from space. */
    private static VertexBuffer dome, stars, faintStars, screen;
    private static Vector3d pole, centre;
    /** Sky scattering and star glare shaders, registered by PlanetView. */
    static net.minecraft.client.renderer.ShaderInstance starShader, skyShader;

    /** Space directions → the viewer's world axes (identity in space). */
    static Matrix3d spaceToWorld(ClientLevel level, Vec3 cam) {
        Planet home = Planet.of(level.dimension());
        return home == null ? new Matrix3d() : SkyEase.frame(level, home, cam).transpose();
    }

    /** The local sun, as a direction in the viewer's world. */
    public static Vector3d sunHere(ClientLevel level, Vec3 cam) {
        return spaceToWorld(level, cam).transform(Sun.dirFrom(PlanetView.eye(level, cam).space()));
    }

    public static boolean render(ClientLevel level, float partialTick, Matrix4f modelView, Camera camera, Matrix4f projection,
                                 boolean isFoggy, Runnable setupFog) {
        setupFog.run();
        if (isFoggy) return true;
        FogType fluid = camera.getFluidInCamera();
        if (fluid == FogType.POWDER_SNOW || fluid == FogType.LAVA) return true;
        if (camera.getEntity() instanceof LivingEntity le && (le.hasEffect(MobEffects.BLINDNESS) || le.hasEffect(MobEffects.DARKNESS)))
            return true;
        if (dome == null) build();
        Vec3 cam = camera.getPosition();
        Tesselator tess = Tesselator.getInstance();
        PoseStack ps = new PoseStack();
        ps.mulPose(modelView);

        // dome in the sky colour (fogged to the horizon colour by the position shader, as in vanilla)
        Vec3 sky = level.getSkyColor(cam, partialTick);
        FogRenderer.levelFogColor();
        RenderSystem.depthMask(false);
        RenderSystem.setShader(GameRenderer::getPositionShader);
        RenderSystem.setShaderColor((float) sky.x, (float) sky.y, (float) sky.z, 1);
        dome.bind();
        dome.drawWithShader(ps.last().pose(), projection, RenderSystem.getShader());
        VertexBuffer.unbind();
        RenderSystem.enableBlend();

        Matrix3d toWorld = spaceToWorld(level, cam);
        Vector3d eyeAt = PlanetView.eye(level, cam).space();
        Vector3d sun = toWorld.transform(Sun.dirFrom(eyeAt));
        float clear = 1 - level.getRainLevel(partialTick);
        float air = PlanetSky.skyLeft(level);
        float vis = PlanetSky.sunVisible(level);
        float bright = level.getStarBrightness(partialTick) * clear;
        boolean earth = Planet.of(level.dimension()) == Planet.OVERWORLD;
        if (skyShader != null && ((earth && air > 0) || bright > 0)) {
            Vector3d north = toWorld.transform(new Vector3d(pole));
            Vector3d core = toWorld.transform(new Vector3d(centre));
            skyShader.safeGetUniform("Pole").set((float) north.x, (float) north.y, (float) north.z);
            skyShader.safeGetUniform("Centre").set((float) core.x, (float) core.y, (float) core.z);
            skyShader.safeGetUniform("SunDir").set((float) sun.x, (float) sun.y, (float) sun.z);
            skyShader.safeGetUniform("Conditions").set(earth ? air : 0f, clear, Math.min(1f, bright * 2), vis);
            RenderSystem.blendFunc(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
            screen.bind();
            screen.drawWithShader(ps.last().pose(), projection, skyShader);
            VertexBuffer.unbind();
            RenderSystem.defaultBlendFunc();
        }
        // sunrise / sunset glow, turned towards the sun
        float[] glow = level.effects().getSunriseColor(level.getTimeOfDay(partialTick), partialTick);
        if ((!earth || skyShader == null) && glow != null && (sun.x * sun.x + sun.z * sun.z) > 1e-6) {
            RenderSystem.setShader(GameRenderer::getPositionColorShader);
            RenderSystem.setShaderColor(1, 1, 1, 1);
            ps.pushPose();
            // vanilla's fan points west (-x): turn -x onto the sun's bearing
            ps.mulPose(new Quaternionf().rotateY((float) Math.atan2(sun.z, -sun.x)));
            ps.mulPose(com.mojang.math.Axis.XP.rotationDegrees(90));
            ps.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(90));
            Matrix4f m = ps.last().pose();
            BufferBuilder bb = tess.begin(VertexFormat.Mode.TRIANGLE_FAN, DefaultVertexFormat.POSITION_COLOR);
            bb.addVertex(m, 0, 100, 0).setColor(glow[0], glow[1], glow[2], glow[3]);
            for (int j = 0; j <= 16; j++) {
                float a = j * (float) (Math.PI * 2) / 16f, s = Mth.sin(a), c = Mth.cos(a);
                bb.addVertex(m, s * 120, c * 120, -c * 40 * glow[3]).setColor(glow[0], glow[1], glow[2], 0);
            }
            BufferUploader.drawWithShader(bb.buildOrThrow());
            ps.popPose();
        }

        RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE,
                GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO);
        // the sun: a body of its real size (≈ 0.5° from the Overworld; it grows as one flies closer), in a glow
        // its glare is what the eye sees of it: a white-hot disc, a bright core and a wide halo (all added to the sky)
        double ang = Math.min(Sun.angularRadius(eyeAt), Math.toRadians(80));
        float disc = (float) (100 * Math.tan(ang));
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        // in a solar eclipse the glare goes with the hidden disc (the Moon itself is drawn over the disc after the
        // sky, PlanetView), and at totality the corona is left: a pale ring a few sun radii wide
        float glare = vis * vis;
        glow(ps, tess, sun, Math.max(disc * 40, 30), 1f, 0.88f, 0.66f, (0.10f + 0.12f * air) * clear * glare);
        glow(ps, tess, sun, Math.max(disc * 9, 8), 1f, 0.94f, 0.80f, 0.55f * clear * glare);
        glow(ps, tess, sun, Math.max(disc * 2.5f, 2.2f), 1f, 0.98f, 0.92f, 0.95f * clear * vis);
        if (vis < 0.2f) glow(ps, tess, sun, Math.max(disc * 3.5f, 2.2f), 0.85f, 0.9f, 1f, 0.6f * clear * (1 - vis / 0.2f));
        disc(ps, tess, sun, Math.max(disc, 0.6f), clear);

        // planets too far for a globe (PlanetView.TINY): points of light, as Mars from the Overworld
        RenderSystem.setShader(GameRenderer::getPositionShader);
        for (Planet p : PlanetView.planets(level)) {
            if (p == Planet.of(level.dimension())) continue;
            double d = eyeAt.distance(p.center());
            if (p.radius() >= d * PlanetView.TINY) continue;
            Vector3d to = toWorld.transform(new Vector3d(p.center()).sub(eyeAt).div(d));
            float lit = (float) Math.max(0.25, 0.5 + 0.5 * Sun.dirFrom(p.center()).dot(new Vector3d(eyeAt).sub(p.center()).div(d)));
            int c = p.water() ? 0x9DB8FF : p.air() > 0 ? 0xFFA27A : 0xE6E6E6;
            RenderSystem.setShaderColor((c >> 16 & 255) / 255f * lit, (c >> 8 & 255) / 255f * lit, (c & 255) / 255f * lit, clear);
            quad(ps, tess, to, (float) Math.max(100 * p.radius() / d, 0.12), 1, false);
        }

        // the stars: fixed in space, turning with the sun
        // through air the ones a dark night shows (to magnitude 6), a little dimmed, and a hint of the Milky Way; above
        // it all of them. Vanilla's star brightness is at most 0.5 at night (1 in space, ClientLevelSkyMixin): 0.5 is full
        if (bright > 0) {
            ps.pushPose();
            Matrix3d starsToWorld = new Matrix3d(toWorld); // fixed in space: the planet turns under them
            ps.mulPose(new Matrix4f().set3x3(PlanetView.f(starsToWorld)));
            FogRenderer.setupNoFog();
            var shader = starShader != null ? starShader : GameRenderer.getPositionColorShader();
            if (starShader != null) {
                // the sun's glare outshines the stars round it: gone in its core, back past its halo
                Vector3d s = starsToWorld.transformTranspose(new Vector3d(sun));
                starShader.safeGetUniform("SunDir").set((float) s.x, (float) s.y, (float) s.z);
                double core = Math.atan(Math.max(disc * 9, 8) / 100.0), halo = Math.atan(Math.max(disc * 40, 30) / 100.0);
                starShader.safeGetUniform("Glare").set(glare * clear, (float) core, (float) (halo * 1.5));
            }
            float vac = 1 - air;
            float night = Math.min(1, bright * 2);
            RenderSystem.setShaderColor(1, 1, 1, night * (1 - 0.2f * air));
            stars.bind();
            stars.drawWithShader(ps.last().pose(), projection, shader);
            float faint = night * (0.3f + 0.7f * vac * vac);
            if (faint > 0.01f) {
                RenderSystem.setShaderColor(1, 1, 1, faint);
                faintStars.bind();
                faintStars.drawWithShader(ps.last().pose(), projection, shader);
            }
            VertexBuffer.unbind();
            setupFog.run();
            ps.popPose();
        }
        RenderSystem.setShaderColor(1, 1, 1, 1);
        RenderSystem.disableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.depthMask(true);
        return true;
    }

    /** A round glow of radius {@code s} at distance 100 in direction {@code dir}: full at the centre, none at the rim. */
    private static void glow(PoseStack ps, Tesselator tess, Vector3d dir, float s, float r, float g, float b, float alpha) {
        ps.pushPose();
        ps.mulPose(new Quaternionf().rotationTo(0, 1, 0, (float) dir.x, (float) dir.y, (float) dir.z));
        Matrix4f m = ps.last().pose();
        BufferBuilder bb = tess.begin(VertexFormat.Mode.TRIANGLE_FAN, DefaultVertexFormat.POSITION_COLOR);
        bb.addVertex(m, 0, 100, 0).setColor(r, g, b, alpha);
        int rings = 3;
        for (int k = 0; k <= 32; k++) {
            float t = k * Mth.TWO_PI / 32;
            bb.addVertex(m, Mth.cos(t) * s, 100, Mth.sin(t) * s).setColor(r, g, b, 0);
        }
        BufferUploader.drawWithShader(bb.buildOrThrow());
        // a tighter, brighter centre in the same colour: the sum is a soft peak, not a cone
        for (int i = 1; i <= rings; i++) {
            float f = (float) Math.pow(0.4, i);
            bb = tess.begin(VertexFormat.Mode.TRIANGLE_FAN, DefaultVertexFormat.POSITION_COLOR);
            bb.addVertex(m, 0, 100, 0).setColor(r, g, b, alpha * 0.5f);
            for (int k = 0; k <= 32; k++) {
                float t = k * Mth.TWO_PI / 32;
                bb.addVertex(m, Mth.cos(t) * s * f, 100, Mth.sin(t) * s * f).setColor(r, g, b, 0);
            }
            BufferUploader.drawWithShader(bb.buildOrThrow());
        }
        ps.popPose();
    }

    /** The sun's disc: solid, with a thin soft rim. */
    private static void disc(PoseStack ps, Tesselator tess, Vector3d dir, float s, float alpha) {
        ps.pushPose();
        ps.mulPose(new Quaternionf().rotationTo(0, 1, 0, (float) dir.x, (float) dir.y, (float) dir.z));
        Matrix4f m = ps.last().pose();
        BufferBuilder bb = tess.begin(VertexFormat.Mode.TRIANGLE_FAN, DefaultVertexFormat.POSITION_COLOR);
        bb.addVertex(m, 0, 100, 0).setColor(1f, 1f, 1f, alpha);
        for (int k = 0; k <= 48; k++) {
            float t = k * Mth.TWO_PI / 48;
            bb.addVertex(m, Mth.cos(t) * s, 100, Mth.sin(t) * s).setColor(1f, 1f, 0.96f, alpha);
        }
        BufferUploader.drawWithShader(bb.buildOrThrow());
        bb = tess.begin(VertexFormat.Mode.TRIANGLE_STRIP, DefaultVertexFormat.POSITION_COLOR);
        for (int k = 0; k <= 48; k++) {
            float t = k * Mth.TWO_PI / 48, c = Mth.cos(t), sn = Mth.sin(t);
            bb.addVertex(m, c * s, 100, sn * s).setColor(1f, 0.97f, 0.9f, alpha);
            bb.addVertex(m, c * s * 1.25f, 100, sn * s * 1.25f).setColor(1f, 0.9f, 0.7f, 0);
        }
        BufferUploader.drawWithShader(bb.buildOrThrow());
        ps.popPose();
    }

    /** A square of half-size {@code s} at distance 100 in direction {@code dir} (textured or plain). */
    private static void quad(PoseStack ps, Tesselator tess, Vector3d dir, float s, float alpha, boolean tex) {
        ps.pushPose();
        ps.mulPose(new Quaternionf().rotationTo(0, 1, 0, (float) dir.x, (float) dir.y, (float) dir.z));
        Matrix4f m = ps.last().pose();
        if (tex) RenderSystem.setShaderColor(1, 1, 1, alpha);
        BufferBuilder bb = tess.begin(VertexFormat.Mode.QUADS, tex ? DefaultVertexFormat.POSITION_TEX : DefaultVertexFormat.POSITION);
        if (tex) {
            bb.addVertex(m, -s, 100, -s).setUv(0, 0);
            bb.addVertex(m, s, 100, -s).setUv(1, 0);
            bb.addVertex(m, s, 100, s).setUv(1, 1);
            bb.addVertex(m, -s, 100, s).setUv(0, 1);
        } else {
            bb.addVertex(m, -s, 100, -s);
            bb.addVertex(m, s, 100, -s);
            bb.addVertex(m, s, 100, s);
            bb.addVertex(m, -s, 100, s);
        }
        BufferUploader.drawWithShader(bb.buildOrThrow());
        ps.popPose();
    }

    private static void build() {
        Tesselator tess = Tesselator.getInstance();
        BufferBuilder bb = tess.begin(VertexFormat.Mode.TRIANGLE_FAN, DefaultVertexFormat.POSITION);
        bb.addVertex(0, 16, 0);
        for (int i = -180; i <= 180; i += 45)
            bb.addVertex(512 * Mth.cos(i * Mth.DEG_TO_RAD), 16, 512 * Mth.sin(i * Mth.DEG_TO_RAD));
        dome = new VertexBuffer(VertexBuffer.Usage.STATIC);
        dome.bind();
        dome.upload(bb.buildOrThrow());

        bb = tess.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        bb.addVertex(-1, -1, 0);
        bb.addVertex(1, -1, 0);
        bb.addVertex(1, 1, 0);
        bb.addVertex(-1, 1, 0);
        screen = new VertexBuffer(VertexBuffer.Usage.STATIC);
        screen.bind();
        screen.upload(bb.buildOrThrow());

        // the stars, in space axes (the ecliptic: Orbit.direction), as a real sky has them: many more faint than
        // bright (≈ 2.8 times as many per magnitude), coloured by temperature, round soft points, the fainter ones
        // crowding into the Milky Way along the galactic plane
        RandomSource rnd = RandomSource.create(10842L);
        pole = dev.dead4w.deepspace.planet.Orbit.direction(Math.toRadians(180.02), Math.toRadians(29.81));
        centre = dev.dead4w.deepspace.planet.Orbit.direction(Math.toRadians(266.84), Math.toRadians(-5.54));
        centre.sub(new Vector3d(pole).mul(centre.dot(pole))).normalize();
        Vector3d side = new Vector3d(pole).cross(centre);
        BufferBuilder near = tess.begin(VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        ByteBufferBuilder farBytes = new ByteBufferBuilder(1 << 22);
        BufferBuilder far = new BufferBuilder(farBytes, VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
        // the field: to magnitude 7.5, a third of them leaning to the galactic plane
        for (int j = 0; j < 22000; j++) {
            double m = Math.max(-1.5, 7.5 + Math.log10(Math.max(1e-9, rnd.nextDouble())) / 0.45);
            Vector3d d = rnd.nextFloat() < 0.33f ? galactic(rnd, pole, centre, side, 14) : uniform(rnd);
            star(m < 6 ? near : far, rnd, d, m);
        }
        // the Milky Way: a haze of very faint stars, thickest towards the centre (Sagittarius)
        for (int j = 0; j < 30000; j++) {
            Vector3d d = galactic(rnd, pole, centre, side, 5);
            star(far, rnd, d, 7.2 + rnd.nextDouble() * 1.5);
        }
        stars = new VertexBuffer(VertexBuffer.Usage.STATIC);
        stars.bind();
        stars.upload(near.buildOrThrow());
        faintStars = new VertexBuffer(VertexBuffer.Usage.STATIC);
        faintStars.bind();
        faintStars.upload(far.buildOrThrow());
        farBytes.close();
        VertexBuffer.unbind();
    }

    private static Vector3d uniform(RandomSource rnd) {
        double z = rnd.nextDouble() * 2 - 1, a = rnd.nextDouble() * Math.PI * 2, r = Math.sqrt(1 - z * z);
        return new Vector3d(r * Math.cos(a), z, r * Math.sin(a));
    }

    /** A direction near the galactic plane (latitude spread {@code sigma}°), denser towards the galactic centre. */
    private static Vector3d galactic(RandomSource rnd, Vector3d pole, Vector3d centre, Vector3d side, double sigma) {
        double l;
        do l = (rnd.nextDouble() * 2 - 1) * Math.PI;
        while (rnd.nextDouble() * 3.5 > 1 + 2.5 * Math.exp(-l * l / (0.6 * 0.6)));
        // the bulge is thicker
        double s = Math.toRadians(sigma) * (1 + 1.2 * Math.exp(-l * l / (0.35 * 0.35)));
        double b = Mth.clamp(rnd.nextGaussian() * s, -Math.PI / 2, Math.PI / 2);
        return new Vector3d(centre).mul(Math.cos(b) * Math.cos(l)).add(new Vector3d(side).mul(Math.cos(b) * Math.sin(l)))
                .add(new Vector3d(pole).mul(Math.sin(b)));
    }

    /**
     * One star of magnitude {@code m} at distance 100: a soft round point (a hexagon, full at the centre, none at
     * the rim), about a pixel and a half for the faint ones, with a small halo for the brightest.
     */
    private static void star(BufferBuilder bb, RandomSource rnd, Vector3d dir, double m) {
        float i = (float) Mth.clamp(Math.pow(10, -0.12 * (m - 1)), 0.08, 1); // mag 6 ≈ 0.25, 4 ≈ 0.45, 2 ≈ 0.75
        float r = (float) (0.15 + 0.07 * Math.max(0, 2.5 - m));
        // colour index B-V (most stars are yellowish-white, a few blue, some orange), softened: the eye sees
        // little colour in faint light
        double bv = Mth.clamp(0.65 + rnd.nextGaussian() * 0.45, -0.3, 1.9);
        float[] c = colour(bv);
        float sat = (float) Mth.clamp(0.35 + 0.15 * (4 - m), 0.25, 0.8);
        float cr = 1 + (c[0] - 1) * sat, cg = 1 + (c[1] - 1) * sat, cb = 1 + (c[2] - 1) * sat;
        Vector3f at = new Vector3f((float) dir.x, (float) dir.y, (float) dir.z).normalize(100);
        Vector3f u = new Vector3f(at).cross(Math.abs(dir.y) < 0.9 ? new Vector3f(0, 1, 0) : new Vector3f(1, 0, 0)).normalize();
        Vector3f w = new Vector3f(at).cross(u).normalize();
        // the faint ones (most of them) as diamonds: at a pixel or two no one sees the corners
        int sides = m < 3 ? 6 : 4;
        polygon(bb, at, u, w, sides, r, cr, cg, cb, i);
        if (m < 1) polygon(bb, at, u, w, 6, r * 3.5f, cr, cg, cb, i * 0.18f);
    }

    private static void polygon(BufferBuilder bb, Vector3f at, Vector3f u, Vector3f w, int n, float r, float cr, float cg, float cb, float a) {
        for (int k = 0; k < n; k++) {
            // clockwise in (u, w): u × w points away from the viewer, so this way round faces them (culling is on)
            double t0 = (k + 1) * 2 * Math.PI / n, t1 = k * 2 * Math.PI / n;
            bb.addVertex(at.x, at.y, at.z).setColor(cr, cg, cb, a);
            bb.addVertex(at.x + r * (float) (u.x * Math.cos(t0) + w.x * Math.sin(t0)), at.y + r * (float) (u.y * Math.cos(t0) + w.y * Math.sin(t0)),
                    at.z + r * (float) (u.z * Math.cos(t0) + w.z * Math.sin(t0))).setColor(cr, cg, cb, 0);
            bb.addVertex(at.x + r * (float) (u.x * Math.cos(t1) + w.x * Math.sin(t1)), at.y + r * (float) (u.y * Math.cos(t1) + w.y * Math.sin(t1)),
                    at.z + r * (float) (u.z * Math.cos(t1) + w.z * Math.sin(t1))).setColor(cr, cg, cb, 0);
        }
    }

    /** A star's colour from its B-V index: blue-white (-0.3) through white and yellow to orange-red (1.9). */
    private static float[] colour(double bv) {
        double[][] k = {{-0.3, 0.62, 0.72, 1.0}, {0.0, 0.80, 0.86, 1.0}, {0.4, 1.0, 0.98, 0.95}, {0.65, 1.0, 0.94, 0.82},
                {1.0, 1.0, 0.85, 0.65}, {1.4, 1.0, 0.74, 0.48}, {1.9, 1.0, 0.62, 0.38}};
        for (int j = 1; j < k.length; j++)
            if (bv <= k[j][0]) {
                double f = (bv - k[j - 1][0]) / (k[j][0] - k[j - 1][0]);
                return new float[]{(float) Mth.lerp(f, k[j - 1][1], k[j][1]), (float) Mth.lerp(f, k[j - 1][2], k[j][2]),
                        (float) Mth.lerp(f, k[j - 1][3], k[j][3])};
            }
        return new float[]{1, 0.62f, 0.38f};
    }
}
