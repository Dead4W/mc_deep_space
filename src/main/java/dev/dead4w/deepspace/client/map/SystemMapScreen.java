package dev.dead4w.deepspace.client.map;

import dev.dead4w.deepspace.client.SpaceDebugCoordinates;
import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.Sun;
import dev.dead4w.deepspace.planet.Trajectory;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.lwjgl.glfw.GLFW;

/**
 * The map of the solar system: the sun, the planets and their orbits, the spheres of influence, and the player's
 * velocity and path ahead. Pointing at a line tells when (real time, at the game's tick rate) the player or the body
 * will be at that point, and shows where the others will be then.
 * <p>
 * Wheel: zoom (round the followed thing, or round the mouse); drag: move; Space: back to the player;
 * 1–4: the Sun, the Earth, the Moon, Mars; click a body: follow it; [ and ]: how far ahead the path goes.
 */
public final class SystemMapScreen extends Screen {
    /** How far ahead the path goes, real seconds. */
    private static final long[] HORIZONS = {600, 3600, 6 * 3600, 86400, 7 * 86400, 30 * 86400, 365 * 86400};
    private static int horizon = 3;

    private static final Object PLAYER = new Object(), SUN = new Object();
    private @Nullable Object follow = PLAYER;
    private final SystemView view = new SystemView();
    private boolean placed;
    private @Nullable SystemView.Hover hover;
    private double dragX, dragY;
    private boolean dragging;

    public SystemMapScreen() {
        super(Component.translatable("map.deep_space.title"));
    }

    @Override
    protected void init() {
        view.x0 = 0;
        view.y0 = 0;
        view.w = width;
        view.h = height;
        if (placed) return;
        placed = true;
        double half = Math.min(width, height) / 2.0;
        Vector3d p = PlayerPath.global(1);
        if (p == null) {
            follow = SUN;
            view.scale = Planet.MARS.orbit().a() * 1.2 / half;
            return;
        }
        Planet here = Planet.of(minecraft.level.dimension());
        if (here != null) {
            view.scale = here.radius() * 6 / half;
            return;
        }
        // in space: the nearest body in sight
        double d = p.length();
        for (Planet b : Planet.all()) d = Math.min(d, b.centerAt(Planet.time()).distance(p));
        view.scale = Math.max(2000, d * 1.4) / half;
    }

    private double horizonTicks() {
        return HORIZONS[horizon] * Fmt.tps();
    }

    private @Nullable Vector3d followed(double now, @Nullable Vector3d player) {
        if (follow == PLAYER) return player;
        if (follow == SUN) return new Vector3d();
        if (follow instanceof Planet b) return b.centerAt(now);
        return null;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
        g.fill(0, 0, width, height, 0xF2060A12);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderBackground(g, mouseX, mouseY, partial);
        double now = Planet.time();
        float positionPartial = minecraft.getTimer().getGameTimeDeltaPartialTick(false);
        Vector3d player = PlayerPath.global(positionPartial);
        Vector3d c = followed(now, player);
        if (c != null) {
            view.cx = c.x;
            view.cz = c.z;
        }
        Vector3d vel = PlayerPath.inSpace() ? PlayerPath.velocity() : null;
        Trajectory.Path path = PlayerPath.path(horizonTicks(), 10);
        hover = view.draw(g, now, path, player, vel, mouseX, mouseY, !dragging);

        // header, help, scale
        g.drawCenteredString(font, title, width / 2, 6, 0xFFFFFFFF);
        g.drawCenteredString(font, Component.translatable("map.deep_space.help"), width / 2, height - 12, 0xFF8090A0);
        scaleBar(g);
        info(g, path, player, vel);
        if (hover != null) g.renderComponentTooltip(font, tooltip(hover, now, path, player), mouseX, mouseY);
    }

    private void info(GuiGraphics g, Trajectory.Path path, @Nullable Vector3d player, @Nullable Vector3d vel) {
        List<Component> lines = new ArrayList<>();
        if (PlayerPath.inSpace()) {
            if (player != null && !minecraft.showOnlyReducedInfo())
                lines.add(Component.literal(SpaceDebugCoordinates.xyz(player)));
            lines.add(Component.translatable("map.deep_space.frame", SystemView.name(PlayerPath.frame())));
            if (vel != null) lines.add(Component.translatable("map.deep_space.speed", Fmt.speed(vel.length())));
        } else if (minecraft.level != null && Planet.of(minecraft.level.dimension()) != null) {
            lines.add(Component.translatable("map.deep_space.on", SystemView.name(Planet.of(minecraft.level.dimension()))));
        }
        lines.add(Component.translatable("map.deep_space.horizon", Fmt.real(horizonTicks())));
        Trajectory.Point end = path.last();
        if (end != null && !path.points().isEmpty()) {
            double in = end.time() - path.points().get(0).time();
            if (path.end() == Trajectory.End.ATMOSPHERE)
                lines.add(Component.translatable("map.deep_space.entry", SystemView.name(path.hit()), Fmt.real(in)).withColor(0xFF8060));
            else if (path.end() == Trajectory.End.SUN)
                lines.add(Component.translatable("map.deep_space.into_sun", Fmt.real(in)).withColor(0xFF6040));
        }
        int y = 20;
        for (Component l : lines) {
            g.drawString(font, l, 6, y, 0xFFD0D8E0);
            y += 11;
        }
    }

