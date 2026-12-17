package dev.dead4w.deepspace.client.map;

import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.Sun;
import dev.dead4w.deepspace.planet.Trajectory;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

/**
 * The solar system seen from the ecliptic's north (space x to the right, z down: the planets go round
 * anticlockwise), drawn into a rectangle of the screen at any scale, from the whole system down to a block a pixel.
 * <p>
 * As in the game, inside a body's sphere of influence the body stands still: each orbit and each piece of the
 * player's path is drawn from its frame's body where that is now. So a point of a line is where the thing will be
 * against that body, at the time the line says ({@link Hover}).
 */
final class SystemView {
    // view: centre (global space blocks, now) and blocks per pixel
    double cx, cz, scale = 1e6;
    double x0, y0, w, h;
    boolean mini;

    static final int SUN = 0xFFFFD040, PATH = 0xFF4FE3FF, PATH_FAR = 0xFFB070FF, PLAYER = 0xFFFFFFFF;

    static int colour(@Nullable Planet p) {
        if (p == null) return SUN;
        return switch (p.name()) {
            case "earth" -> 0xFF4A90E2;
            case "moon" -> 0xFFB8B8B8;
            case "mars" -> 0xFFD8643A;
            default -> 0xFFA0A0A0;
        };
    }

    static Component name(@Nullable Planet p) {
        return Component.translatable("map.deep_space.body." + (p == null ? "sun" : p.name()));
    }

    /** What the mouse is over: a point of a line (player's path or a body's orbit), or a body. */
    record Hover(@Nullable Planet body, boolean player, double time, double sx, double sy,
                 @Nullable Trajectory.Point point) {}

    private double hoverD2;
    private @Nullable Hover hover;
    private double mx, my;
    private final List<Runnable> labels = new ArrayList<>();

    double sx(double x) { return x0 + w / 2 + (x - cx) / scale; }
    double sy(double z) { return y0 + h / 2 + (z - cz) / scale; }
    double wx(double sx) { return cx + (sx - x0 - w / 2) * scale; }
    double wz(double sy) { return cz + (sy - y0 - h / 2) * scale; }

    /** Where a point of a path is drawn: from its frame's body now. */
    static Vector3d shown(Trajectory.Point p, double now) {
        return Trajectory.origin(p.frame(), now).add(p.rel());
    }

    /** Where body {@code b} is drawn at day time {@code t}: against its parent, the parent where it is now. */
    static Vector3d bodyAt(Planet b, double t, double now) {
        return b.centerAt(t).sub(Trajectory.origin(b.parent(), t)).add(Trajectory.origin(b.parent(), now));
    }

    /**
     * Draws everything; returns what is under the mouse ({@code mouse} false: nothing is picked).
     *
     * @param path   the player's path ahead, or empty
     * @param player the player's global position now, or null
     */
    @Nullable Hover draw(GuiGraphics g, double now, Trajectory.Path path, @Nullable Vector3d player,
                         @Nullable Vector3d vel, double mouseX, double mouseY, boolean mouse) {
        Font font = Minecraft.getInstance().font;
        mx = mouseX;
        my = mouseY;
        hover = null;
        hoverD2 = mouse ? 10 * 10 : -1;
        labels.clear();
        Canvas c = new Canvas(g, x0, y0, x0 + w, y0 + h);

        // orbits, spheres of influence
        for (Planet b : Planet.ordered()) {
            int col = colour(b) & 0x00FFFFFF | (mini ? 0x50000000 : 0x70000000);
            double period = b.orbit().period() * 24000;
            Vector3d parent = Trajectory.origin(b.parent(), now);
            c.curve(t -> {
                Vector3d q = b.centerAt(t).sub(Trajectory.origin(b.parent(), t)).add(parent);
                return new double[]{sx(q.x), sy(q.z)};
            }, now, now + period, 128, 1, col, (ta, ax, ay, tb, bx, by) -> pick(ta, ax, ay, tb, bx, by, b, false));
            Vector3d at = b.centerAt(now);
            if (!mini) c.ring(sx(at.x), sy(at.z), b.soi() / scale, 1, colour(b) & 0x00FFFFFF | 0x28000000);
        }

        // the player's path: each piece from its frame's body now
        List<Trajectory.Point> pts = path.points();
        for (int i = 1; i < pts.size(); i++) {
            Trajectory.Point a = pts.get(i - 1), b = pts.get(i);
            if (a.frame() != b.frame()) continue;
            Vector3d pa = shown(a, now), pb = shown(b, now);
            double ax = sx(pa.x), ay = sy(pa.z), bx = sx(pb.x), by = sy(pb.z);
            int col = a.frame() == pts.get(0).frame() ? PATH : PATH_FAR;
            c.line(ax, ay, bx, by, mini ? 1.5 : 2, col);
            pickPath(a, ax, ay, b, bx, by);
        }
        Trajectory.Point end = path.last();
        if (end != null && path.end() != Trajectory.End.HORIZON && path.end() != Trajectory.End.LIMIT) {
            Vector3d pe = shown(end, now);
            double ex = sx(pe.x), ey = sy(pe.z);
            c.line(ex - 4, ey - 4, ex + 4, ey + 4, 2, 0xFFFF4040);
            c.line(ex - 4, ey + 4, ex + 4, ey - 4, 2, 0xFFFF4040);
        }

        // the sun and the bodies
        disc(c, g, font, null, new Vector3d(), Sun.RADIUS, mini ? 3 : 5);
        for (Planet b : Planet.ordered()) disc(c, g, font, b, b.centerAt(now), b.radius(), mini ? 2 : 3);

        // ghosts: where the others will be when the hovered point is reached
        if (hover != null && !mini && !Double.isNaN(hover.time)) {
            for (Planet b : Planet.ordered()) {
                // its own frame's body (and that one's parents) stand still in the drawing
                if (hover.point != null && hover.point.frame() != null && hover.point.frame().within(b)) continue;
                if (!hover.player && hover.body != null && hover.body.within(b)) continue;
                Vector3d q = bodyAt(b, hover.time, now);
                double r = Math.max(3, b.radius() / scale);
                c.ring(sx(q.x), sy(q.z), r, 1.5, colour(b) & 0x00FFFFFF | 0xC0000000);
            }
            if (!hover.player) {
                Trajectory.Point p = path.at(hover.time);
                if (p != null) {
                    Vector3d q = shown(p, now);
                    c.ring(sx(q.x), sy(q.z), 4, 1.5, PATH);
                }
            }
            c.ring(hover.sx, hover.sy, 4, 2, 0xFFFFFFFF);
        }

        // the player, and where it is heading
        if (player != null) {
            double px = sx(player.x), py = sy(player.z);
            if (vel != null && vel.x * vel.x + vel.z * vel.z > 1e-8) {
                double l = Math.hypot(vel.x, vel.z), dx = vel.x / l, dz = vel.z / l, len = mini ? 14 : 26;
                c.line(px, py, px + dx * len, py + dz * len, mini ? 1.5 : 2, 0xFFFFE070);
                double hx = px + dx * len, hy = py + dz * len;
                c.tri(hx + dx * 5, hy + dz * 5, hx - dz * 3.5, hy + dx * 3.5, hx + dz * 3.5, hy - dx * 3.5, 0xFFFFE070);
            }
            c.disk(px, py, mini ? 2.5 : 3.5, 0xFF000000);
            c.disk(px, py, mini ? 1.8 : 2.6, PLAYER);
        }
        c.end();
        for (Runnable r : labels) r.run();
        return hover;
    }

