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
 * planet's (Overworld ≈ 38, Mars ≈ 76, Moon ≈ 153). DH accepts no ratio under 50; {@code DhCurvatureMixin} lets ours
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

    public static int ratio(Planet p) {
        return Math.max(1, (int) Math.round(EARTH_M / p.radius()));
    }

    @SubscribeEvent
    static void tick(ClientTickEvent.Post e) {
        var level = Minecraft.getInstance().level;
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
