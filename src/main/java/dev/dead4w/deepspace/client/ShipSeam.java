package dev.dead4w.deepspace.client;

import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.SeamQuery;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.network.client.SubLevelSnapshotInterpolator;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;

/**
 * Ships over an edge of the map. Sable shows a ship a little behind the server, between the poses it was sent: from one
 * side of the map to the other, that is all across it, with whoever stands on it. The poses from before are brought
 * over instead, in the moment the player is, or for a ship the player is not on as soon as it is sent from there.
 */
public final class ShipSeam {
    private ShipSeam() {}

    /** Poses in a row from the other side than the player's: then the player was left behind, not late. */
    private static final int LATE = 20;
    private static int late;

    /** A pose sent for {@code ship}: the one to keep. */
    public static Pose3dc receive(ClientSubLevel ship, Pose3dc sent) {
        var mc = Minecraft.getInstance();
        var buffer = ship.getInterpolator().buffer;
        if (!mc.isSameThread() || mc.player == null || buffer.isEmpty()) return sent;
        var by = SeamAfterimage.across(ship.getLevel(), at(buffer.getLast().pose()), at(sent));
        boolean mine = mc.player.getVehicle() == null && Sable.HELPER.getTrackingSubLevel(mc.player) == ship;
        if (by == null) {
            if (mine) late = 0;
            return sent;
        }
        if (mine && ++late < LATE) {
            // The player is still, or already, on the other side
            var back = SeamAfterimage.across(ship.getLevel(), at(sent), at(buffer.getLast().pose()));
            if (back != null) return moved(sent, back);
        }
        late = 0;
        carry(ship, by);
        return sent;
    }

    /** The player has come over an edge: so has the ship under them. */
    public static void player(ClientLevel level, Vec3 from, Vec3 to) {
        var player = Minecraft.getInstance().player;
        if (player == null || Math.abs(to.x - from.x) < SeamQuery.NEAR || player.getVehicle() != null) return;
        if (!(Sable.HELPER.getTrackingSubLevel(player) instanceof ClientSubLevel ship)) return;
        var by = SeamAfterimage.across(level, from, to);
        var planet = Planet.of(level.dimension());
        if (by == null || planet == null || Math.abs(ship.logicalPose().position().x() - from.x) > planet.halfC() / 2.0) return;
        late = 0;
        carry(ship, by);
    }

    private static Vec3 at(Pose3dc pose) {
        return new Vec3(pose.position().x(), pose.position().y(), pose.position().z());
    }

    private static Pose3d moved(Pose3dc pose, SeamAfterimage.Shift by) {
        var to = new Pose3d(pose);
        var at = to.position();
        if (by.pole()) {
            at.set(by.dx() - at.x, at.y + by.dy(), by.dz() - at.z);
            to.orientation().rotateLocalY(Math.PI);
        } else at.add(by.dx(), by.dy(), by.dz());
        return to;
    }

    private static void carry(ClientSubLevel ship, SeamAfterimage.Shift by) {
        var poses = ship.getInterpolator();
        synchronized (poses.buffer) {
            poses.buffer.replaceAll(old -> new SubLevelSnapshotInterpolator.Snapshot(old.gameTick(), moved(old.pose(), by)));
        }
        for (var pose : new Pose3dc[]{poses.getInterpolatedPose(), ship.logicalPose(), ship.lastPose(), ship.renderPose()})
            if (pose instanceof Pose3d own) own.set(moved(own, by));
        ship.forceUpdateBounds();
        if (by.pole() && Sable.HELPER.getTrackingSubLevel(Minecraft.getInstance().player) == ship) forget();
    }

    private static Field turned;

    /** Sable turns the view with the ship: not by this half turn, which the view has made already. */
    private static void forget() {
        try {
            if (turned == null) {
                for (var field : net.minecraft.client.renderer.GameRenderer.class.getDeclaredFields())
                    if (field.getName().endsWith("sable$lastSubLevel")) turned = field;
                if (turned == null) return;
                turned.setAccessible(true);
            }
            turned.set(Minecraft.getInstance().gameRenderer, null);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }
}
