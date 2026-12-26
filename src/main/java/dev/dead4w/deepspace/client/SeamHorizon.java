package dev.dead4w.deepspace.client;

import com.seibel.distanthorizons.core.pos.DhSectionPos;
import com.seibel.distanthorizons.core.render.QuadTree.LodRenderSection;
import dev.dead4w.deepspace.planet.Planet;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** Keep the globe behind DH while its render tree moves to the other side of a seam. */
public final class SeamHorizon {
    private SeamHorizon() {}

    private static Planet previous;
    private static double lastX;
    private static boolean waiting;
    private static long nextCheck;

    // DH's frame follows the x seam without a jump; only a pole crossing restarts it (DhFrame).
    static boolean waiting(Planet planet, Vec3 camera) {
        double x = camera.x + DhFrameClient.offset();
        DhHold.follow();
        if (DhHold.active()) {
            // DH still has the old ground to draw
            previous = planet;
            lastX = x;
            return waiting = false;
        }
        if (previous != planet) {
            previous = planet;
            waiting = false;
        } else if (Math.abs(lastX - x) > planet.halfC() * 0.75
                && Math.abs(Math.abs(camera.z) - planet.quarterC()) < Planet.BAND) {
            waiting = true;
            nextCheck = 0;
        }
        lastX = x;
        return waiting;
    }

    static void clear() {
        previous = null;
        waiting = false;
    }

    // Called on the render thread after DH snapshots enabled sections, before frustum culling.
    public static void check(List<LodRenderSection> sections) {
        if (!waiting || sections.isEmpty()) return;
        long now = System.nanoTime();
        if (now < nextCheck) return;
        nextCheck = now + 250_000_000L;
        var mc = net.minecraft.client.Minecraft.getInstance();
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        double radius = DhCurvature.radius();
        if (radius <= 0) return;
        for (int ring = 1; ring <= 3; ring++) {
            double r = radius * ring / 4;
            for (int i = 0; i < 12; i++) {
                double angle = i * Math.PI / 6;
                int x = (int) Math.floor(eye.x + DhFrameClient.offset() + r * Math.cos(angle));
                int z = (int) Math.floor(eye.z + r * Math.sin(angle));
                if (!ground(sections, x, z)) return;
            }
        }
        waiting = false;
    }

    /** Whether something is drawn there: a section DH has no data for yet can be drawn too, as nothing. */
    static boolean ground(List<LodRenderSection> sections, int x, int z) {
        for (var section : sections) {
            long pos = section.pos;
            int dx = x - DhSectionPos.getMinCornerBlockX(pos);
            int dz = z - DhSectionPos.getMinCornerBlockZ(pos);
            if (dx < 0 || dz < 0 || Math.max(dx, dz) >= DhSectionPos.getBlockWidth(pos)) continue;
            var container = section.renderBufferContainer;
            if (container == null || !container.buffersUploaded) continue;
            for (var buffer : container.getVboOpaqueWrappers()) if (buffer != null && buffer.getVertexCount() > 0) return true;
            for (var buffer : container.getVboTransparentWrappers()) if (buffer != null && buffer.getVertexCount() > 0) return true;
        }
        return false;
    }
}
