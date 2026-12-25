package dev.dead4w.deepspace.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.dead4w.deepspace.client.FreeLookModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The player's body follows the free view's whole orientation ({@link FreeLookModel}). */
@Mixin(PlayerRenderer.class)
public abstract class FreeLookModelMixin {
    @Inject(method = "setupRotations(Lnet/minecraft/client/player/AbstractClientPlayer;Lcom/mojang/blaze3d/vertex/PoseStack;FFFF)V", at = @At("HEAD"))
    private void deep_space$tilt(AbstractClientPlayer p, PoseStack poses, float bob, float bodyYaw, float partial, float scale, CallbackInfo ci) {
        FreeLookModel.pose(p, poses, bodyYaw, partial, scale);
    }
}
