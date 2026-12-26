package dev.dead4w.deepspace.mixin;

import net.minecraft.network.protocol.game.ClientboundTakeItemEntityPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** An item of the next level is tracked there only: those who see the taker are told that it was taken. */
@Mixin(LivingEntity.class)
public abstract class SeamTakeMixin {
    @Inject(method = "take", at = @At("TAIL"))
    private void deep_space$across(Entity taken, int amount, CallbackInfo ci) {
        var self = (LivingEntity) (Object) this;
        if (self.level() instanceof ServerLevel level && taken.level() != level)
            level.getChunkSource().broadcastAndSend(self, new ClientboundTakeItemEntityPacket(taken.getId(), self.getId(), amount));
    }
}
