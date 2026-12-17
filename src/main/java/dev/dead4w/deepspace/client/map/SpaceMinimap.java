package dev.dead4w.deepspace.client.map;

import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.client.SpaceDebugCoordinates;
import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.Sun;
import dev.dead4w.deepspace.planet.Trajectory;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

/**
 * A minimap for space, in the top right corner where map mods keep theirs (a map of chunks shows nothing there:
 * JourneyMap's is put away in space, {@link dev.dead4w.deepspace.compat.JourneyMapCompat}). The player in the
 * middle, its velocity and the path of the next minutes, the nearest body; the bodies out of sight as marks on the
 * edge. Its scale follows the height over the nearest body.
 */
public final class SpaceMinimap {
    private SpaceMinimap() {}

    public static boolean shown = true;
    private static final int SIZE = 128, MARGIN = 6;
    /** The path in the minimap: the next 10 real minutes. */
    private static final double HORIZON_S = 600;
    private static final SystemView VIEW = new SystemView();

    static {
        VIEW.mini = true;
    }

    /** Mod bus. */
    public static void register(RegisterGuiLayersEvent e) {
        e.registerAboveAll(ResourceLocation.fromNamespaceAndPath(DeepSpace.MOD_ID, "space_minimap"), SpaceMinimap::render);
    }

    private static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (!shown || mc.player == null || mc.options.hideGui || mc.getDebugOverlay().showDebugScreen()
                || !PlayerPath.inSpace() || mc.screen instanceof SystemMapScreen) return;
        float partial = delta.getGameTimeDeltaPartialTick(false);
        Vector3d player = PlayerPath.global(partial);
        if (player == null) return;
        double now = Planet.time();
        Font font = mc.font;
        int x1 = g.guiWidth() - MARGIN, x0 = x1 - SIZE, y0 = MARGIN, y1 = y0 + SIZE;

        // the nearest surface sets the scale
        Planet nearest = null;
        double alt = player.length() - Sun.RADIUS;
        for (Planet b : Planet.all()) {
            double a = b.centerAt(now).distance(player) - b.radius();
            if (a < alt) {
                alt = a;
                nearest = b;
            }
        }
        double radius = Math.max(400, Math.min(8e6, Math.max(0, alt) * 2.2 + 400));
        VIEW.x0 = x0;
        VIEW.y0 = y0;
        VIEW.w = SIZE;
        VIEW.h = SIZE;
        VIEW.scale = radius / (SIZE / 2.0);
        VIEW.cx = player.x;
        VIEW.cz = player.z;

        g.fill(x0 - 1, y0 - 1, x1 + 1, y1 + 1, 0xFF30404C);
        g.fill(x0, y0, x1, y1, 0xD0050A12);
        g.enableScissor(x0, y0, x1, y1);
        Vector3d vel = PlayerPath.velocity();
        Trajectory.Path path = PlayerPath.path(HORIZON_S * Fmt.tps(), 20);
        VIEW.draw(g, now, path, player, vel, 0, 0, false);
        g.disableScissor();
        edges(g, font, now, player, x0, y0);

        int y = y1 + 3;
        if (!mc.showOnlyReducedInfo()) {
            line(g, font, Component.literal(SpaceDebugCoordinates.xyz(player)), x1, y, 0xFFD0D8E0);
            y += 10;
        }
        line(g, font, Component.translatable("map.deep_space.mini.frame", SystemView.name(PlayerPath.frame()),
                Fmt.speed(vel.length())), x1, y, 0xFFD0D8E0);
        y += 10;
        line(g, font, Component.translatable("map.deep_space.mini.altitude", SystemView.name(nearest), Fmt.blocks(alt)),
                x1, y, 0xFFA0B0C0);
        Trajectory.Point end = path.last();
        if (end != null && path.end() == Trajectory.End.ATMOSPHERE) {
            y += 10;
            line(g, font, Component.translatable("map.deep_space.mini.entry", SystemView.name(path.hit()),
                    Fmt.real(end.time() - path.points().get(0).time())), x1, y, 0xFFFF8060);
        }
    }

    private static void line(GuiGraphics g, Font font, Component c, int right, int y, int colour) {
        g.drawString(font, c, right - font.width(c), y, colour);
    }

    /** Bodies out of the minimap: a dot on its edge towards each, with the name. */
    private static void edges(GuiGraphics g, Font font, double now, Vector3d player, int x0, int y0) {
        double half = SIZE / 2.0, mx = x0 + half, my = y0 + half;
        for (int i = -1; i < Planet.ordered().size(); i++) {
            @Nullable Planet b = i < 0 ? null : Planet.ordered().get(i);
            Vector3d at = b == null ? new Vector3d() : b.centerAt(now);
            double dx = (at.x - player.x) / VIEW.scale, dz = (at.z - player.z) / VIEW.scale;
            double r = (b == null ? Sun.RADIUS : b.radius()) / VIEW.scale;
            if (Math.abs(dx) - r < half && Math.abs(dz) - r < half) continue; // in sight
            double k = (half - 3) / Math.max(Math.abs(dx), Math.abs(dz));
            int ex = (int) (mx + dx * k), ey = (int) (my + dz * k), col = SystemView.colour(b);
            g.fill(ex - 2, ey - 2, ex + 2, ey + 2, col);
            String s = font.substrByWidth(SystemView.name(b), 40).getString();
            int tx = Math.max(x0 + 2, Math.min(x0 + SIZE - font.width(s) - 2, ex - font.width(s) / 2));
            int ty = ey < my ? ey + 4 : ey - 12;
            g.drawString(font, s, tx, ty, col & 0x00FFFFFF | 0xC0000000);
        }
    }
}
