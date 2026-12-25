package dev.dead4w.deepspace.client;

import dev.dead4w.deepspace.DeepSpace;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.mixinhelpers.camera.new_camera_types.SableCameraTypes;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.arguments.EntityAnchorArgument.Anchor;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

import java.util.UUID;

/** Sable falls back to first person if the seat or its plot hasn't arrived yet. */
@EventBusSubscriber(modid = DeepSpace.MOD_ID, value = Dist.CLIENT)
public final class ShipCamera {
    private record View(LocalPlayer player, UUID seat, CameraType type, Vec3 localLook, int expires) {}
    private static View mounted;
    private static View pending;

    @SubscribeEvent
    static void transfer(ClientPlayerNetworkEvent.Clone event) {
        var old = event.getOldPlayer();
        var next = event.getNewPlayer();
        pending = null;
        if (mounted != null && mounted.player == old && old.tickCount <= mounted.expires
                && !old.isDeadOrDying() && SeamlessTransition.between(next.level().dimension(), old.level().dimension())) {
            pending = new View(next, mounted.seat, mounted.type, mounted.localLook, next.tickCount + 60);
        }
        mounted = null;
    }

    @SubscribeEvent
    static void frame(RenderFrameEvent.Pre event) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null) return;
        var seat = player.getVehicle();
        var type = mc.options.getCameraType();
        var ship = seat == null ? null : Sable.HELPER.getContaining(player.level(), seat.position());
        if (pending != null) {
            if (player != pending.player || player.tickCount > pending.expires
                    || (type != pending.type && type != CameraType.FIRST_PERSON)
                    || (seat != null && !seat.getUUID().equals(pending.seat))) {
                pending = null;
            } else if (ship != null) {
                type = pending.type;
                mc.options.setCameraType(type);
                Vec3 look = type == SableCameraTypes.SUB_LEVEL_VIEW_UNLOCKED
                        ? ship.logicalPose().transformNormal(pending.localLook) : pending.localLook;
                player.lookAt(Anchor.EYES, player.getEyePosition().add(look));
                mc.levelRenderer.needsUpdate();
                pending = null;
            } else {
                return;
            }
        }

        // The dismount packet can precede the dimension change by a frame.
        if (ship != null) {
            // Sable stores unlocked look in world axes and locked look in ship axes.
            boolean unlocked = type == SableCameraTypes.SUB_LEVEL_VIEW_UNLOCKED;
            if (unlocked || type == SableCameraTypes.SUB_LEVEL_VIEW) {
                Vec3 look = player.getLookAngle();
                if (unlocked) look = ship.logicalPose().transformNormalInverse(look);
                mounted = new View(player, seat.getUUID(), type, look, player.tickCount + 5);
            } else {
                mounted = null;
            }
        } else if (mounted != null && player.tickCount > mounted.expires) {
            mounted = null;
        }
    }

    @SubscribeEvent
    static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        mounted = pending = null;
    }
}
