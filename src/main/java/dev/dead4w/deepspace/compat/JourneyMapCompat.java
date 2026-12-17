package dev.dead4w.deepspace.compat;

import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.client.map.PlayerPath;
import dev.dead4w.deepspace.client.map.SystemMapScreen;
import dev.dead4w.deepspace.planet.Space;
import java.util.HashSet;
import java.util.Set;
import journeymap.api.v2.client.IClientAPI;
import journeymap.api.v2.client.IClientPlugin;
import journeymap.api.v2.common.JourneyMapPlugin;
import journeymap.api.v2.client.display.Context;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;

/**
 * JourneyMap in space: a map of chunks shows nothing there (space is empty, and cut into sectors). So in space its
 * minimap is put away (the space minimap takes its corner) and its sectors are not mapped; its full screen map
 * opens the map of the solar system instead. On the planets it works as usual. Loaded only with JourneyMap.
 */
@JourneyMapPlugin(apiVersion = IClientAPI.API_VERSION)
public final class JourneyMapCompat implements IClientPlugin {
    private static @Nullable IClientAPI api;
    /** We put its minimap away (and give it back on leaving space). */
    private static boolean hidden;
    private static final Set<ResourceKey<Level>> UNMAPPED = new HashSet<>();

    @Override
    public String getModId() {
        return DeepSpace.MOD_ID;
    }

    @Override
    public void initialize(IClientAPI a) {
        api = a;
        NeoForge.EVENT_BUS.addListener(JourneyMapCompat::tick);
    }

    private static void tick(ClientTickEvent.Post e) {
        IClientAPI a = api;
        if (a == null) return;
        var level = Minecraft.getInstance().level;
        ResourceKey<Level> dim = level == null ? null : level.dimension();
        boolean space = Space.is(dim);
        try {
            if (space && !hidden && a.minimapEnabled()) {
                a.toggleMinimap(false);
                hidden = true;
            } else if (!space && hidden) {
                a.toggleMinimap(true);
                hidden = false;
            }
            if (space && UNMAPPED.add(dim)) {
                for (Context.MapType t : Context.MapType.values()) a.disableFeature(dim, t, true);
            }
        } catch (RuntimeException ex) {
            DeepSpace.LOG.debug("JourneyMap refused", ex);
        }
        if (level == null) UNMAPPED.clear();
    }

    /** NeoForge bus: JourneyMap's full screen map, opened in space, is the map of the solar system. */
    public static void opening(ScreenEvent.Opening e) {
        var s = e.getNewScreen();
        if (s != null && s.getClass().getName().equals("journeymap.client.ui.fullscreen.Fullscreen") && PlayerPath.inSpace())
            e.setNewScreen(new SystemMapScreen());
    }
}
