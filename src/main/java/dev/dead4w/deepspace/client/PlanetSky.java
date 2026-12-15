package dev.dead4w.deepspace.client;

import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.Transfer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import org.joml.Matrix4f;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterDimensionSpecialEffectsEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

/** Sky by height (PLAN.md 6.3, S5): the sky darkens and the stars come out as the air thins; black in space. */
@EventBusSubscriber(modid = DeepSpace.MOD_ID, value = Dist.CLIENT)
public final class PlanetSky {
    private PlanetSky() {}

    /** How much of the normal sky colour is left at the camera: 1 low down, 0 in space. */
    public static float skyLeft(Level level) {
        if (dev.dead4w.deepspace.planet.Space.is(level.dimension())) return 0;
        Planet p = Planet.of(level.dimension());
        if (p == null) return 1;
        double y = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().y;
        return (float) Math.min(1, Math.sqrt(dev.dead4w.deepspace.planet.Air.thinning(p, y) * p.air()));
    }

    private static double eclipseAt = Double.NaN;
    private static float eclipseSun = 1;

    /** Share of the sun's disc the camera sees now (less in a solar eclipse); once per frame. */
    public static float sunVisible(Level level) {
        double t = Planet.time();
        if (t != eclipseAt) {
            eclipseAt = t;
            var cam = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
            var eye = PlanetView.eye((net.minecraft.client.multiplayer.ClientLevel) level, cam);
            eclipseSun = (float) dev.dead4w.deepspace.planet.Sun.visible(eye.space(), eye.home());
        }
        return eclipseSun;
    }

    /**
     * Daylight left in an eclipse: the eye hardly notices a partial one; only the last few per cent of the sun's disc
     * going makes dusk, and totality is night with stars.
     */
    public static float daylight(Level level) {
        float v = sunVisible(level);
        return v >= 0.15f ? 1 : 0.03f + 0.97f * (v / 0.15f) * (v / 0.15f);
    }

    /** Vanilla terrain fog matched to the far planet's haze (the chunks' edge must not show a wall of fog). */
    @SubscribeEvent
    static void fog(ViewportEvent.RenderFog e) {
        if (e.getMode() != FogRenderer.FogMode.FOG_TERRAIN || e.getType() != FogType.NONE) return;
        var player = Minecraft.getInstance().player;
        if (player == null || player.hasEffect(MobEffects.BLINDNESS) || player.hasEffect(MobEffects.DARKNESS)) return;
        float[] f = PlanetView.fogHere();
        if (f == null) return;
        e.setNearPlaneDistance(f[0]);
        e.setFarPlaneDistance(f[1]);
        e.setCanceled(true);
    }

    @SubscribeEvent
    static void fogColor(ViewportEvent.ComputeFogColor e) {
        var level = Minecraft.getInstance().level;
        if (level == null || e.getCamera().getFluidInCamera() != FogType.NONE) return;
        float k = skyLeft(level);
        if (k >= 1) return;
        e.setRed(e.getRed() * k);
        e.setGreen(e.getGreen() * k);
        e.setBlue(e.getBlue() * k);
    }

    /** Our sky ({@link PlanetSkyRenderer}) for the Overworld, Moon/Mars ({@code deep_space:planet}, no clouds) and space. */
    public static void effects(RegisterDimensionSpecialEffectsEvent e) {
        e.register(BuiltinDimensionTypes.OVERWORLD_EFFECTS, new DimensionSpecialEffects.OverworldEffects() {
            /** Not vanilla's clouds: ours, 3 000 blocks up ({@link Clouds}). */
            @Override
            public float getCloudHeight() {
                return Float.NaN;
            }

            @Override
            public boolean renderSky(ClientLevel level, int ticks, float partialTick, Matrix4f modelView, Camera camera,
                                     Matrix4f projection, boolean isFoggy, Runnable setupFog) {
                return PlanetSkyRenderer.render(level, partialTick, modelView, camera, projection, isFoggy, setupFog);
            }
        });
        e.register(DeepSpace.id("planet"), new DimensionSpecialEffects(Float.NaN, true, DimensionSpecialEffects.SkyType.NORMAL, false, false) {
            @Override
            public Vec3 getBrightnessDependentFogColor(Vec3 color, float brightness) {
                return color.multiply(brightness * 0.94F + 0.06F, brightness * 0.94F + 0.06F, brightness * 0.91F + 0.09F);
            }

            @Override
            public boolean isFoggyAt(int x, int y) {
                return false;
            }

            @Override
            public boolean renderSky(ClientLevel level, int ticks, float partialTick, Matrix4f modelView, Camera camera,
                                     Matrix4f projection, boolean isFoggy, Runnable setupFog) {
                return PlanetSkyRenderer.render(level, partialTick, modelView, camera, projection, isFoggy, setupFog);
            }
        });
        e.register(DeepSpace.id("space"), new DimensionSpecialEffects(Float.NaN, false, DimensionSpecialEffects.SkyType.NORMAL, false, false) {
            @Override
            public Vec3 getBrightnessDependentFogColor(Vec3 color, float brightness) {
                return Vec3.ZERO;
            }

            @Override
            public boolean isFoggyAt(int x, int y) {
                return false;
            }

            @Override
            public boolean renderSky(ClientLevel level, int ticks, float partialTick, Matrix4f modelView, Camera camera,
                                     Matrix4f projection, boolean isFoggy, Runnable setupFog) {
                return PlanetSkyRenderer.render(level, partialTick, modelView, camera, projection, isFoggy, setupFog);
            }
        });
    }
}
