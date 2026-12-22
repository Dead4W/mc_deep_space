package dev.dead4w.deepspace.sable;

import it.unimi.dsi.fastutil.longs.LongArrayList;

import java.util.Arrays;
import java.util.Locale;

/** Durations of one phase of {@link CockpitTest}'s flight run (server ticks, client frames): mean, percentiles, worst. */
public final class FlightMeter {
    private final LongArrayList work = new LongArrayList(), interval = new LongArrayList();
    /** Processor time of the calling thread: unlike {@link #work}, free of waits for the screen or the GPU. */
    private final LongArrayList cpu = new LongArrayList();
    private static final java.lang.management.ThreadMXBean THREADS = java.lang.management.ManagementFactory.getThreadMXBean();
    private long started, last, cpuStarted;

    public void begin() {
        cpuStarted = THREADS.getCurrentThreadCpuTime();
        long now = System.nanoTime();
        if (last != 0) interval.add(now - last);
        last = started = now;
    }

    public void end() {
        if (started != 0) {
            work.add(System.nanoTime() - started);
            cpu.add(THREADS.getCurrentThreadCpuTime() - cpuStarted);
        }
        started = 0;
    }

    public void reset() {
        work.clear();
        cpu.clear();
        interval.clear();
        last = started = 0;
    }

    /** {@code work}: inside begin..end; {@code interval}: from one begin to the next, waits and tasks between them included. */
    @Override
    public String toString() {
        double sum = interval.longStream().sum() / 1e9;
        return String.format(Locale.ROOT, "%d in %.1f s = %.1f/s; work %s; cpu %s; interval %s", interval.size(), sum,
                sum > 0 ? interval.size() / sum : 0, spread(work), spread(cpu), spread(interval));
    }

    private static String spread(LongArrayList list) {
        if (list.isEmpty()) return "none";
        long[] a = list.toLongArray();
        Arrays.sort(a);
        return String.format(Locale.ROOT, "mean %.2f p50 %.2f p95 %.2f p99 %.2f max %.2f ms", Arrays.stream(a).average().orElse(0) / 1e6,
                a[a.length / 2] / 1e6, a[(int) (a.length * 0.95)] / 1e6, a[(int) (a.length * 0.99)] / 1e6, a[a.length - 1] / 1e6);
    }
}
