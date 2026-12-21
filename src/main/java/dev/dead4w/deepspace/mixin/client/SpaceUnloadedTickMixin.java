package dev.dead4w.deepspace.mixin.client;

import dev.dead4w.deepspace.planet.Space;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.entity.EntityTickList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * An entity in a chunk the client has not received leaves the ticking list. In space, flying faster than chunks are
 * sent, that is where the local player is most of the time: tick them anyway ({@link SpacePlayerTickMixin}).
 */
@Mixin(ClientLevel.class)
public abstract class SpaceUnloadedTickMixin {
    @Shadow @Final EntityTickList tickingEntities;

    @Inject(method = "tickEntities", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel;tickBlockEntities()V"))
    private void deep_space$tickPlayer(CallbackInfo ci) {
        var self = (ClientLevel) (Object) this;
        var player = Minecraft.getInstance().player;
        if (player == null || player.level() != self || !Space.is(self) || player.isRemoved() || player.isPassenger()
                || tickingEntities.contains(player) || self.tickRateManager().isEntityFrozen(player)) return;
        self.guardEntityTick(self::tickNonPassenger, player);
    }
}
