package dev.dead4w.deepspace.client.map;

import com.mojang.blaze3d.platform.InputConstants;
import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import org.lwjgl.glfw.GLFW;

/** M: the map of the solar system; the space minimap on and off. */
@EventBusSubscriber(modid = DeepSpace.MOD_ID, value = Dist.CLIENT)
public final class MapKeys {
    private MapKeys() {}

    private static final String CATEGORY = "key.categories.deep_space";
    public static final KeyMapping MAP = new KeyMapping("key.deep_space.system_map", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_M, CATEGORY);
    public static final KeyMapping MINIMAP = new KeyMapping("key.deep_space.space_minimap", KeyConflictContext.IN_GAME,
            InputConstants.UNKNOWN, CATEGORY);

    /** Mod bus. */
    public static void register(RegisterKeyMappingsEvent e) {
        e.register(MAP);
        e.register(MINIMAP);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        while (MAP.consumeClick()) if (mc.screen == null && mc.player != null) mc.setScreen(new SystemMapScreen());
        while (MINIMAP.consumeClick()) SpaceMinimap.shown = !SpaceMinimap.shown;
    }
}
