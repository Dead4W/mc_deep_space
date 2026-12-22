package dev.dead4w.deepspace.mixin.sable;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.dead4w.deepspace.planet.SpaceChunks;
import dev.dead4w.deepspace.sable.FastShips;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.system.ticket.PhysicsChunkTicket;
import dev.ryanhcode.sable.sublevel.system.ticket.PhysicsChunkTicketManager;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.UUID;

/** A ship flying fast through empty space loads no chunks under it ({@link FastShips}). */
@Mixin(value = PhysicsChunkTicketManager.class, remap = false)
public abstract class SableFastShipChunksMixin {
    @WrapOperation(method = "update", require = 2, at = @At(value = "INVOKE",
            target = "Ldev/ryanhcode/sable/sublevel/system/ticket/PhysicsChunkTicketManager;inhabitChunk(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/server/level/DistanceManager;Ljava/util/UUID;JJII)V"))
    private void deep_space$noTrail(PhysicsChunkTicketManager self, ServerLevel level, DistanceManager distances, UUID id,
                                    long time, long chunk, int x, int z, Operation<Void> original, @Local ServerSubLevel ship) {
        if (!FastShips.chunkless(ship)) original.call(self, level, distances, id, time, chunk, x, z);
    }

    // Sable hands the sections round a ship to the physics, loading the chunk for it. One that is not loaded in
    // empty space holds nothing to hit; it is added when it comes. (The result is not used.)
    @Inject(method = "addTicket", at = @At("HEAD"), cancellable = true)
    private void deep_space$loadedOnly(Level level, PhysicsPipeline pipeline, SectionPos section, int x, int y, int z,
                                       int index, long time, CallbackInfoReturnable<PhysicsChunkTicket> cir) {
        if (level instanceof ServerLevel server && SpaceChunks.unloadedVoid(server, x, z)) cir.setReturnValue(null);
    }
}
