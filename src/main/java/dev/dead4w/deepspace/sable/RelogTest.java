package dev.dead4w.deepspace.sable;

import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.Space;
import dev.dead4w.deepspace.planet.SpaceSectors;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Self-test of logging back in aboard a ship in flight ({@code -Ddeepspace.selftest=relog} on a dedicated server,
 * a client with the same property joining it: {@code client.RelogProbe} reconnects and respawns on its own).
 * The ship flies at {@link #SPEED} towards a sector edge and keeps flying while the player is away, so it crosses
 * into the next sector (a new sub-level in another level) before they are back:
 * <ol>
 * <li>seated in its cockpit, the player is disconnected; back, they must stand aboard;</li>
 * <li>standing on deck, with their spawn set aboard, the same towards the other edge;</li>
 * <li>killed, they must respawn aboard.</li>
 * </ol>
 * Aboard means inside the ship's hull, measured by the server, every tick of {@link #SAMPLES} after the client
 * confirmed. Log lines start with "[relog test]"; the last one says PASS or FAIL.
 */
@EventBusSubscriber(modid = DeepSpace.MOD_ID)
public final class RelogTest {
    private RelogTest() {}

    public static boolean enabled() {
        return "relog".equals(System.getProperty("deepspace.selftest"));
    }

    private static final String NAME = "Relog test";
    /** Blocks per second. */
    private static final double SPEED = 1500;
    private static final double START_X = 494_000, KICK_X = 498_000;
    private static final int SAMPLES = 100;

    private enum Phase { SETUP, FLY_SEATED, CHECK_SEATED, FLY_STANDING, CHECK_STANDING, CHECK_RESPAWN, DONE }

    private static Phase phase = Phase.SETUP;
    private static ServerPlayer player;
    private static ServerSubLevel ship;
    private static int tick, held, samples, aboard, stopAt = -1;
    private static double dir = 1;
    private static final List<String> results = new ArrayList<>();

    private static void log(String format, Object... args) {
        DeepSpace.LOG.info("[relog test] " + String.format(Locale.ROOT, format, args));
    }

    @SubscribeEvent
    static void login(PlayerEvent.PlayerLoggedInEvent e) {
        if (!enabled() || !(e.getEntity() instanceof ServerPlayer p)) return;
        start(p, "login");
    }

    @SubscribeEvent
    static void respawn(PlayerEvent.PlayerRespawnEvent e) {
        if (!enabled() || !(e.getEntity() instanceof ServerPlayer p)) return;
        start(p, "respawn");
    }

    private static void start(ServerPlayer p, String how) {
        player = p;
        tick = 0;
        held = 0;
        samples = 0;
        aboard = 0;
        log("%s in %s at %s, phase %s", how, p.level().dimension().location(), fmt(p.position()), phase);
    }

    @SubscribeEvent
    static void tick(ServerTickEvent.Post e) {
        if (!enabled()) return;
        var server = e.getServer();
        if (stopAt >= 0 && server.getTickCount() >= stopAt) {
            stopAt = -1;
            server.halt(false);
            return;
        }
        ship = find(server);
        if (ship != null) {
            drive(ship);
            // The ship keeps flying (and is simulated) with nobody near it, as with other players around.
            ShipRange.stopObserving();
            ShipRange.observe(ship.getLevel().dimension(), new Vector3d(ship.logicalPose().position()));
        }
        if (player == null || player.hasDisconnected() || player.isRemoved()) return;
        tick++;
        switch (phase) {
            case SETUP -> setup(server);
            case FLY_SEATED -> kickNear(1, "seated", Phase.CHECK_SEATED);
            case CHECK_SEATED -> {
                if (check("seated relog")) {
                    // Their spawn on deck, where they stand; then back towards the edge they crossed.
                    Vec3 local = ship.logicalPose().transformPositionInverse(player.position());
                    player.setRespawnPosition(ship.getLevel().dimension(), BlockPos.containing(local), 0, true, false);
                    log("spawn set aboard at plot %s in %s", BlockPos.containing(local), ship.getLevel().dimension().location());
                    dir = -1;
                    phase = Phase.FLY_STANDING;
                }
            }
            case FLY_STANDING -> kickNear(-1, "standing", Phase.CHECK_STANDING);
            case CHECK_STANDING -> {
                if (check("standing relog")) {
                    phase = Phase.CHECK_RESPAWN;
                    log("killing the player");
                    player.kill();
                }
            }
            case CHECK_RESPAWN -> {
                if (!player.isDeadOrDying() && check("respawn aboard")) {
                    phase = Phase.DONE;
                    boolean pass = results.stream().allMatch(r -> r.startsWith("PASS"));
                    results.forEach(r -> log("%s", r));
                    log("%s", pass ? "PASS" : "FAIL");
                    player.connection.disconnect(Component.literal("relog test: done"));
                    stopAt = server.getTickCount() + 40;
                }
            }
            case DONE -> {}
        }
    }

    private static void setup(MinecraftServer server) {
        ServerLevel space = SpaceSectors.level(server, Space.key(Planet.OVERWORLD, 2, 0));
        if (tick == 20) {
            player.setGameMode(GameType.CREATIVE);
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
            player.teleportTo(space, START_X + 3.5, 201, 3.5, -90, 0);
            log("player sent to %s", space.dimension().location());
        } else if (tick == 100) {
            if (player.level() != space) {
                log("player is not in space, giving up");
                phase = Phase.DONE;
                return;
            }
            build(space);
            phase = Phase.FLY_SEATED;
        }
    }

    /** Disconnect the player a second or two before the ship reaches the sector edge it flies at. */
    private static void kickNear(double towards, String how, Phase next) {
        if (ship == null) return;
        double x = ship.logicalPose().position().x();
        if (towards * x < KICK_X || dir != towards) return;
        log("disconnecting the player (%s), ship at %s in %s, player at %s", how, fmt(ship.logicalPose().position()),
                ship.getLevel().dimension().location(), fmt(player.position()));
        phase = next;
        player.connection.disconnect(Component.literal("relog test: " + how));
    }

    /** True once {@link #SAMPLES} ticks after the client confirmed were counted; records the result. */
    private static boolean check(String what) {
        if (ShipBoarding.boarding(player)) {
            if (held++ % 20 == 0) log("%s: held aboard for the client (%d ticks)", what, held);
            return false;
        }
        boolean on = ship != null && player.level() == ship.getLevel() && inside(ship, player.position());
        if (on) aboard++;
        if (samples++ % 20 == 0 || !on) {
            log("%s: tick %d %s, player %s in %s, ship %s in %s", what, samples, on ? "aboard" : "OFF the ship",
                    fmt(player.position()), player.level().dimension().location(),
                    ship == null ? "none" : fmt(ship.logicalPose().position()),
                    ship == null ? "-" : ship.getLevel().dimension().location());
        }
        if (samples < SAMPLES) return false;
        results.add(String.format(Locale.ROOT, "%s %s: held %d ticks for the client, aboard %d/%d",
                aboard == SAMPLES ? "PASS" : "FAIL", what, held, aboard, SAMPLES));
        log("%s", results.getLast());
        return true;
    }

    /** In the hull as the ship is now, or as it was a tick ago (Sable carries players by the last tick's motion). */
    private static boolean inside(ServerSubLevel ship, Vec3 world) {
        return inBox(ship, ship.logicalPose().transformPositionInverse(world))
                || inBox(ship, ship.lastPose().transformPositionInverse(world));
    }

    private static boolean inBox(ServerSubLevel ship, Vec3 local) {
        var box = ship.getPlot().getBoundingBox();
        double m = 2;
        return box != null && local.x >= box.minX() - m && local.x <= box.maxX() + 1 + m
                && local.y >= box.minY() - m && local.y <= box.maxY() + 1 + m
                && local.z >= box.minZ() - m && local.z <= box.maxZ() + 1 + m;
    }

    private static ServerSubLevel find(MinecraftServer server) {
        if (ship != null && !ship.isRemoved() && ship.getPlot().getBoundingBox() != null) return ship;
        for (ServerLevel level : server.getAllLevels()) {
            if (!Space.is(level) || SubLevelContainer.getContainer(level) == null) continue;
            for (var s : SubLevelContainer.getContainer(level).getAllSubLevels()) {
                if (s instanceof ServerSubLevel sub && !sub.isRemoved() && NAME.equals(sub.getName())
                        && sub.getPlot().getBoundingBox() != null) {
                    if (ship != null) log("ship is now %s in %s", sub.getUniqueId(), level.dimension().location());
                    return sub;
                }
            }
        }
        return null;
    }

    private static void drive(ServerSubLevel ship) {
        RigidBodyHandle h = RigidBodyHandle.of(ship);
        if (h == null || !h.isValid()) return;
        Vector3d v = h.getLinearVelocity(new Vector3d());
        Vector3d w = h.getAngularVelocity(new Vector3d());
        h.addLinearAndAngularVelocity(new Vector3d(dir * SPEED, 0, 0).sub(v), w.negate());
    }

    /** A 7x7 floor, walls in front and behind, a pillar; the seat in the middle (as {@code CockpitTest}). */
    private static void build(ServerLevel level) {
        BlockPos o = BlockPos.containing(START_X, 199, 0);
        List<BlockPos> blocks = new ArrayList<>();
        for (int x = 0; x < 7; x++)
            for (int z = 0; z < 7; z++) {
                blocks.add(o.offset(x, 0, z));
                if (x == 6 || x == 0) for (int y = 1; y < 4; y++) blocks.add(o.offset(x, y, z));
            }
        for (int y = 1; y < 4; y++) blocks.add(o.offset(3, y, 6));
        for (BlockPos p : blocks) level.setBlock(p, Blocks.IRON_BLOCK.defaultBlockState(), 3);
        var built = SubLevelAssemblyHelper.assembleBlocks(level, o, blocks, new BoundingBox3i(o, o.offset(6, 3, 6)));
        if (built == null) {
            log("assembly failed");
            phase = Phase.DONE;
            return;
        }
        built.setName(NAME);
        ship = built;
        Vec3 plot = built.logicalPose().transformPositionInverse(new Vec3(o.getX() + 3.5, o.getY() + 1, o.getZ() + 3.5));
        var seat = new ArmorStand(EntityType.ARMOR_STAND, level);
        seat.setNoGravity(true);
        seat.setInvisible(true);
        seat.moveTo(plot.x, plot.y, plot.z, -90, 0);
        level.addFreshEntity(seat);
        log("ship %s built at %s, seated %s", built.getUniqueId(), fmt(built.logicalPose().position()),
                player.startRiding(seat, true));
    }

    private static String fmt(Vec3 v) {
        return String.format(Locale.ROOT, "(%.1f %.1f %.1f)", v.x, v.y, v.z);
    }

    private static String fmt(org.joml.Vector3dc v) {
        return String.format(Locale.ROOT, "(%.1f %.1f %.1f)", v.x(), v.y(), v.z());
    }
}
