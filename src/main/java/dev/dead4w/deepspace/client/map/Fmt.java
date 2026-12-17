package dev.dead4w.deepspace.client.map;

import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** Distances, speeds and times for the maps. */
final class Fmt {
    private Fmt() {}

    /** Blocks, shortened: 950, 12.3k, 4.56M, 3.92G. */
    static String blocks(double b) {
        double a = Math.abs(b);
        if (a < 1e4) return String.format(Locale.ROOT, "%.0f", b);
        if (a < 1e6) return String.format(Locale.ROOT, "%.1fk", b / 1e3);
        if (a < 1e9) return String.format(Locale.ROOT, "%.2fM", b / 1e6);
        return String.format(Locale.ROOT, "%.2fG", b / 1e9);
    }

    /** Ticks a second the game runs at now. */
    static float tps() {
        var level = Minecraft.getInstance().level;
        return level == null ? 20 : level.tickRateManager().tickrate();
    }

    /** Ticks as time that passes for the one at the screen: "45 s", "12 min", "3 h 05 min", "2 d 4 h". */
    static Component real(double ticks) {
        long s = Math.max(0, Math.round(ticks / tps()));
        if (s < 60) return Component.translatable("map.deep_space.time.s", s);
        long m = s / 60;
        if (m < 60) return Component.translatable("map.deep_space.time.m", m, String.format(Locale.ROOT, "%02d", s % 60));
        long h = m / 60;
        if (h < 48) return Component.translatable("map.deep_space.time.h", h, String.format(Locale.ROOT, "%02d", m % 60));
        long d = h / 24;
        if (d < 730) return Component.translatable("map.deep_space.time.d", d, h % 24);
        return Component.translatable("map.deep_space.time.y", String.format(Locale.ROOT, "%.1f", d / 365.25));
    }

    /** Ticks as game days. */
    static String days(double ticks) {
        double d = ticks / 24000;
        return d < 10 ? String.format(Locale.ROOT, "%.2f", d) : String.format(Locale.ROOT, "%.0f", d);
    }

    /** Blocks/tick as blocks/s. */
    static String speed(double perTick) {
        return blocks(perTick * tps());
    }
}
