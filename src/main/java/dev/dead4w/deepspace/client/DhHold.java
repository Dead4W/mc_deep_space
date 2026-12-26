package dev.dead4w.deepspace.client;

import com.seibel.distanthorizons.core.level.ClientLevelModule;
import com.seibel.distanthorizons.core.level.ClientLevelModule.ClientRenderState;
import com.seibel.distanthorizons.core.level.DhClientLevel;
import com.seibel.distanthorizons.core.level.DhClientServerLevel;
import com.seibel.distanthorizons.core.pos.DhSectionPos;
import com.seibel.distanthorizons.core.render.QuadTree.LodQuadTree;
import com.seibel.distanthorizons.core.render.QuadTree.LodRenderSection;
import com.seibel.distanthorizons.core.render.RenderParam;
import com.seibel.distanthorizons.core.util.math.DhVec3d;
import com.seibel.distanthorizons.api.objects.math.DhApiMat4f;
import dev.dead4w.deepspace.dh.DhFrame;
import dev.dead4w.deepspace.planet.Planet;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;

/**
 * Distant Horizons over a pole. The map is turned round there, so all its far ground has to be loaded anew, which takes
 * many seconds. Until the new ground is all there, the old one is drawn on, turned to where it lies now.
 * <p>
 * DH ticks its trees on a thread of its own, hence the lock.
 */
public final class DhHold {
    private DhHold() {}

    private static final long LONGEST = 120_000_000_000L, CHECK = 250_000_000L;

    /** What was loaded before the crossing, where the map had it: {@code by} leads from there to here. */
    private record Old(ClientLevelModule module, ClientRenderState state, SeamAfterimage.Shift by, int offset, double newX, long since) {}

    private static @Nullable Old old;
    private static @Nullable ClientLevelModule module;
    private static @Nullable Vec3 last;
    private static int offset;
    private static long nextCheck;

    public static synchronized boolean active() {
        return old != null;
    }

    /** DH is about to move the tree of {@code of} to the player. False: not this time, that tree is another's now. */
    public static synchronized boolean tick(ClientLevelModule of, LodQuadTree tree) {
        var level = Minecraft.getInstance().level;
        if (level == null || !here(of, level)) return true;
        if (module != of) {
            drop();
            module = of;
            last = null;
        }
        follow();
        var state = of.ClientRenderStateRef.get();
        return state != null && state.quadtree == tree;
    }

    private static boolean here(ClientLevelModule of, Object level) {
        var dh = com.seibel.distanthorizons.core.api.internal.SharedApi.tryGetDhClientWorld();
        if (dh == null) return false;
        for (var each : dh.getAllLoadedLevels())
            if (moduleOf(each) == of) {
                var wrapper = each instanceof com.seibel.distanthorizons.core.level.IDhClientLevel client ? client.getClientLevelWrapper() : null;
                return wrapper != null && wrapper.getWrappedMcObject() == level;
            }
        return false;
    }

    private static @Nullable ClientLevelModule moduleOf(Object level) {
        return level instanceof DhClientServerLevel both ? both.clientside : level instanceof DhClientLevel client ? client.clientside : null;
    }

    /** Sets the old ground aside as soon as the player is over a pole. */
    static synchronized void follow() {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        var planet = mc.level == null ? null : Planet.of(mc.level.dimension());
        if (module == null || player == null || planet == null) {
            last = null;
            return;
        }
        var at = player.position();
        var from = last;
        last = at;
        var by = from == null ? null : SeamAfterimage.across(mc.level, from, at);
        int before = offset;
        offset = DhFrame.offset();
        if (by == null || !by.pole()) return;
        offset = 0;
        var state = module.ClientRenderStateRef.get();
        if (state == null) return;
        if (old != null && old.offset == 0 && old.by.dz() == by.dz()
                && Math.floorMod(old.by.dx() - by.dx(), planet.circumference()) == 0) {
            // back where the old ground is at home
            module.ClientRenderStateRef.set(old.state);
            old = null;
            state.close();
            return;
        }
        drop();
        var dh = com.seibel.distanthorizons.core.api.internal.SharedApi.tryGetDhClientWorld();
        if (dh == null) return;
        for (var each : dh.getAllLoadedLevels())
            if (moduleOf(each) == module && each instanceof com.seibel.distanthorizons.core.level.IDhClientLevel client) {
                module.ClientRenderStateRef.set(new ClientRenderState(client, module.fullDataSourceProvider));
                old = new Old(module, state, by, before, at.x, System.nanoTime());
                nextCheck = System.nanoTime() + CHECK;
                return;
            }
    }

    /** DH is about to draw: the old ground, while the new one is not there. */
    public static synchronized void draw(RenderParam param) {
        if (moduleOf(param.dhClientLevel) != module) return;
        follow();
        var held = old;
        if (held == null) return;
        long now = System.nanoTime();
        if (now > nextCheck) {
            nextCheck = now + CHECK;
            var state = held.module.ClientRenderStateRef.get();
            if (state == null || now - held.since > LONGEST || complete(state.quadtree)) {
                drop();
                return;
            }
        }
        param.renderBufferHandler = held.state.renderBufferHandler;
        var eye = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        var planet = Planet.of(Minecraft.getInstance().level.dimension());
        // The player may be over the pole before the camera is
        if (planet == null || Math.abs(planet.wrapX(eye.x - held.newX)) > planet.halfC() / 2.0) return;
        var there = held.by.back(eye.x, eye.y, eye.z);
        param.exactCameraPosition = new DhVec3d(there.x + held.offset, there.y, there.z);
        turn(param.mcModelViewMatrix);
        turn(param.dhModelViewMatrix);
        param.dhMvmProjMatrix.set(param.dhProjectionMatrix);
        param.dhMvmProjMatrix.multiply(param.dhModelViewMatrix);
        param.dhInverseMvmProjectionMatrix.set(param.dhMvmProjMatrix);
        param.dhInverseMvmProjectionMatrix.invert();
    }

    /** Half a turn about the height, before what the matrix does. */
    private static void turn(DhApiMat4f m) {
        m.m00 = -m.m00;
        m.m10 = -m.m10;
        m.m20 = -m.m20;
        m.m30 = -m.m30;
        m.m02 = -m.m02;
        m.m12 = -m.m12;
        m.m22 = -m.m22;
        m.m32 = -m.m32;
    }

    /** Whether there is ground all round, as far as DH draws, and nothing more on its way. */
    private static boolean complete(LodQuadTree tree) {
        double radius = DhCurvature.radius();
        if (tree.getWaitingRenderLoadCount() > 0) return false;
        var sections = new ArrayList<LodRenderSection>();
        tree.populateListWithEnabledRenderSections(sections);
        var eye = last;
        if (sections.isEmpty() || eye == null) return false;
        for (int ring = 0; ring < 12; ring++) {
            double r = radius * 0.95 * ring * ring / 121 + 64;
            for (int i = 0; i < 16; i++) {
                double angle = (i + ring * 0.5) * Math.PI / 8;
                if (!SeamHorizon.ground(sections, (int) (eye.x + offset + r * Math.cos(angle)), (int) (eye.z + r * Math.sin(angle)))) return false;
            }
        }
        return true;
    }

    private static void drop() {
        if (old != null) old.state.close();
        old = null;
    }

    /** DH closes a level. */
    public static synchronized void closed(ClientLevelModule of) {
        if (module != of) return;
        drop();
        module = null;
        last = null;
    }
}
