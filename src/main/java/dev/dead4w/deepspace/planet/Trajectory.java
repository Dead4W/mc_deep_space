package dev.dead4w.deepspace.planet;

import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/**
 * Where something coasting in space will be: its motion stepped forward under {@link SpaceGravity} with the bodies
 * where they will be, in the frames of {@link Space} as the game moves things (inside a body's sphere of influence the
 * body stands still and the position counts from it; crossing into another sphere keeps the position and the
 * velocity as they were in the frame left). Pure: the client draws it on the maps.
 * <p>
 * Steps are short near a body and when gravity is strong, long in empty space, where nothing pulls and the path is
 * straight. The path ends at the horizon, on reaching a planet's space height (where the game puts one on its map),
 * in the sun, or after {@code maxSteps}.
 */
public final class Trajectory {
    private Trajectory() {}

    public enum End { HORIZON, ATMOSPHERE, SUN, LIMIT }

    /**
     * A point of the path.
     *
     * @param time  day time (ticks)
     * @param frame whose space it is in then (null: the sun's)
     * @param rel   position from the frame's body at that time (blocks)
     * @param vel   velocity in the frame (blocks/tick)
     */
    public record Point(double time, @Nullable Planet frame, Vector3d rel, Vector3d vel) {
        public Vector3d global() {
            return origin(frame, time).add(rel);
        }
    }

    /** @param hit the planet reached, for {@link End#ATMOSPHERE} */
    public record Path(List<Point> points, End end, @Nullable Planet hit) {
        public static final Path EMPTY = new Path(List.of(), End.HORIZON, null);

        public @Nullable Point last() {
            return points.isEmpty() ? null : points.get(points.size() - 1);
        }

        /** The point at day time {@code t} (between two steps, in between), or null outside the path. */
        public @Nullable Point at(double t) {
            if (points.isEmpty() || t < points.get(0).time || t > last().time) return null;
            int lo = 0, hi = points.size() - 1;
            while (hi - lo > 1) {
                int mid = (lo + hi) >>> 1;
                if (points.get(mid).time <= t) lo = mid; else hi = mid;
            }
            Point a = points.get(lo), b = points.get(hi);
            if (a.frame != b.frame || b.time == a.time) return a;
            double f = (t - a.time) / (b.time - a.time);
            return new Point(t, a.frame, new Vector3d(a.rel).lerp(b.rel, f), new Vector3d(a.vel).lerp(b.vel, f));
        }
    }

    /** Global position of a frame's centre at day time {@code t}: its body, or the sun. */
    public static Vector3d origin(@Nullable Planet frame, double t) {
        return frame == null ? new Vector3d() : frame.centerAt(t);
    }

    /** SpaceGravity is per second², the path per tick. */
    private static final double PER_TICK2 = 1.0 / 400;

    /**
     * @param frame   the frame it is in now (null: the sun's)
     * @param rel     its position from the frame's body (blocks)
     * @param vel     its velocity in the frame (blocks/tick)
     * @param t0      day time now
     * @param horizon how far ahead, ticks
     * @param gravity pulled by the bodies (a ship); else it goes straight
     */
    public static Path predict(@Nullable Planet frame, Vector3dc rel, Vector3dc vel, double t0, double horizon,
                               boolean gravity, int maxSteps) {
        List<Point> out = new ArrayList<>();
        Vector3d x = new Vector3d(rel), v = new Vector3d(vel);
        double t = t0, tEnd = t0 + horizon, dtMax = Math.max(1, horizon / 150);
        Vector3d a0 = new Vector3d(), a1 = new Vector3d(), g = new Vector3d();
        out.add(new Point(t, frame, new Vector3d(x), new Vector3d(v)));
        accel(frame, x, t, gravity, a0, g);
        for (int step = 0; step < maxSteps; step++) {
            if (t >= tEnd) return new Path(out, End.HORIZON, null);
            double dt = Math.min(dtMax, tEnd - t);
            // shorter near a body, by the speed against it and by its pull
            Vector3d o = origin(frame, t), o1 = origin(frame, t + 1);
            g.set(o).add(x);
            dt = Math.min(dt, near(g, Sun.RADIUS, new Vector3d(), new Vector3d(o).sub(o1), v));
            for (Planet p : Planet.all()) {
                Vector3d c = p.centerAt(t), drift = p.centerAt(t + 1).sub(c).sub(o1).add(o);
                dt = Math.min(dt, near(g, p.radius(), c, drift, v));
            }
            double acc = a0.length();
            if (acc > 0) dt = Math.min(dt, Math.sqrt(0.05 * Math.max(1, nearest(g, t)) / acc));
            dt = Math.max(1, dt);
            // velocity Verlet, the bodies moving under it
            x.fma(dt, v).fma(0.5 * dt * dt, a0);
            t += dt;
            accel(frame, x, t, gravity, a1, g);
            v.fma(0.5 * dt, a0.add(a1));
            a0.set(a1);
            Vector3d global = origin(frame, t).add(x);
            if (global.length() < Sun.RADIUS) {
                out.add(new Point(t, frame, new Vector3d(x), new Vector3d(v)));
                return new Path(out, End.SUN, null);
            }
            for (Planet p : Planet.all()) {
                if (global.distance(p.centerAt(t)) < p.spaceRadius(p.spaceY())) {
                    out.add(new Point(t, frame, new Vector3d(x), new Vector3d(v)));
                    return new Path(out, End.ATMOSPHERE, p);
                }
            }
            Planet f = Space.frameAt(global, frame, t);
            if (f != frame) {
                out.add(new Point(t, frame, new Vector3d(x), new Vector3d(v)));
                frame = f;
                x.set(global).sub(origin(frame, t));
                accel(frame, x, t, gravity, a0, g);
            }
            out.add(new Point(t, frame, new Vector3d(x), new Vector3d(v)));
        }
        return new Path(out, End.LIMIT, null);
    }

    private static void accel(@Nullable Planet frame, Vector3d x, double t, boolean gravity, Vector3d dest, Vector3d tmp) {
        if (!gravity) {
            dest.zero();
            return;
        }
        SpaceGravity.at(tmp.set(origin(frame, t)).add(x), t, dest).mul(PER_TICK2);
    }

    /** A step that moves little against a body of radius {@code r} at {@code c} drifting by {@code drift} a tick. */
    private static double near(Vector3dc g, double r, Vector3dc c, Vector3dc drift, Vector3dc v) {
        double d = Math.max(r * 0.02, g.distance(c) - r);
        double speed = Math.max(1e-6, v.distance(drift));
        return 0.02 * d / speed;
    }

    /** Distance to the nearest surface (blocks), the sun's included. */
    private static double nearest(Vector3dc g, double t) {
        double d = g.length() - Sun.RADIUS;
        for (Planet p : Planet.all()) d = Math.min(d, g.distance(p.centerAt(t)) - p.radius());
        return d;
    }

    /** One orbit of body {@code b} round its parent from day time {@code t0}: positions from the parent. */
    public static Path orbit(Planet b, double t0, int samples) {
        List<Point> out = new ArrayList<>(samples + 1);
        double period = b.orbit().period() * 24000;
        Vector3d zero = new Vector3d();
        for (int i = 0; i <= samples; i++) {
            double t = t0 + period * i / samples;
            out.add(new Point(t, b.parent(), b.centerAt(t).sub(origin(b.parent(), t)), zero));
        }
        return new Path(out, End.HORIZON, null);
    }
}
