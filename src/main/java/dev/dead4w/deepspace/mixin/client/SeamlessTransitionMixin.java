package dev.dead4w.deepspace.mixin.client;

import dev.dead4w.deepspace.client.SeamlessTransition;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.client.DimensionTransitionScreenManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** No loading screen between a planet and space or between sectors (sector names are made at run time, so no event); the solar system screen when joining. */
@Mixin(value = DimensionTransitionScreenManager.class, remap = false)
public abstract class SeamlessTransitionMixin {
    @Inject(method = "getScreen", at = @At("HEAD"), cancellable = true)
    private static void deep_space$seamless(ResourceKey<Level> to, ResourceKey<Level> from,
                                         CallbackInfoReturnable<DimensionTransitionScreenManager.ReceivingLevelScreenFactory> cir) {
        if (SeamlessTransition.between(to, from)) cir.setReturnValue(SeamlessTransition::make);
        else if (to == null && from == null) // joining (or respawning): the solar system comes in
            cir.setReturnValue((ready, reason) -> {
                var s = dev.dead4w.deepspace.client.SystemLoadingScreen.joining(ready, reason);
                return s != null ? s : new net.minecraft.client.gui.screens.ReceivingLevelScreen(ready, reason);
            });
    }
}
