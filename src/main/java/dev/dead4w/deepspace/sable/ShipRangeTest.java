package dev.dead4w.deepspace.sable;

import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.DeepSpaceConfig;
import dev.dead4w.deepspace.mixin.sable.SableTrackingInvoker;
import dev.dead4w.deepspace.network.ShipGhostPayload;
import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.Space;
import dev.dead4w.deepspace.planet.SpaceSectors;
import dev.ryanhcode.sable.SableConfig;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Self-test of the ship range ({@code /deepspace ships test}, or {@code -Ddeepspace.selftest=ships} on a dedicated
 * server, which then stops). No player is needed: an observer stands in Earth's space sector 1_0, 50 blocks from
 * its edge with sector 2_0 (1 500 000 blocks from the Earth, out of its globe). Test ships are made around it:
 * <pre>
 *   A  sector 2_0, ~150 blocks away, over the edge   → shown over the edge, kept loaded
 *   B  sector 1_0, ~50 000 blocks away               → networked by Sable, kept loaded
 *   C  sector 1_0, ~150 000 blocks away              → not networked, unloaded
 *   D  sector 2_0, ~99 000 blocks away, over the edge → shown over the edge, kept loaded
 *   E  sector 2_0, ~103 000 blocks away              → not shown, unloaded
 * </pre>
 * Nothing else keeps their chunks loaded: without the ship range Sable would put all five away at once.
 */
@EventBusSubscriber(modid = DeepSpace.MOD_ID)
public final class ShipRangeTest {
    private ShipRangeTest() {}

    private static final int CHECK_NOW = 20, CHECK_LOADED = 120;
    private static final Vector3d EYE = new Vector3d(499_950, 200, 0);

    private static @Nullable ShipRangeTest.Run run;

    private static final class Run {
        final Consumer<String> out;
        final boolean stop;
        int tick;
        ServerLevel near, far;
        final Map<String, ServerSubLevel> ships = new LinkedHashMap<>();
        final List<String> failed = new ArrayList<>();
        int passed;

        Run(Consumer<String> out, boolean stop) {
            this.out = out;
            this.stop = stop;
        }

        void check(boolean ok, String what) {
            if (ok) passed++;
            else failed.add(what);
            out.accept((ok ? "PASS  " : "FAIL  ") + what);
        }
    }

    /** Starts the test; {@code out} gets the report line by line. False if one is running. */
    public static boolean start(Consumer<String> out, boolean stopServer) {
        if (run != null) return false;
        run = new Run(out, stopServer);
        return true;
    }

    @SubscribeEvent
    static void started(ServerStartedEvent e) {
        if ("ships".equals(System.getProperty("deepspace.selftest")))
            start(l -> DeepSpace.LOG.info("[ship range test] {}", l), true);
    }

    @SubscribeEvent
    static void tick(ServerTickEvent.Post e) {
        Run r = run;
        if (r == null) return;
        try {
            step(e.getServer(), r);
        } catch (RuntimeException ex) {
            DeepSpace.LOG.error("Ship range test failed", ex);
            r.check(false, "no exception (" + ex + ")");
            finish(e.getServer(), r);
        }
    }

    private static void step(MinecraftServer server, Run r) {
        int t = r.tick++;
        if (t == 0) {
            r.near = SpaceSectors.level(server, Space.key(Planet.OVERWORLD, 1, 0));
            r.far = SpaceSectors.level(server, Space.key(Planet.OVERWORLD, 2, 0));
            ShipRange.observe(r.near.dimension(), EYE);
            r.out.accept(String.format(java.util.Locale.ROOT, "Observer in %s at %.0f %.0f %.0f, ship range %.0f",
                    r.near.dimension().location(), EYE.x, EYE.y, EYE.z, DeepSpaceConfig.shipRange()));
            make(r, "A", r.far, -499_900);
            make(r, "B", r.near, 449_950);
            make(r, "C", r.near, 349_950);
            make(r, "D", r.far, -401_000);
            make(r, "E", r.far, -397_000);
            for (var s : r.ships.entrySet())
                r.out.accept(String.format(java.util.Locale.ROOT, "Ship %s in %s, %.0f blocks from the observer",
                        s.getKey(), s.getValue().getLevel().dimension().location().getPath(), distance(r, s.getValue())));
            return;
        }
        if (t == CHECK_NOW) checkNow(r);
        if (t == CHECK_LOADED) {
            checkLoaded(r);
            finish(server, r);
        }
    }

    private static void make(Run r, String name, ServerLevel level, int x) {
        ServerSubLevel ship = ShipGhosts.build(level, new BlockPos(x, 200, 0), 3, "Range test " + name);
        r.check(ship != null, "ship " + name + " assembled");
        if (ship != null) r.ships.put(name, ship);
    }

    private static double distance(Run r, ServerSubLevel ship) {
        return Space.toGlobal(ship.getLevel().dimension(), ship.logicalPose().position())
                .distance(Space.toGlobal(r.near.dimension(), EYE));
    }

