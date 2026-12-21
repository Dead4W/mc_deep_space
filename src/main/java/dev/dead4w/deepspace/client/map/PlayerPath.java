package dev.dead4w.deepspace.client.map;

import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.api.DeepSpaceHooks;
import dev.dead4w.deepspace.client.ShipFrame;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.ClientSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.Space;
import dev.dead4w.deepspace.planet.Trajectory;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

/**
 * The player's motion in space and the path ahead of it, for the maps. The velocity is measured from where the
 * player was over the last ticks (riding a ship, the ship's), in the frame's own coordinates, so a sector edge does
 * not break it. The path ({@link Trajectory}) is worked out off the render thread and kept for a while.
 */
@EventBusSubscriber(modid = DeepSpace.MOD_ID, value = Dist.CLIENT)
public final class PlayerPath {
    private PlayerPath() {}

    private static final int N = 10;
    private static final Vector3d[] RING = new Vector3d[N];
    private static final double[] TIME = new double[N];
    private static int count, head;
    private static double clock, lastPointer = Double.NaN;
    private static @Nullable ResourceKey<Level> dim;
    private static boolean frameKnown;
    private static @Nullable Planet frame;

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post e) {
        LocalPlayer p = Minecraft.getInstance().player;
        ResourceKey<Level> d = p == null ? null : p.level().dimension();
        if (d == null || !Space.is(d)) {
            count = 0;
            dim = d;
            frameKnown = false;
            return;
        }
        Planet f = Space.frame(d);
        if (!frameKnown || f != frame) count = 0;
        frame = f;
        frameKnown = true;
        dim = d;
        clock += step(p);
        RING[head] = rel(d, p.getX(), p.getY(), p.getZ());
        TIME[head] = clock;
        head = (head + 1) % N;
        count = Math.min(N, count + 1);
    }

    // A ship, and a player flying off one, advance by Sable's interpolation clock, which
    // runs a few percent fast or slow while it catches up with the server. Per client tick
    // the speed would swing by as much; measured on that clock it is the body's own.
    private static double step(LocalPlayer p) {
        double pointer = Double.NaN;
        if (SubLevelContainer.getContainer(p.level()) instanceof ClientSubLevelContainer c && !c.getInterpolation().isStopped())
            pointer = c.getInterpolation().getTickPointer();
        double step = pointer - lastPointer;
        lastPointer = pointer;
        boolean sable = p.isPassenger() || Sable.HELPER.getTrackingSubLevel(p) != null || ShipFrame.drift(p).lengthSqr() > 0;
        return sable && step >= 0 && step <= 6 ? step : 1;
    }

    /** Position from the frame's body of a position in sector {@code d}. */
    static Vector3d rel(ResourceKey<Level> d, double x, double y, double z) {
        return new Vector3d(x + (double) Space.ix(d) * Space.SECTOR, y, z + (double) Space.iz(d) * Space.SECTOR);
    }

    /** In space now (the frame and the velocity mean something). */
    public static boolean inSpace() {
        return frameKnown;
    }

    public static @Nullable Planet frame() {
        return frame;
    }

    /** Velocity in the frame, blocks/tick. */
    public static Vector3d velocity() {
        if (count < 2) return new Vector3d();
        int last = (head - 1 + N) % N, first = (head - count + N) % N;
        double span = TIME[last] - TIME[first];
        // The clock may hold while server updates are late; the ships hold with it.
        if (span < 0.5) span = count - 1;
        return new Vector3d(RING[last]).sub(RING[first]).div(span);
    }

    /** Global position of the player now (on a planet: where its map point is in space). */
    public static @Nullable Vector3d global(float partial) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return null;
        var pos = p.getPosition(partial);
        ResourceKey<Level> d = p.level().dimension();
        if (Space.is(d)) return DeepSpaceHooks.displayPosition(p.level(), pos);
        Planet planet = Planet.of(d);
        return planet == null ? null : planet.toSpace(pos.x, pos.y, pos.z);
    }

    // ---- the path ahead, per horizon ---------------------------------------------------------------------------

    private static final class Slot {
        Trajectory.Path path = Trajectory.Path.EMPTY;
        long made = Long.MIN_VALUE;
        @Nullable CompletableFuture<Trajectory.Path> pending;
    }

    private static final Map<Double, Slot> SLOTS = new HashMap<>();

    /**
     * The path for the next {@code horizon} ticks, as last worked out; a new one is begun every {@code every} ticks.
     * Empty off space.
     */
    public static Trajectory.Path path(double horizon, int every) {
        Slot s = SLOTS.computeIfAbsent(horizon, h -> new Slot());
        if (s.pending != null && s.pending.isDone()) {
            s.path = s.pending.getNow(s.path);
            s.pending = null;
        }
        LocalPlayer p = Minecraft.getInstance().player;
        if (!inSpace() || p == null || dim == null) {
            s.path = Trajectory.Path.EMPTY;
            return s.path;
        }
        long now = p.level().getGameTime();
        if (s.pending == null && now - s.made >= every) {
            s.made = now;
            var pos = p.position();
            Vector3d rel = rel(dim, pos.x, pos.y, pos.z), vel = velocity();
            Planet f = frame;
            double t0 = Planet.time();
            boolean gravity = !p.getAbilities().flying;
            s.pending = CompletableFuture.supplyAsync(() -> Trajectory.predict(f, rel, vel, t0, horizon, gravity, 6000),
                    Util.backgroundExecutor()).exceptionally(t -> {
                        DeepSpace.LOG.warn("Trajectory failed", t);
                        return Trajectory.Path.EMPTY;
                    });
        }
        return s.path;
    }
}
