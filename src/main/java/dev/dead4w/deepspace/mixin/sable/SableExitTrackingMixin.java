package dev.dead4w.deepspace.mixin.sable;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.dead4w.deepspace.sable.SableTransfer;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.stream.Stream;

@Mixin(ServerEntity.class)
public abstract class SableExitTrackingMixin {
    @Shadow @Final private Entity entity;

    @ModifyExpressionValue(method = "sendChanges", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerEntity;removedPassengers(Ljava/util/List;Ljava/util/List;)Ljava/util/stream/Stream;"))
    private Stream<Entity> deep_space$skipSyncedExits(Stream<Entity> removed) {
        return removed.filter(rider -> !SableTransfer.consumeExit(rider, entity));
    }
}
