package dev.dead4w.deepspace;

import net.neoforged.neoforge.common.ModConfigSpec;

/** {@code config/deep_space-common.toml}. */
public final class DeepSpaceConfig {
    private DeepSpaceConfig() {}

    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.DoubleValue SHIP_RANGE;

    static {
        var b = new ModConfigSpec.Builder();
        SHIP_RANGE = b.comment("How far away (blocks) loaded ships in space are kept loaded and shown to players,",
                        "also across the edge of a space sector or of a sphere of influence (another space level).",
                        "The client draws that far too.")
                .defineInRange("space_ship_range", 100_000.0, 64.0, 1_000_000.0);
        SPEC = b.build();
    }

    /** {@link #SHIP_RANGE}, or its default before the config is loaded. */
    public static double shipRange() {
        return SPEC.isLoaded() ? SHIP_RANGE.getAsDouble() : SHIP_RANGE.getDefault();
    }
}
