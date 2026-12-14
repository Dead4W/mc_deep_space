package dev.dead4w.deepspace.mixin;

import dev.dead4w.deepspace.planet.LocalSky;
import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.Sun;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Day and night by place on planets (PLAN.md 6.3, {@link Sun}). Sky light at a block always follows the local sun
 * ({@code getMaxLocalRawBrightness}: spawning, burning undead). While something ticks at a known place
 * ({@link LocalSky}: entities, block entities), the level-wide questions are answered for that place too.
 */
@Mixin(Level.class)
public abstract class LevelLocalSunMixin implements LevelReader {
    @org.spongepowered.asm.mixin.Unique
    private @org.jetbrains.annotations.Nullable Planet deep_space$planet() {
        return Planet.of(((Level) (Object) this).dimension());
    }

    @Override
    public int getMaxLocalRawBrightness(BlockPos pos) {
        Level self = (Level) (Object) this;
        int darken = deep_space$planet() != null ? Sun.skyDarken(self, pos.getX() + 0.5, pos.getZ() + 0.5) : getSkyDarken();
        return getMaxLocalRawBrightness(pos, darken);
    }

    /** Vanilla only has the interface default; on planets, the local sun of the place being asked about. */
    public float getTimeOfDay(float partialTick) {
        Level self = (Level) (Object) this;
        double[] at = LocalSky.at();
        Planet p = deep_space$planet();
        if (at != null && p != null && !self.dimensionType().hasFixedTime())
            return Sun.equivalentTimeOfDay(Sun.local(p, at[0], at[1]));
        return self.dimensionType().timeOfDay(self.getLevelData().getDayTime());
    }

    @Inject(method = "isDay", at = @At("HEAD"), cancellable = true)
    private void deep_space$localDay(CallbackInfoReturnable<Boolean> cir) {
        double[] at = LocalSky.at();
        if (at != null && deep_space$planet() != null) cir.setReturnValue(Sun.isDay((Level) (Object) this, at[0], at[1]));
    }

    @Inject(method = "getSkyDarken", at = @At("HEAD"), cancellable = true)
    private void deep_space$localDarken(CallbackInfoReturnable<Integer> cir) {
        double[] at = LocalSky.at();
        if (at != null && deep_space$planet() != null) cir.setReturnValue(Sun.skyDarken((Level) (Object) this, at[0], at[1]));
    }

    /** Schedules (villagers' day, moon phase) read the clock: show the local one. */
    @Inject(method = "getDayTime", at = @At("HEAD"), cancellable = true)
    private void deep_space$localClock(CallbackInfoReturnable<Long> cir) {
        double[] at = LocalSky.at();
        Planet p;
        if (at != null && (p = deep_space$planet()) != null)
            cir.setReturnValue(((Level) (Object) this).getLevelData().getDayTime() + LocalSky.offset(p, at[0]));
    }
}
