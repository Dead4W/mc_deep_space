package dev.dead4w.deepspace.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.SeamView;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Vanilla still owns identity, pairing, mutations and despawning. Measure tracking range across the seam. */
@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
public abstract class SeamEntityMixin {
    @Shadow @Final private Entity entity;

    @ModifyExpressionValue(method = "updatePlayer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/phys/Vec3;subtract(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 deep_space$distance(Vec3 delta, ServerPlayer player) {
        if (!(player.getChunkTrackingView() instanceof SeamView)) return delta;
        Planet p = Planet.of(player.level().dimension());
        if (p == null) return delta;
        var image = SeamView.image(p, entity.getX(), entity.getZ(), player.getX(), player.getZ());
        return image == null ? delta : new Vec3(player.getX() - image.x(), delta.y, player.getZ() - image.z());
    }
}
