package dev.dead4w.deepspace.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.dead4w.deepspace.planet.PlanetGen;
import net.minecraft.core.HolderGetter;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Tells {@link RandomStateMixin} which dimension the noise is being built for (planets get sphere noise). */
@Mixin(ChunkMap.class)
public abstract class ChunkMapMixin {
    @Shadow @Final ServerLevel level;

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/levelgen/RandomState;create(Lnet/minecraft/world/level/levelgen/NoiseGeneratorSettings;Lnet/minecraft/core/HolderGetter;J)Lnet/minecraft/world/level/levelgen/RandomState;"),
            require = 1)
    private RandomState deep_space$planetNoise(NoiseGeneratorSettings settings, HolderGetter<NormalNoise.NoiseParameters> noises,
                                            long seed, Operation<RandomState> original) {
        PlanetGen.BUILDING.set(level.dimension());
        try {
            return original.call(settings, noises, seed);
        } finally {
            PlanetGen.BUILDING.remove();
        }
    }
}
