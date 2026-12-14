package dev.dead4w.deepspace.client;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.biome.Biome;
import org.jetbrains.annotations.Nullable;

/** Colour of the ground seen from afar, from the biome and height (no blocks are known that far). */
final class PlanetColors {
    private PlanetColors() {}

    static int of(@Nullable Biome b, @Nullable ResourceLocation id, int h, int sea, double x, double z) {
        String name = id == null ? "" : id.getPath();
        if (h < sea) {
            int water = b == null ? 0x3F76E4 : b.getWaterColor();
            if (name.contains("frozen") && h > sea - 12) return 0xDCE8F4; // sea ice
            double depth = Math.min(1, (sea - h) / 50.0);
            return mix(mix(water, 0x0A1E4A, 0.35), 0x061230, depth * 0.6);
        }
        int c;
        if (name.startsWith("moon")) // highlands bright, low basins (maria) dark
            c = mix(0xB4B4B0, 0x54545A, Math.max(0, Math.min(1, (70 - h) / 60.0)));
        else if (name.equals("mars_polar")) c = 0xEDEFF2;
        else if (name.startsWith("mars")) // dark canyon floors and lowlands, pale-orange volcano tops
            c = h > 150 ? mix(0xC0683A, 0xD8A080, Math.min(1, (h - 150) / 120.0))
                    : mix(0xC0683A, 0x6A3020, Math.max(0, Math.min(1, (70 - h) / 80.0)));
        else if (b == null) c = 0x6A9A40;
        else if (name.contains("snowy") || name.contains("frozen") || name.contains("ice") || name.equals("grove")) c = 0xEEF2F6;
        else if (name.contains("jagged") || name.contains("peaks")) c = 0xD8DDE4;
        else if (name.contains("desert") || name.contains("beach")) c = 0xD9CC94;
        else if (name.contains("badlands")) c = 0xB4613A;
        else if (name.contains("stony") || name.contains("gravelly")) c = 0x8C8C8C;
        else if (name.contains("mushroom")) c = 0x8C7484;
        else if (name.contains("forest") || name.contains("jungle") || name.contains("taiga") || name.contains("swamp")
                || name.contains("grove") || name.contains("woodland")) c = mix(b.getFoliageColor(), 0x1E3010, 0.35);
        else c = mix(b.getGrassColor(x, z), 0x26381A, 0.2);
        if (h > 200 && !name.startsWith("moon") && !name.startsWith("mars")) c = mix(c, 0x9A9A9A, Math.min(1, (h - 200) / 60.0) * 0.6);
        return 0xFF000000 | c;
    }

    static int mix(int a, int b, double t) {
        int r = (int) (((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = (int) (((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = (int) ((a & 255) * (1 - t) + (b & 255) * t);
        return 0xFF000000 | r << 16 | g << 8 | bl;
    }
}
