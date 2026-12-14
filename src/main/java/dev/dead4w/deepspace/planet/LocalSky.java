package dev.dead4w.deepspace.planet;

/**
 * Where on the planet the server is "asking about the sky" right now (PLAN.md 6.3): set while an entity or a block
 * entity ticks on a planet, so vanilla's level-wide day/night questions ({@code isDay}, {@code isNight},
 * {@code getSkyDarken}, {@code getTimeOfDay}, {@code getDayTime}) are answered for that place by {@code LevelLocalSunMixin}:
 * villagers keep their schedule, bees go home, foxes sleep, daylight sensors switch by the local sun.
 */
public final class LocalSky {
    private LocalSky() {}

    private static final ThreadLocal<double[]> AT = new ThreadLocal<>();

    /** Starts answering for (x, z); returns what to restore with {@link #pop}. */
    public static double[] push(double x, double z) {
        double[] prev = AT.get();
        AT.set(new double[]{x, z});
        return prev;
    }

    public static void pop(double[] prev) {
        AT.set(prev);
    }

    /** The place being asked about, or null (then vanilla's level-wide answer). */
    public static double[] at() {
        return AT.get();
    }

    /** Ticks of local time ahead of map x = 0 (east is later): the day time a clock at x would show. */
    public static long offset(Planet p, double x) {
        return Math.round(24000.0 * p.wrapX(x) / p.circumference());
    }
}
