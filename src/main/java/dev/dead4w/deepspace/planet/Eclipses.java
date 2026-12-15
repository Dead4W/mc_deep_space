package dev.dead4w.deepspace.planet;

import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;

/**
 * Finds the eclipses the orbits bring ({@link Orbit}, {@link Planet}): the Moon's shadow on the Overworld (solar) and
 * the Overworld's on the Moon (lunar). Works on the shadow axes: the line from the sun through the body casting the
 * shadow, and how close it passes to the other body's centre.
 */
public final class Eclipses {
    private Eclipses() {}

    /**
     * An eclipse at its greatest: day time, its kind, and for a solar one the map point of the Overworld under the
     * shadow's axis (where it is seen best) and how high the sun stands there (degrees; 0 for a partial one, seen
     * from the edge of the day side).
     */
    public record Eclipse(boolean solar, double time, String kind, double x, double z, double sunUp) {
        public boolean total() {
            return kind.startsWith("total");
        }
    }

    /** The Overworld's shadow is ~2% wider than its body: its air. */
    private static final double AIR = 1.02;
    private static final double STEP = 2000;

    /** Eclipses from day time {@code from}, over {@code days} days, in order. */
    public static List<Eclipse> find(double from, double days) {
        List<Eclipse> out = new ArrayList<>();
        int n = (int) (days * 24000 / STEP);
        for (boolean solar : new boolean[]{true, false}) {
            double a = miss(solar, from), b = miss(solar, from + STEP);
            for (int k = 2; k <= n; k++) {
                double t = from + k * STEP, c = miss(solar, t);
                if (b < a && b <= c) { // closest pass near t - STEP
                    Eclipse e = at(solar, best(solar, t - 2 * STEP, t));
                    if (e != null) out.add(e);
                }
                a = b;
                b = c;
            }
        }
        out.sort(java.util.Comparator.comparingDouble(Eclipse::time));
        return out;
    }

    /** Golden-section search for the closest pass of the shadow axis within [lo, hi]. */
    private static double best(boolean solar, double lo, double hi) {
        double g = (Math.sqrt(5) - 1) / 2;
        double x1 = hi - g * (hi - lo), x2 = lo + g * (hi - lo), f1 = miss(solar, x1), f2 = miss(solar, x2);
        while (hi - lo > 1) {
            if (f1 < f2) {
                hi = x2;
                x2 = x1;
                f2 = f1;
                x1 = hi - g * (hi - lo);
                f1 = miss(solar, x1);
            } else {
                lo = x1;
                x1 = x2;
                f1 = f2;
                x2 = lo + g * (hi - lo);
                f2 = miss(solar, x2);
            }
        }
        return (lo + hi) / 2;
    }

    /** The shadow at day time t: caster, target, and the axis' direction from the sun. */
    private record Shadow(Vector3d caster, Vector3d target, Vector3d axis, double along, double miss) {}

    private static Shadow shadow(boolean solar, double t) {
        Vector3d earth = Planet.OVERWORLD.centerAt(t), moon = Planet.MOON.centerAt(t);
        Vector3d caster = solar ? moon : earth, target = solar ? earth : moon;
        Vector3d axis = new Vector3d(caster).normalize();
        Vector3d w = new Vector3d(target).sub(caster);
        double along = w.dot(axis);
        double miss = along <= 0 ? Double.MAX_VALUE : new Vector3d(w).sub(new Vector3d(axis).mul(along)).length();
        return new Shadow(caster, target, axis, along, miss);
    }

    /** How far the shadow axis passes from the target's centre at day time t (blocks; huge when it points away). */
    private static double miss(boolean solar, double t) {
        return shadow(solar, t).miss;
    }

    private static Eclipse at(boolean solar, double t) {
        Shadow s = shadow(solar, t);
        Planet casterP = solar ? Planet.MOON : Planet.OVERWORLD, targetP = solar ? Planet.OVERWORLD : Planet.MOON;
        double rc = casterP.radius() * (solar ? 1 : AIR), rt = targetP.radius(), dc = s.caster.length();
        // radii of the shadow cones where they reach the target: umbra (< 0: the antumbra, an annular eclipse) and penumbra
        double umbra = rc - s.along * (Sun.RADIUS - rc) / dc, penumbra = rc + s.along * (Sun.RADIUS + rc) / dc;
        if (s.miss >= penumbra + rt) return null;
        String kind;
        if (solar) {
            if (s.miss < rt) kind = umbra > 0 ? "total" : "annular";
            else if (s.miss < rt + Math.abs(umbra)) kind = umbra > 0 ? "total (grazing)" : "annular (grazing)";
            else kind = "partial";
        } else {
            kind = s.miss < umbra - rt ? "total" : s.miss < umbra + rt ? "partial" : "penumbral";
        }
        double x = Double.NaN, z = Double.NaN, up = 0;
        if (solar) {
            if (s.miss < rt) up = Math.toDegrees(Math.acos(s.miss / rt));
            // where the axis meets the ground (or, missing it, the point of the ground closest to it)
            Vector3d close = new Vector3d(s.caster).add(new Vector3d(s.axis).mul(s.along));
            Vector3d ground;
            if (s.miss < rt) {
                double back = Math.sqrt(rt * rt - s.miss * s.miss);
                ground = new Vector3d(s.caster).add(new Vector3d(s.axis).mul(s.along - back));
            } else ground = new Vector3d(close).sub(s.target).normalize().mul(rt).add(s.target);
            Vector3d m = Planet.OVERWORLD.fromSpaceAt(ground, t);
            x = m.x;
            z = m.z;
        }
        return new Eclipse(solar, t, kind, x, z, up);
    }
}