    private void disc(Canvas c, GuiGraphics g, Font font, @Nullable Planet b, Vector3d at, double radius, double min) {
        double x = sx(at.x), y = sy(at.z), r = radius / scale;
        int col = colour(b);
        if (r < min) {
            c.disk(x, y, min, col);
        } else {
            c.disk(x, y, r, col & 0x00FFFFFF | 0xFF000000);
            if (b != null && b.air() > 0 && r > 6) c.ring(x, y, r * (1 + 0.02), Math.max(1, r * 0.03), col & 0x00FFFFFF | 0x60000000);
        }
        double d2 = (mx - x) * (mx - x) + (my - y) * (my - y), pr = Math.max(r, min) + 4;
        if (hoverD2 >= 0 && d2 < pr * pr && (hover == null || !hover.player)) {
            hover = new Hover(b, false, Double.NaN, x, y, null);
        }
        if (mini || x < c.x0 - 40 || x > c.x1 + 40 || y < c.y0 - 20 || y > c.y1 + 20) return;
        double rr = Math.max(r, min);
        // a moon right by its planet: no label
        if (b != null && b.parent() != null) {
            Vector3d pp = b.parent().centerAt(Planet.time());
            if (Math.hypot(sx(pp.x) - x, sy(pp.z) - y) < 24) return;
        }
        labels.add(() -> {
            Component n = name(b);
            g.drawCenteredString(font, n, (int) x, (int) Math.min(y + rr + 3, 1e6), col);
        });
    }

    private void pick(double ta, double ax, double ay, double tb, double bx, double by, @Nullable Planet body, boolean player) {
        if (hoverD2 < 0) return;
        double dx = bx - ax, dy = by - ay, l2 = dx * dx + dy * dy;
        double f = l2 == 0 ? 0 : Math.max(0, Math.min(1, ((mx - ax) * dx + (my - ay) * dy) / l2));
        double px = ax + dx * f, py = ay + dy * f, d2 = (mx - px) * (mx - px) + (my - py) * (my - py);
        // the player's path wins over an orbit under it
        if (d2 < hoverD2 || player && hover != null && !hover.player && d2 < 10 * 10) {
            hoverD2 = d2;
            hover = new Hover(body, player, ta + (tb - ta) * f, px, py, null);
        }
    }

    private void pickPath(Trajectory.Point a, double ax, double ay, Trajectory.Point b, double bx, double by) {
        Hover before = hover;
        pick(a.time(), ax, ay, b.time(), bx, by, null, true);
        if (hover != before && hover != null) {
            double f = b.time() == a.time() ? 0 : (hover.time - a.time()) / (b.time() - a.time());
            var p = new Trajectory.Point(hover.time, a.frame(), new Vector3d(a.rel()).lerp(b.rel(), f),
                    new Vector3d(a.vel()).lerp(b.vel(), f));
            hover = new Hover(null, true, hover.time, hover.sx, hover.sy, p);
        }
    }

    /** Zooms by {@code f} keeping the screen point (px, py) still. */
    void zoom(double f, double px, double py) {
        double wx = wx(px), wz = wz(py);
        scale = Math.max(0.05, Math.min(2e8, scale * f));
        cx = wx - (px - x0 - w / 2) * scale;
        cz = wz - (py - y0 - h / 2) * scale;
    }
}
