package dev.dead4w.deepspace.mixin.sable;

import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.network.ShipExitPayload;
import dev.dead4w.deepspace.planet.Space;
import dev.dead4w.deepspace.sable.SableTransfer;
import dev.dead4w.deepspace.sable.ShipExit;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.mixinterface.entity.entity_sublevel_collision.EntityMovementExtension;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundSetPassengersPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
public abstract class SableDismountMixin {
    @Inject(method = "dismountVehicle", at = @At("TAIL"))
    private void deep_space$exitOnShip(Entity seat, CallbackInfo ci) {
        if (!((Object) this instanceof ServerPlayer player) || player.isPassenger() || SableTransfer.transferring(seat)
                || !BuiltInRegistries.ENTITY_TYPE.getKey(seat.getType()).toString().equals("se_core:pilot_seat")
                || !(Sable.HELPER.getContaining(player.level(), seat.blockPosition()) instanceof ServerSubLevel ship)
                || ship.isRemoved()) return;
        boolean space = Space.is(player.level());
        Vec3 point = ShipExit.find(player, seat, ship, space);
        if (point == null) {
            // No room to stand. Stay seated instead of placing the player inside the hull.
            DeepSpace.LOG.warn("Ship {} exit: no clear position near {}", ship.getUniqueId(), seat.blockPosition());
            if (!seat.isRemoved()) player.startRiding(seat, true);
            return;
        }
        Vec3 world = ship.logicalPose().transformPosition(point);
        Vec3 velocity = space ? ShipExit.velocity(ship, world) : Vec3.ZERO;
        ((EntityMovementExtension) player).sable$setTrackingSubLevel(ship);
        SableTransfer.markExit(player, seat);
        // A client still riding the seat clears its velocity every tick.
        player.connection.send(new ClientboundSetPassengersPacket(seat));
        // A creative pilot may have boarded on foot. Without flight or a powered
        // jetpack there is no control input in zero gravity.
        if (space && player.isCreative() && player.getAbilities().mayfly && !player.getAbilities().flying
                && player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.GRAVITY) < 1e-4) {
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
        }
        player.teleportTo(world.x, world.y, world.z);
        // Sable already transports a tracked player. The packet carries the world
        // velocity only as a fallback if the client has lost the ship.
        player.setDeltaMovement(Vec3.ZERO);
        DeepSpace.LOG.info("Ship {} exit: offset {}, velocity {} blocks/tick, creative flight {}",
                ship.getUniqueId(), point.subtract(seat.position()), velocity, player.getAbilities().flying);
        player.connection.send(new ShipExitPayload(ship.getUniqueId(), point, velocity));
    }
}
