package dev.dead4w.deepspace.mixin.sable;

import dev.dead4w.deepspace.sable.ShipCarry;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Notes the ticks in which Minecraft ticks a player, in which Sable carries them with their ship ({@link ShipCarry}). */
@Mixin(ServerPlayer.class)
public abstract class ShipCarryTickMixin {
    @Inject(method = "tick", at = @At("HEAD"))
    private void deep_space$ticked(CallbackInfo ci) {
        ShipCarry.ticked((ServerPlayer) (Object) this);
    }
}
