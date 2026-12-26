package dev.dead4w.deepspace.mixin.sodium;

import dev.dead4w.deepspace.client.SeamAfterimage;
import dev.dead4w.deepspace.client.SeamKeeper;
import dev.dead4w.deepspace.client.SeamlessTransition;
import net.caffeinemc.mods.sodium.client.gl.device.RenderDevice;
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Before vanilla reloads the renderer for the next level, Sodium's terrain of this one is put aside. */
@Mixin(LevelRenderer.class)
public abstract class SodiumLevelMixin {
    @Shadow @Nullable private ClientLevel level;

    @Inject(method = "setLevel", at = @At("HEAD"))
    private void deep_space$enter(@Nullable ClientLevel next, CallbackInfo ci) {
        if (!(SodiumWorldRenderer.instanceNullable() instanceof SeamKeeper keeper)) return;
        SeamAfterimage.enter(level, next, null, null);
        RenderDevice.enterManagedCode();
        try {
            if (level != null && next != null && SeamlessTransition.between(next.dimension(), level.dimension())) keeper.deep_space$leave();
            else keeper.deep_space$drop();
        } finally {
            RenderDevice.exitManagedCode();
        }
    }
}