    private void scaleBar(GuiGraphics g) {
        double want = 100 * view.scale, step = Math.pow(10, Math.floor(Math.log10(want)));
        double len = want / step >= 5 ? 5 * step : want / step >= 2 ? 2 * step : step;
        int px = (int) Math.round(len / view.scale), x1 = width - 8, x0 = x1 - px, y = height - 26;
        g.fill(x0, y, x1, y + 1, 0xFFC0C8D0);
        g.fill(x0, y - 3, x0 + 1, y + 1, 0xFFC0C8D0);
        g.fill(x1 - 1, y - 3, x1, y + 1, 0xFFC0C8D0);
        g.drawCenteredString(font, Component.translatable("map.deep_space.blocks", Fmt.blocks(len)), (x0 + x1) / 2, y - 12, 0xFFC0C8D0);
    }

    private List<Component> tooltip(SystemView.Hover h, double now, Trajectory.Path path, @Nullable Vector3d player) {
        List<Component> out = new ArrayList<>();
        if (Double.isNaN(h.time())) { // a body
            Planet b = h.body();
            out.add(SystemView.name(b).copy().withColor(SystemView.colour(b) & 0xFFFFFF));
            Vector3d at = b == null ? new Vector3d() : b.centerAt(now);
            if (player != null) out.add(Component.translatable("map.deep_space.distance",
                    Fmt.blocks(Math.max(0, at.distance(player) - (b == null ? Sun.RADIUS : b.radius())))));
            if (b != null) out.add(Component.translatable("map.deep_space.period", Fmt.days(b.orbit().period() * 24000),
                    Fmt.real(b.orbit().period() * 24000)));
            return out;
        }
        double in = h.time() - now;
        if (h.player()) {
            out.add(Component.translatable("map.deep_space.you").withColor(SystemView.PATH & 0xFFFFFF));
            out.add(Component.translatable("map.deep_space.in", Fmt.real(in)));
            out.add(Component.translatable("map.deep_space.game_days", Fmt.days(in)).withColor(0x8090A0));
            Trajectory.Point p = h.point();
            if (p != null) {
                out.add(Component.translatable("map.deep_space.speed", Fmt.speed(p.vel().length())));
                Planet f = p.frame();
                double alt = p.rel().length() - (f == null ? Sun.RADIUS : f.radius());
                out.add(Component.translatable("map.deep_space.altitude", SystemView.name(f), Fmt.blocks(alt)));
                Trajectory.Point end = path.last();
                if (end != null && Math.abs(end.time() - p.time()) < 1 && path.end() == Trajectory.End.ATMOSPHERE)
                    out.add(Component.translatable("map.deep_space.entry_here", SystemView.name(path.hit())).withColor(0xFF8060));
            }
        } else {
            Planet b = h.body();
            out.add(SystemView.name(b).copy().withColor(SystemView.colour(b) & 0xFFFFFF));
            out.add(Component.translatable("map.deep_space.in", Fmt.real(in)));
            out.add(Component.translatable("map.deep_space.game_days", Fmt.days(in)).withColor(0x8090A0));
            Trajectory.Point you = path.at(h.time());
            if (you != null && b != null) {
                Vector3d q = SystemView.shown(you, now), bq = SystemView.bodyAt(b, h.time(), now);
                out.add(Component.translatable("map.deep_space.you_then", Fmt.blocks(q.distance(bq))));
            }
        }
        return out;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        double f = Math.pow(1.25, -sy);
        if (follow != null) view.zoom(f, view.x0 + view.w / 2, view.y0 + view.h / 2);
        else view.zoom(f, mx, my);
        return true;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button == 0) {
            if (hover != null && Double.isNaN(hover.time())) {
                follow = hover.body() == null ? SUN : hover.body();
                return true;
            }
            dragX = mx;
            dragY = my;
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (button != 0) return false;
        if (!dragging && Math.hypot(mx - dragX, my - dragY) < 3) return true;
        dragging = true;
        follow = null;
        view.cx -= dx * view.scale;
        view.cz -= dy * view.scale;
        return true;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        dragging = false;
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        switch (key) {
            case GLFW.GLFW_KEY_SPACE -> follow = PLAYER;
            case GLFW.GLFW_KEY_1 -> follow = SUN;
            case GLFW.GLFW_KEY_2 -> follow = Planet.OVERWORLD;
            case GLFW.GLFW_KEY_3 -> follow = Planet.MOON;
            case GLFW.GLFW_KEY_4 -> follow = Planet.MARS;
            case GLFW.GLFW_KEY_LEFT_BRACKET -> horizon = Math.max(0, horizon - 1);
            case GLFW.GLFW_KEY_RIGHT_BRACKET -> horizon = Math.min(HORIZONS.length - 1, horizon + 1);
            default -> {
                if (MapKeys.MAP.matches(key, scan)) {
                    onClose();
                    return true;
                }
                return super.keyPressed(key, scan, mods);
            }
        }
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