    private static void checkNow(Run r) {
        double range = DeepSpaceConfig.shipRange();
        r.check(range == 100_000, "ship range is 100 000 (" + range + ")");
        double sable = SableConfig.SUB_LEVEL_TRACKING_RANGE.getAsDouble();
        r.check(ShipRange.tracking(r.near) == range, "Sable's tracking range in space is the ship range");
        r.check(ShipRange.tracking(r.near.getServer().overworld()) == sable,
                "Sable's tracking range on a planet stays its own (" + sable + ")");

        // Sable's own decision, with the observer as the player
        var player = FakePlayerFactory.getMinecraft(r.near);
        player.setPos(EYE.x, EYE.y, EYE.z);
        if (SubLevelContainer.getContainer(r.near) instanceof ServerSubLevelContainer c) {
            var tracking = (SableTrackingInvoker) c.trackingSystem();
            ServerSubLevel b = r.ships.get("B"), cc = r.ships.get("C");
            if (b != null) r.check(tracking.deep_space$shouldLoad(player, b.logicalPose().position()),
                    String.format("B (same sector, %.0f blocks) is networked by Sable", distance(r, b)));
            if (cc != null) r.check(!tracking.deep_space$shouldLoad(player, cc.logicalPose().position()),
                    String.format("C (same sector, %.0f blocks) is not networked by Sable", distance(r, cc)));
        } else r.check(false, "sector 1_0 has a Sable container");

        // over the edge
        List<ServerLevel> space = new ArrayList<>();
        for (ServerLevel l : r.near.getServer().getAllLevels()) if (Space.is(l)) space.add(l);
        var shown = ShipGhosts.near(space, r.near.dimension(), Space.toGlobal(r.near.dimension(), EYE), range, Set.of(), null);
        for (String n : List.of("A", "D", "E", "B", "C")) {
            ServerSubLevel s = r.ships.get(n);
            if (s == null) continue;
            boolean want = n.equals("A") || n.equals("D");
            String where = n.equals("B") || n.equals("C") ? "same sector" : "over the edge";
            r.check(shown.containsKey(s.getUniqueId()) == want, String.format("%s (%s, %.0f blocks) is %s over the edge",
                    n, where, distance(r, s), want ? "shown" : "not shown"));
        }

        ServerSubLevel a = r.ships.get("A");
        if (a != null) {
            var pose = ShipGhosts.pose(a, r.near.dimension());
            Vector3d local = new Vector3d(pose.x(), pose.y(), pose.z());
            Vector3d expected = new Vector3d(500_100 + 1.5, 201.5, 1.5); // A's centre in sector 1_0's coordinates
            r.check(local.distance(expected) < 30, String.format(java.util.Locale.ROOT,
                    "A is drawn in sector 1_0 at %.1f %.1f %.1f (its centre over the edge: %.1f %.1f %.1f)",
                    local.x, local.y, local.z, expected.x, expected.y, expected.z));
            ShipGhostPayload blocks = ShipGhosts.blocks(a, r.near.getServer().getTickCount());
            r.check(blocks != null && blocks.cells().length == 27, "A's 27 blocks are sent ("
                    + (blocks == null ? "none" : blocks.cells().length) + ")");
            if (blocks != null) {
                FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
                ShipGhostPayload.CODEC.encode(buf, blocks);
                int bytes = buf.readableBytes();
                ShipGhostPayload back = ShipGhostPayload.CODEC.decode(buf);
                r.check(Arrays.equals(back.cells(), blocks.cells()) && Arrays.equals(back.states(), blocks.states())
                                && back.minX() == blocks.minX() && back.sx() == blocks.sx(),
                        "A's blocks come through the network codec unchanged (" + bytes + " bytes)");
            }
        }
    }

    private static void checkLoaded(Run r) {
        double secs = CHECK_LOADED / 20.0;
        for (var s : r.ships.entrySet()) {
            String n = s.getKey();
            boolean want = n.equals("A") || n.equals("B") || n.equals("D");
            boolean loaded = !s.getValue().isRemoved();
            r.check(loaded == want, String.format(java.util.Locale.ROOT, "%s (%.0f blocks) is %s after %.0f s",
                    n, distance(r, s.getValue()), want ? "still loaded" : "unloaded", secs));
        }
    }

    private static void finish(MinecraftServer server, Run r) {
        ShipRange.stopObserving();
        for (ServerSubLevel s : r.ships.values()) {
            if (s.isRemoved()) continue;
            var c = SubLevelContainer.getContainer(s.getLevel());
            if (c != null) c.removeSubLevel(s, SubLevelRemovalReason.REMOVED);
        }
        String summary = r.failed.isEmpty() ? "ALL " + r.passed + " CHECKS PASSED"
                : r.failed.size() + " FAILED, " + r.passed + " passed";
        r.out.accept(summary);
        run = null;
        if (r.stop) server.halt(false);
    }
}
