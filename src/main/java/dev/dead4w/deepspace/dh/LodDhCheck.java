package dev.dead4w.deepspace.dh;

import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.enums.worldGeneration.EDhApiWorldGenerationStep;
import com.seibel.distanthorizons.api.interfaces.world.IDhApiLevelWrapper;
import com.seibel.distanthorizons.api.objects.data.DhApiTerrainDataPoint;
import com.seibel.distanthorizons.api.objects.data.IDhApiFullDataSource;
import com.seibel.distanthorizons.core.dataObjects.transformers.LodDataBuilder;
import dev.dead4w.deepspace.planet.Planet;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code /deepspace lod dh}: runs the generator the way DH does, into a stand-in data source, and checks every
 * column with DH's own validation (no client needed).
 */
public final class LodDhCheck {
    private LodDhCheck() {}

    public static List<String> run(ServerLevel level, int bx, int bz) {
        List<String> out = new ArrayList<>();
        Planet p = Planet.of(level.dimension());
        if (p == null) return List.of(level.dimension().location() + " is not a planet");
        IDhApiLevelWrapper wrapper = null;
        for (IDhApiLevelWrapper w : DhApi.Delayed.worldProxy.getAllLoadedLevelWrappers())
            if (w.getWrappedMcObject() == level) wrapper = w;
        if (wrapper == null) return List.of("Distant Horizons has no wrapper for " + level.dimension().location());
        PlanetLodGenerator gen = new PlanetLodGenerator(wrapper, level, p);
        for (byte detail : new byte[]{0, 3, 6, 9, 12}) {
            Source src = new Source();
            long t = System.nanoTime();
            gen.fill(bx >> (detail + 6) << (detail + 6), bz >> (detail + 6) << (detail + 6), detail, src);
            double ms = (System.nanoTime() - t) / 1e6;
            out.add(String.format(Locale.ROOT, "detail %d: %d columns, %d points, %d invalid, %.1f ms; column 32,32: %s",
                    detail, src.columns, src.points, src.invalid, ms, src.sample));
            if (src.error != null) out.add("  first error: " + src.error);
        }
        return out;
    }

    private static final class Source implements IDhApiFullDataSource {
        int columns, points, invalid;
        String error, sample = "-";

        @Override
        public int getWidthInDataColumns() {
            return 64;
        }

        @Override
        public List<DhApiTerrainDataPoint> setApiDataPointColumn(int x, int z, EDhApiWorldGenerationStep step, List<DhApiTerrainDataPoint> col) {
            List<DhApiTerrainDataPoint> copy = new ArrayList<>(col);
            LodDataBuilder.putListInTopDownOrder(copy);
            try {
                LodDataBuilder.validateOrThrowApiDataColumn(copy);
                for (DhApiTerrainDataPoint point : copy) {
                    if (point.blockStateWrapper.isAir()) continue;
                    if (point.skyLightLevel != 15 || point.blockLightLevel != 0)
                        throw new IllegalArgumentException("Unexpected surface light at " + x + "," + z + ": " + point);
                    break;
                }
            } catch (IllegalArgumentException e) {
                invalid++;
                if (error == null) error = e.getMessage();
            }
            columns++;
            points += col.size();
            if (x == 32 && z == 32) {
                StringBuilder sb = new StringBuilder();
                for (DhApiTerrainDataPoint d : col)
                    sb.append(d.bottomYBlockPos).append('-').append(d.topYBlockPos).append(' ')
                            .append(d.blockStateWrapper.getSerialString()).append("; ");
                sample = sb.toString();
            }
            return col;
        }

        @Override
        public List<DhApiTerrainDataPoint> getApiDataPointColumn(int x, int z) {
            return List.of();
        }
    }
}
