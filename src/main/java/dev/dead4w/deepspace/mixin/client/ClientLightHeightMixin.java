package dev.dead4w.deepspace.mixin.client;

import dev.dead4w.deepspace.planet.SpaceChunks;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.WritableLevelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import java.util.function.Supplier;

@Mixin(ClientLevel.class)
public abstract class ClientLightHeightMixin extends Level {
    @Unique private static final int PACKED_Y_LIMIT = 1 << (BlockPos.PACKED_Y_LENGTH - 1);

    protected ClientLightHeightMixin(WritableLevelData data, ResourceKey<Level> dimension,
                                     RegistryAccess registries, Holder<DimensionType> type,
                                     Supplier<ProfilerFiller> profiler, boolean clientSide,
                                     boolean debug, long seed, int maxNeighborUpdates) {
        super(data, dimension, registries, type, profiler, clientSide, debug, seed, maxNeighborUpdates);
    }

    @Override
    public int getBrightness(LightLayer layer, BlockPos pos) {
        int y = pos.getY();
        if (y >= -PACKED_Y_LIMIT && y < PACKED_Y_LIMIT) {
            return super.getBrightness(layer, pos);
        }

        // The light engine packs Y into a signed 12-bit coordinate. Sample the sky before it wraps.
        if (layer == LightLayer.BLOCK || !dimensionType().hasSkyLight()) return 0;
        if (y >= PACKED_Y_LIMIT || SpaceChunks.emptyTerrain(this)) return 15;
        return super.getBrightness(layer, pos.atY(-PACKED_Y_LIMIT));
    }
}
