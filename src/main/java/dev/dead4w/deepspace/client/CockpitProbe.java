package dev.dead4w.deepspace.client;

import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.sable.CockpitTest;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.ClientSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Quaternionf;

import java.util.Locale;

/** Client half of {@link CockpitTest}: the camera against the ship, every frame. */
@EventBusSubscriber(modid = DeepSpace.MOD_ID, value = Dist.CLIENT)
final class CockpitProbe {
    private CockpitProbe() {}

    private static Vec3 baseLocal;
    private static Quaternionf baseRel;
    private static int seatedFrames;
    private static double phase = -2;
    private static int frames, anomalies, logged, unseated, ticks;
    private static double maxDev, maxAng, maxSplit;
    private static boolean wasSeated;
    private static Entity lastVehicle;
    private static boolean stopping;

    private static void log(String format, Object... args) {
        DeepSpace.LOG.info("[cockpit test] " + String.format(Locale.ROOT, format, args));
    }

    @SubscribeEvent
    static void clientTick(ClientTickEvent.Post e) {
        if (!CockpitTest.enabled()) return;
        var mc = Minecraft.getInstance();
        ticks++;
        if (CockpitTest.finished && !stopping) {
            stopping = true;
            summary();
            log("client: finished, closing");
            mc.execute(mc::stop);
            return;
        }
        var player = mc.player;
        if (player == null) return;
        Entity vehicle = player.getVehicle();
        boolean seated = vehicle != null;
        if (seated != wasSeated || vehicle != lastVehicle) {
            log("client tick %d: passenger %s -> %s, vehicle %s -> %s, player at %s", ticks, wasSeated, seated,
                    lastVehicle == null ? "none" : lastVehicle.getId(), vehicle == null ? "none" : vehicle.getId(), fmt(player.position()));
            if (wasSeated && !seated) unseated++;
            wasSeated = seated;
            lastVehicle = vehicle;
        }
    }

    @SubscribeEvent
    static void frame(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY || !CockpitTest.enabled()) return;
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || mc.level == null) return;
        double target = CockpitTest.target;
        if (target != phase) {
            if (phase >= 0) summary();
            phase = target;
            frames = anomalies = logged = unseated = 0;
            maxDev = maxAng = maxSplit = 0;
        }
        if (target < 0) return;
        Entity vehicle = player.getVehicle();
        if (vehicle == null) {
            // The server keeps the player seated throughout: a frame out of the seat is the bug.
            if (baseLocal != null) anomalies++;
            return;
        }
        if (!(Sable.HELPER.getContaining(mc.level, vehicle.position()) instanceof ClientSubLevel ship)) {
            if (logged++ < 40) log("frame: vehicle %d at %s is in no ship", vehicle.getId(), fmt(vehicle.position()));
            anomalies++;
            return;
        }
        float pt = mc.getTimer().getGameTimeDeltaPartialTick(true);
        var camera = e.getCamera();
        var pose = ship.renderPose(pt);
        Vec3 local = pose.transformPositionInverse(camera.getPosition());
        var q = pose.orientation();
        Quaternionf rel = new Quaternionf((float) q.x(), (float) q.y(), (float) q.z(), (float) q.w()).conjugate().mul(camera.rotation());
        // Where the player's feet are against the hull at either end of the tick: equal when seated.
        Vec3 start = ship.lastPose().transformPositionInverse(new Vec3(player.xo, player.yo, player.zo));
        Vec3 end = ship.logicalPose().transformPositionInverse(player.position());
        double split = start.distanceTo(end);
        maxSplit = Math.max(maxSplit, split);
        frames++;
        if (baseLocal == null) {
            if (target == 0 && ++seatedFrames > 60) {
                baseLocal = local;
                baseRel = new Quaternionf(rel);
                log("baseline: camera at %s against the ship, seat at %s", fmt(local), fmt(vehicle.position()));
            }
            return;
        }
        double dev = local.distanceTo(baseLocal);
        double ang = Math.toDegrees(new Quaternionf(baseRel).conjugate().mul(rel).angle());
        if (ang > 180) ang = 360 - ang;
        maxDev = Math.max(maxDev, dev);
        maxAng = Math.max(maxAng, ang);
        if (dev > 0.3 || ang > 3 || split > 0.3) {
            anomalies++;
            if (logged++ < 40) {
                var interp = SubLevelContainer.getContainer(mc.level) instanceof ClientSubLevelContainer c ? c.getInterpolation() : null;
                log("frame anomaly @%.0f: pt %.3f, camera off %.2f blocks %.1f deg, local %s, feet start %s end %s (split %.2f), "
                                + "player %s xo %s, last pose %s, logical pose %s, render pose %s, tick pointer %s, tracking %s",
                        target, pt, dev, ang, fmt(local), fmt(start), fmt(end), split, fmt(player.position()),
                        fmt(new Vec3(player.xo, player.yo, player.zo)), fmt(ship.lastPose().position()),
                        fmt(ship.logicalPose().position()), fmt(pose.position()),
                        interp == null ? "?" : String.format(Locale.ROOT, "%.2f", interp.getTickPointer()),
                        Sable.HELPER.getTrackingSubLevel(player) == null ? "none" : "ship");
            }
        }
    }

    private static void summary() {
        log("summary @%.0f blocks/s: %d frames, %d anomalies, camera off up to %.2f blocks / %.1f deg, feet split up to %.2f, unseated %d",
                phase, frames, anomalies, maxDev, maxAng, maxSplit, unseated);
    }

    private static String fmt(Vec3 v) {
        return String.format(Locale.ROOT, "(%.2f %.2f %.2f)", v.x, v.y, v.z);
    }

    private static String fmt(org.joml.Vector3dc v) {
        return String.format(Locale.ROOT, "(%.2f %.2f %.2f)", v.x(), v.y(), v.z());
    }
}
