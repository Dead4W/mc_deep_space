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

    private static VertexBuffer dome, stars;

    /** Space directions → the viewer's world axes (identity in space). */
    static Matrix3d spaceToWorld(ClientLevel level, Vec3 cam) {
        Planet home = Planet.of(level.dimension());
        return home == null ? new Matrix3d() : home.frame(cam.x, cam.z).transpose();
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
        // sunrise / sunset glow, turned towards the sun
        float[] glow = level.effects().getSunriseColor(level.getTimeOfDay(partialTick), partialTick);
        if (glow != null && (sun.x * sun.x + sun.z * sun.z) > 1e-6) {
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
        float clear = 1 - level.getRainLevel(partialTick);
        // the sun: a body of its real size (≈ 0.5° from the Overworld; it grows as one flies closer), in a glow
        // its glare is what the eye sees of it: a white-hot disc, a bright core and a wide halo (all added to the sky)
        double ang = Math.min(Sun.angularRadius(eyeAt), Math.toRadians(80));
        float disc = (float) (100 * Math.tan(ang));
        float air = PlanetSky.skyLeft(level); // a hazy halo in the air, a tighter glare in space
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        RenderSystem.setShaderColor(1, 1, 1, 1);
        glow(ps, tess, sun, Math.max(disc * 40, 30), 1f, 0.88f, 0.66f, (0.10f + 0.12f * air) * clear);
        glow(ps, tess, sun, Math.max(disc * 9, 8), 1f, 0.94f, 0.80f, 0.55f * clear);
        glow(ps, tess, sun, Math.max(disc * 2.5f, 2.2f), 1f, 0.98f, 0.92f, 0.95f * clear);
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
        float bright = level.getStarBrightness(partialTick) * clear;
        if (bright > 0) {
            ps.pushPose();
            Matrix3d starsToWorld = new Matrix3d(toWorld); // fixed in space: the planet turns under them
            ps.mulPose(new Matrix4f().set3x3(PlanetView.f(starsToWorld)));
            RenderSystem.setShaderColor(bright, bright, bright, bright);
            FogRenderer.setupNoFog();
            stars.bind();
            stars.drawWithShader(ps.last().pose(), projection, GameRenderer.getPositionShader());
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

        // more stars than vanilla's 1500: there is no air to hide them in space
        RandomSource rnd = RandomSource.create(10842L);
        bb = tess.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        for (int j = 0; j < 4000; j++) {
            float x = rnd.nextFloat() * 2 - 1, y = rnd.nextFloat() * 2 - 1, z = rnd.nextFloat() * 2 - 1;
            float size = 0.1f + rnd.nextFloat() * rnd.nextFloat() * 0.18f;
            float l = Mth.lengthSquared(x, y, z);
            if (l <= 0.01f || l >= 1) continue;
            Vector3f v = new Vector3f(x, y, z).normalize(100);
            Quaternionf q = new Quaternionf().rotateTo(new Vector3f(0, 0, -1), v).rotateZ((float) (rnd.nextDouble() * Math.PI * 2));
            bb.addVertex(new Vector3f(v).add(new Vector3f(size, -size, 0).rotate(q)));
            bb.addVertex(new Vector3f(v).add(new Vector3f(size, size, 0).rotate(q)));
            bb.addVertex(new Vector3f(v).add(new Vector3f(-size, size, 0).rotate(q)));
            bb.addVertex(new Vector3f(v).add(new Vector3f(-size, -size, 0).rotate(q)));
        }
        stars = new VertexBuffer(VertexBuffer.Usage.STATIC);
        stars.bind();
        stars.upload(bb.buildOrThrow());
        VertexBuffer.unbind();
    }
}
