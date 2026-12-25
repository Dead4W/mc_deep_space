package dev.dead4w.deepspace.mixin.client;

import dev.dead4w.deepspace.client.FreeLookModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** With the body turned to the free view, the head and the aiming arms go straight ahead ({@link FreeLookModel}). */
@Mixin(HumanoidModel.class)
public abstract class FreeLookHeadMixin {
    private static final String SETUP = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V";

    @ModifyVariable(method = SETUP, at = @At("HEAD"), argsOnly = true, ordinal = 3)
    private float deep_space$headYaw(float yaw, LivingEntity e) {
        return FreeLookModel.head(e, yaw);
    }

    @ModifyVariable(method = SETUP, at = @At("HEAD"), argsOnly = true, ordinal = 4)
    private float deep_space$headPitch(float pitch, LivingEntity e) {
        return FreeLookModel.head(e, pitch);
    }
}
