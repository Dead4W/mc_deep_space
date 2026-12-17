package dev.dead4w.deepspace.mixin.dh;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.seibel.distanthorizons.core.generation.queues.LodRequestModule;
import com.seibel.distanthorizons.core.level.IDhLevel;
import dev.dead4w.deepspace.planet.SpaceChunks;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.concurrent.ThreadPoolExecutor;

/** The DH ticker creates the local worldgen queue or requests distant data from a server. */
@Mixin(value = LodRequestModule.class, remap = false)
public abstract class DhSpaceRequestsMixin {
    @Shadow @Final private IDhLevel level;

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE",
            target = "Ljava/util/concurrent/ThreadPoolExecutor;execute(Ljava/lang/Runnable;)V"))
    private void deep_space$skipSectorTicker(ThreadPoolExecutor executor, Runnable ticker, Operation<Void> original) {
        if (level.getLevelWrapper().getWrappedMcObject() instanceof Level world && SpaceChunks.emptyTerrain(world)) return;
        original.call(executor, ticker);
    }
}
