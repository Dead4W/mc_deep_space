package dev.dead4w.deepspace.mixin.sable;

import dev.ryanhcode.sable.companion.math.JOMLConversion;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.tracking_points.SubLevelTrackingPointSavedData;
import dev.ryanhcode.sable.sublevel.tracking_points.TrackingPoint;
import net.minecraft.server.level.ServerPlayer;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.UUID;

/**
 * Sable saves a player's place aboard as the ship sees them now. But it carries a player in their tick by the ship's
 * motion of the tick before, its physics moving the ship on afterwards: on a ship in flight a player the server
 * carries (their client silent, or saved between ticks) stands where the ship was a tick ago, and that place, as
 * the ship is now, is a tick's flight behind it (75 blocks at 1500 blocks a second), outside the hull. They logged
 * back in to empty space. Where the place lies outside the hull as the ship is now but inside it as it was a tick
 * ago, that is the place.
 */
@Mixin(value = SubLevelTrackingPointSavedData.class, remap = false)
public abstract class SableLoginPointPoseMixin {
    private static final double MARGIN = 2;

    @Inject(method = "generateTrackingPoint(Lnet/minecraft/server/level/ServerPlayer;Ldev/ryanhcode/sable/sublevel/ServerSubLevel;)Ljava/util/UUID;",
            at = @At("RETURN"))
    private void deep_space$placeAboard(ServerPlayer player, ServerSubLevel ship, CallbackInfoReturnable<UUID> cir) {
        UUID id = cir.getReturnValue();
        var self = (SubLevelTrackingPointSavedData) (Object) this;
        TrackingPoint point = id == null ? null : self.getTrackingPoint(id);
        if (point == null || ship == null || inHull(ship, point.point())) return;
        Vector3d before = ship.lastPose().transformPositionInverse(JOMLConversion.toJOML(player.position()));
        if (!inHull(ship, before)) return;
        self.setTrackingPoint(id, new TrackingPoint(point.inSubLevel(), point.subLevelID(), point.lastSavedSubLevelPointer(),
                before, point.globalPlaceholderPosition()));
    }

    private static boolean inHull(ServerSubLevel ship, Vector3dc local) {
        var box = ship.getPlot().getBoundingBox();
        return box != null && local.x() >= box.minX() - MARGIN && local.x() <= box.maxX() + 1 + MARGIN
                && local.y() >= box.minY() - MARGIN && local.y() <= box.maxY() + 1 + MARGIN
                && local.z() >= box.minZ() - MARGIN && local.z() <= box.maxZ() + 1 + MARGIN;
    }
}
