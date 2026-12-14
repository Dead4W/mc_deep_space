package dev.dead4w.deepspace.dh;

import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.methods.events.DhApiEventRegister;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiLevelLoadEvent;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiEventParam;
import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.planet.Planet;
import net.minecraft.server.level.ServerLevel;

/**
 * Distant Horizons on our planets: our LOD generator ({@link PlanetLodGenerator}) for every planet level DH loads on
 * the server side; on the client, the curvature of DH's far terrain follows the planet you are on
 * ({@link DhCurvature}).
 */
public final class DhCompat {
    private DhCompat() {}

    public static void init() {
        DhApiEventRegister.on(DhApiLevelLoadEvent.class, new DhApiLevelLoadEvent() {
            @Override
            public void onLevelLoad(DhApiEventParam<EventParam> event) {
                var wrapper = event.value.levelWrapper;
                if (!(wrapper.getWrappedMcObject() instanceof ServerLevel level)) return;
                Planet planet = Planet.of(level.dimension());
                if (planet == null) return;
                var result = DhApi.worldGenOverrides.registerWorldGeneratorOverride(wrapper, new PlanetLodGenerator(wrapper, level, planet));
                if (result.success) {
                    // our generator samples on DH's own threads, not the server's: a busy server is no reason to wait
                    // (DH pauses its world gen whenever the server falls behind; not saved to the user's config)
                    try {
                        com.seibel.distanthorizons.core.config.Config.Common.WorldGenerator.limitIfServerUnhealthy
                                .setApiValue(false, DeepSpace.MOD_ID);
                    } catch (Throwable t) {
                        DeepSpace.LOG.warn("Distant Horizons: could not keep world gen running on a busy server", t);
                    }
                }
                if (result.success) DeepSpace.LOG.info("Distant Horizons: planet LOD generator for {}", level.dimension().location());
                else DeepSpace.LOG.warn("Distant Horizons: could not set the planet LOD generator for {}: {}",
                        level.dimension().location(), result.message);
            }
        });
    }
}
