package dev.dead4w.deepspace.client;

import net.neoforged.bus.api.IEventBus;

/** Client-only mod-bus setup; called from {@link dev.dead4w.deepspace.DeepSpace} only on the client dist. */
public final class DeepSpaceClient {
    private DeepSpaceClient() {}

    public static void init(IEventBus modBus) {
        FreeLook.init(modBus);
        FlightControls.init(modBus);
        modBus.addListener(PlanetView::shaders);
        Clouds.initDepth();
        modBus.addListener(Clouds::shaders);
        modBus.addListener(PlanetSky::effects);
        modBus.addListener(dev.dead4w.deepspace.client.map.MapKeys::register);
        modBus.addListener(dev.dead4w.deepspace.client.map.SpaceMinimap::register);
        if (net.neoforged.fml.ModList.get().isLoaded("journeymap"))
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(dev.dead4w.deepspace.compat.JourneyMapCompat::opening);
    }
}
