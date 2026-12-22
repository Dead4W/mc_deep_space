package dev.dead4w.deepspace.mixin;

import dev.dead4w.deepspace.planet.Space;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A player in space is not "flying without permission". */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerFlyingMixin {
    @Inject(method = "noBlocksAround", at = @At("HEAD"), cancellable = true)
    private void deep_space$jetpack(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (entity instanceof ServerPlayer p && Space.is(p.level()))
            cir.setReturnValue(false);
    }
}
