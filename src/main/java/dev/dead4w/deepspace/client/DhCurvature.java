package dev.dead4w.deepspace.client;

import com.seibel.distanthorizons.api.DhApi;
import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.Space;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Distant Horizons bends its far terrain down by the Earth's curvature divided by a ratio (1 = the real Earth); our
 * planets are much smaller, so on each planet the ratio is set to the planet's own size: Earth's radius over the
 * planet's map (Overworld ≈ 38, Mars ≈ 72, Moon ≈ 140). DH accepts no ratio under 50; {@code DhCurvatureMixin} lets ours
 * through. In space the curvature is off (no terrain there), elsewhere the player's own setting is back.
 */
@EventBusSubscriber(modid = DeepSpace.MOD_ID, value = Dist.CLIENT)
public final class DhCurvature {
    private DhCurvature() {}

    /** Earth's radius in metres: DH's ratio 1. */
    static final double EARTH_M = 6_371_000;
    private static ResourceKey<Level> applied;

    /** Whether DH draws its far terrain now. */
    public static boolean rendering() {
        var configs = DhApi.Delayed.configs;
        return configs != null && Boolean.TRUE.equals(configs.graphics().renderingEnabled().getValue());
    }

    /** How far DH draws, in blocks (0 when unknown). */
    public static double radius() {
        var configs = DhApi.Delayed.configs;
        Integer chunks = configs == null ? null : configs.graphics().chunkRenderDistance().getValue();
        return chunks == null ? 0 : chunks * 16.0;
    }

    public static int ratio(Planet p) {
        return Math.max(1, (int) Math.round(EARTH_M / p.mapRadius()));
    }

    /** Whether DH's fog is switched off by us now. */
    private static boolean fogOff;

    /**
     * High up the air is thin and the fog colour goes black with the sky ({@link PlanetSky}): DH's far fog would
     * darken its whole circle of ground seen from above. Off while less than a third of the air is left; the
     * player's own setting back below.
     */
    private static void fog(@org.jetbrains.annotations.Nullable Level level) {
        var configs = DhApi.Delayed.configs;
        if (configs == null) return;
        boolean off = level != null && Planet.of(level.dimension()) != null && PlanetSky.skyLeft(level) < 0.33f;
        if (off == fogOff) return;
        var v = configs.graphics().fog().enableDhFog();
        if (off) v.setValue(false);
        else v.clearValue();
        fogOff = off;
    }

    private static boolean noClouds;

    @SubscribeEvent
    static void tick(ClientTickEvent.Post e) {
        var level = Minecraft.getInstance().level;
        if (!noClouds && DhApi.Delayed.configs != null) {
            // DH's own clouds (a few hundred blocks up): ours are 3 000 blocks up (Clouds)
            com.seibel.distanthorizons.core.config.Config.Client.Advanced.Graphics.GenericRendering.enableCloudRendering
                    .setApiValue(false, DeepSpace.MOD_ID);
            noClouds = true;
        }
        fog(level);
        ResourceKey<Level> dim = level == null ? null : level.dimension();
        if (dim == applied) return;
        var configs = DhApi.Delayed.configs;
        if (configs == null) return; // DH not up yet
        var value = configs.graphics().earthCurvatureRatio();
        Planet p = dim == null ? null : Planet.of(dim);
        if (p != null) value.setValue(ratio(p));
        else if (dim != null && Space.is(dim)) value.setValue(0);
        else value.clearValue();
        applied = dim;
        if (dim != null) DeepSpace.LOG.info("Distant Horizons curvature ratio for {}: {}", dim.location(), value.getValue());
    }
}
