package dev.dead4w.deepspace.planet;

import org.joml.Vector3d;

/**
 * A Kepler orbit around the parent body, from mean elements at J2000 (the world's day 0) and their slow drift. The
 * elements are ecliptic ones: the reference plane is the ecliptic (space y = 0), the reference direction the vernal
 * equinox (space +x). Space axes as ecliptic ones: x = x, y = ecliptic north, z = -y; prograde motion turns
 * +x towards -z, the same way the planets spin ({@link Planet#spin}).
 *
 * @param a        semi-major axis, blocks
 * @param e        eccentricity
 * @param i        inclination to the ecliptic, radians
 * @param node0    longitude of the ascending node at day 0, radians
 * @param nodeRate its drift, radians per day (the Moon's regresses once in 18.6 years)
 * @param peri0    longitude of the periapsis at day 0, radians
 * @param periRate its drift, radians per day
 * @param lon0     mean longitude at day 0, radians
 * @param period   sidereal period, days (of 24000 ticks)
 * @param lunar    the Moon: its place comes from the main terms of its theory ({@link #lunar}), not from the ellipse
 *                 alone (the Sun pulls its orbit about by more than a degree: enough to miss an eclipse)
 */
public record Orbit(double a, double e, double i, double node0, double nodeRate, double peri0, double periRate,
                    double lon0, double period, boolean lunar) {

    static Orbit of(double a, double e, double iDeg, double node0Deg, double nodePeriodDays, double peri0Deg,
                    double periPeriodDays, double lon0Deg, double period) {
        return new Orbit(a, e, Math.toRadians(iDeg), Math.toRadians(node0Deg),
                nodePeriodDays == 0 ? 0 : 2 * Math.PI / nodePeriodDays, Math.toRadians(peri0Deg),
                periPeriodDays == 0 ? 0 : 2 * Math.PI / periPeriodDays, Math.toRadians(lon0Deg), period, false);
    }

    /** The Moon round the Earth (mean elements of Meeus, ch. 47; J2000 axes). */
    static Orbit moon(double perKm) {
        return new Orbit(384_399 * perKm, 0.0549, Math.toRadians(5.145), Math.toRadians(125.0445479),
                -Math.toRadians(0.0529538083), Math.toRadians(83.3532465), Math.toRadians(0.1114040803),
                Math.toRadians(218.3164477), 360 / (13.17639648 - PRECESSION), true);
    }

    /** General precession, degrees per day: the theories count from the equinox of date, space from J2000's. */
    private static final double PRECESSION = 1.396971 / 36525;

    /** Mean motion, radians per day. */
    public double rate() {
        return 2 * Math.PI / period;
    }

    /** Mean longitude on day {@code d}: grows uniformly (the body's place if the orbit were a circle). */
    public double meanLongitude(double d) {
        return lon0 + rate() * d;
    }

    public double node(double d) {
        return node0 + nodeRate * d;
    }

    /** Position relative to the parent on day {@code d}, in space axes (blocks). */
    public Vector3d position(double d) {
        if (lunar) return lunar(d);
        double node = node(d), peri = peri0 + periRate * d;
        double m = meanLongitude(d) - peri;
        m = m - 2 * Math.PI * Math.floor(m / (2 * Math.PI)); // keeps Newton's start near the answer
        double ea = e < 0.8 ? m : Math.PI;
        for (int k = 0; k < 8; k++) {
            double f = ea - e * Math.sin(ea) - m;
            ea -= f / (1 - e * Math.cos(ea));
            if (Math.abs(f) < 1e-13) break;
        }
        double xo = a * (Math.cos(ea) - e), yo = a * Math.sqrt(1 - e * e) * Math.sin(ea);
        double w = peri - node; // argument of the periapsis
        double cO = Math.cos(node), sO = Math.sin(node), cw = Math.cos(w), sw = Math.sin(w), ci = Math.cos(i), si = Math.sin(i);
        double x = (cO * cw - sO * sw * ci) * xo + (-cO * sw - sO * cw * ci) * yo;
        double y = (sO * cw + cO * sw * ci) * xo + (-sO * sw + cO * cw * ci) * yo;
        double z = sw * si * xo + cw * si * yo;
        return new Vector3d(x, z, -y); // ecliptic → space
    }

    /**
     * The Moon from the Earth on day {@code d}: the largest periodic terms of its longitude, latitude and distance
     * (Meeus, ch. 47; evection, variation, the annual equation...): good to a few hundredths of a degree, so the
     * eclipses come on their real days, within minutes.
     */
    private Vector3d lunar(double d) {
        double r = Math.PI / 180;
        double lp = 218.3164477 + 13.17639648 * d, dd = 297.8501921 + 12.19074912 * d, m = 357.5291092 + 0.98560028 * d;
        double mp = 134.9633964 + 13.06499295 * d, f = 93.2720950 + 13.22935024 * d;
        dd *= r; m *= r; mp *= r; f *= r;
        double lon = lp + 6.288774 * Math.sin(mp) + 1.274027 * Math.sin(2 * dd - mp) + 0.658314 * Math.sin(2 * dd)
                + 0.213618 * Math.sin(2 * mp) - 0.185116 * Math.sin(m) - 0.114332 * Math.sin(2 * f)
                + 0.058793 * Math.sin(2 * dd - 2 * mp) + 0.057066 * Math.sin(2 * dd - m - mp)
                + 0.053322 * Math.sin(2 * dd + mp) + 0.045758 * Math.sin(2 * dd - m) - 0.040923 * Math.sin(m - mp)
                - 0.034720 * Math.sin(dd) - 0.030383 * Math.sin(m + mp) + 0.015327 * Math.sin(2 * dd - 2 * f)
                - 0.012528 * Math.sin(mp + 2 * f) + 0.010980 * Math.sin(mp - 2 * f);
        double lat = 5.128122 * Math.sin(f) + 0.280602 * Math.sin(mp + f) + 0.277693 * Math.sin(mp - f)
                + 0.173237 * Math.sin(2 * dd - f) + 0.055413 * Math.sin(2 * dd - mp + f) + 0.046271 * Math.sin(2 * dd - mp - f)
                + 0.032573 * Math.sin(2 * dd + f) + 0.017198 * Math.sin(2 * mp + f);
        double km = 385_000.56 - 20_905.355 * Math.cos(mp) - 3_699.111 * Math.cos(2 * dd - mp) - 2_955.968 * Math.cos(2 * dd)
                - 569.925 * Math.cos(2 * mp) + 48.888 * Math.cos(m) - 3.149 * Math.cos(2 * f)
                + 246.158 * Math.cos(2 * dd - 2 * mp) - 152.138 * Math.cos(2 * dd - m - mp) - 170.733 * Math.cos(2 * dd + mp)
                - 204.586 * Math.cos(2 * dd - m) - 129.620 * Math.cos(m - mp) + 108.743 * Math.cos(dd);
        lon -= PRECESSION * d;
        return direction(lon * r, lat * r).mul(a / 384_399 * km);
    }

    /** Ecliptic (longitude, latitude), radians, as a unit direction in space axes. */
    public static Vector3d direction(double lon, double lat) {
        double cb = Math.cos(lat);
        return new Vector3d(cb * Math.cos(lon), Math.sin(lat), -cb * Math.sin(lon));
    }
}
