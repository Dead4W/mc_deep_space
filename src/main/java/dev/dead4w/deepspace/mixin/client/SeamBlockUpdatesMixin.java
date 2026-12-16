package dev.dead4w.deepspace.mixin.client;

import dev.dead4w.deepspace.client.SeamProjection;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
public abstract class SeamBlockUpdatesMixin {
    @Inject(method = "setServerVerifiedBlockState", at = @At("RETURN"))
    private void deep_space$update(BlockPos pos, BlockState state, int flags, CallbackInfo ci) {
        ClientLevel level = (ClientLevel) (Object) this;
        int z = pos.getZ() >> 4;
        SeamProjection.images(level, pos.getX() >> 4, z, image -> {
            if (level.hasChunk(image.x, image.z))
                level.setServerVerifiedBlockState(SeamProjection.at(pos, image),
                        image.z == z ? state : state.mirror(Mirror.LEFT_RIGHT), flags);
        });
    }
}
