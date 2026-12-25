package dev.dead4w.deepspace;

import net.neoforged.neoforge.common.ModConfigSpec;

/** {@code config/deep_space-common.toml}. */
public final class DeepSpaceConfig {
    private DeepSpaceConfig() {}

    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.DoubleValue SHIP_RANGE;

    public record MapSize(int width, int height) {}
    private record Dimensions(ModConfigSpec.ConfigValue<Integer> width, ModConfigSpec.ConfigValue<Integer> height) {
        MapSize read() {
            return SPEC.isLoaded() ? new MapSize(width.get(), height.get())
                    : new MapSize(width.getDefault(), height.getDefault());
        }
    }
    private static final java.util.Map<String, Dimensions> SIZES = new java.util.HashMap<>();

    private static void planet(ModConfigSpec.Builder b, String name, int width, int height) {
        b.push(name);
        SIZES.put(name, new Dimensions(axis(b, "width", width), axis(b, "height", height)));
        b.pop();
    }

    private static ModConfigSpec.ConfigValue<Integer> axis(ModConfigSpec.Builder b, String name, int blocks) {
        return b.comment("Blocks, multiple of 32 from 32768 to 1048576. Restart required.")
                .define(name, blocks, v -> v instanceof Integer n && n >= 32768 && n <= 1048576 && n % 32 == 0);
    }

    public static MapSize mapSize(String planet) {
        return SIZES.get(planet).read();
    }

    static {
        var b = new ModConfigSpec.Builder();
        SHIP_RANGE = b.comment("How far away (blocks) loaded ships in space are kept loaded and shown to players,",
                        "also across the edge of a space sector or of a sphere of influence (another space level).",
                        "The client draws that far too.")
                .defineInRange("space_ship_range", 100_000.0, 64.0, 1_000_000.0);
        b.comment("Planet maps in blocks. Width runs along X, height spans both poles along Z.",
                "Use matching settings on the server and clients. Choose sizes before generating terrain.").push("planets");
        planet(b, "earth", 100000, 100000);
        planet(b, "moon", 285952, 142976);
        planet(b, "mars", 557888, 278944);
        b.pop();
        SPEC = b.build();
    }

    /** {@link #SHIP_RANGE}, or its default before the config is loaded. */
    public static double shipRange() {
        return SPEC.isLoaded() ? SHIP_RANGE.getAsDouble() : SHIP_RANGE.getDefault();
    }
}
