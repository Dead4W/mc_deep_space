package dev.dead4w.deepspace.mixin;

import dev.dead4w.deepspace.planet.SeamQuery;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Particles and the cracks of a block being broken, seen from across a seam. */
@Mixin(ServerLevel.class)
public abstract class SeamParticlesMixin {
    @Inject(method = "sendParticles(Lnet/minecraft/core/particles/ParticleOptions;DDDIDDDD)I", at = @At("TAIL"))
    private void deep_space$particles(ParticleOptions type, double x, double y, double z, int count,
                                      double dx, double dy, double dz, double speed, CallbackInfoReturnable<Integer> cir) {
        var at = new Vec3(x, y, z);
        SeamQuery.echo((ServerLevel) (Object) this, null, at, 32, frame -> {
            var there = frame.out(at);
            return new ClientboundLevelParticlesPacket(type, false, there.x, there.y, there.z,
                    (float) dx, (float) dy, (float) dz, (float) speed, count);
        });
    }

    @Inject(method = "destroyBlockProgress", at = @At("TAIL"))
    private void deep_space$cracks(int breaker, BlockPos pos, int progress, CallbackInfo ci) {
        var level = (ServerLevel) (Object) this;
        SeamQuery.echo(level, level.getEntity(breaker), pos.getCenter(), 32, frame ->
                new ClientboundBlockDestructionPacket(breaker, BlockPos.containing(frame.out(pos.getCenter())), progress));
    }
}
