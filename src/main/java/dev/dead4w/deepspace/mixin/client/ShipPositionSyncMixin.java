package dev.dead4w.deepspace.mixin.client;

import dev.dead4w.deepspace.planet.Space;
import dev.ryanhcode.sable.Sable;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LocalPlayer.class)
public abstract class ShipPositionSyncMixin {
    @Shadow private int positionReminder;

    // Near a ship Sable sends the player's position in the ship's own coordinates. Floating beside a moving hull
    // that position barely changes, so the client sends it once a second, while the server, which does not carry
    // a flying player along, leaves them hundreds of blocks behind. Send it every tick.
    @Inject(method = "sendPosition", at = @At("HEAD"))
    private void deep_space$sendEveryTick(CallbackInfo ci) {
        var self = (LocalPlayer) (Object) this;
        if (Space.is(self.level()) && Sable.HELPER.getTrackingSubLevel(self) != null) positionReminder = 20;
    }
}
