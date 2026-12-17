package dev.dead4w.deepspace.planet;

import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * Gravity in space (PLAN.md 6.3 S4), as in Space Engineers: towards each planet's centre, its surface gravity at the edge
 * of its atmosphere ({@link Planet#spaceY}) and falling off as (edge / r)^7; below 5% of full strength it is 0. So
 * close to a planet a ship falls back unless it thrusts; there are no orbits, and some way out space is weightless.
 */
public final class SpaceGravity {
    private SpaceGravity() {}

    /** 1 g, Sable's gravity on the Overworld (blocks/s²). */
    public static final double G0 = 11;
    private static final double FALLOFF = 7, CUTOFF = 0.05;

    /** Acceleration at a space position, blocks/s². */
    public static Vector3d at(Vector3dc pos, Vector3d dest) {
        return at(pos, Planet.time(), dest);
    }

    /** Acceleration at a space position at day time {@code time} (the planets where they are then), blocks/s². */
    public static Vector3d at(Vector3dc pos, double time, Vector3d dest) {
        dest.zero();
        for (Planet p : Planet.all()) {
            double edge = p.spaceRadius(p.spaceY());
            Vector3d c = p.centerAt(time);
            double dx = c.x - pos.x(), dy = c.y - pos.y(), dz = c.z - pos.z();
            double r = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (r < 1) continue;
            double g = r <= edge ? 1 : Math.pow(edge / r, FALLOFF);
            if (g < CUTOFF) continue;
            g *= p.gravity();
            dest.add(dx / r * g, dy / r * g, dz / r * g);
        }
        double r = pos.length(); // the sun, at the origin
        if (r > 1) {
            double g = r <= Sun.RADIUS ? 1 : Math.pow(Sun.RADIUS / r, FALLOFF);
            if (g >= CUTOFF) dest.add(-pos.x() / r * g * Sun.GRAVITY, -pos.y() / r * g * Sun.GRAVITY, -pos.z() / r * g * Sun.GRAVITY);
        }
        return dest;
    }

    /** Distance from a planet's centre at which its pull ends. */
    public static double reach(Planet p) {
        return p.spaceRadius(p.spaceY()) * Math.pow(1 / CUTOFF, 1 / FALLOFF);
    }
}
