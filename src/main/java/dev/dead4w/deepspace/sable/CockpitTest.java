package dev.dead4w.deepspace.sable;

import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.Space;
import dev.dead4w.deepspace.planet.SpaceSectors;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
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
 * Diagnostic ({@code -Ddeepspace.selftest=cockpit}, single player): puts the player in space, seats them in a small
 * ship and flies it along +x at rising speeds up to 100 000 blocks/s. The client side ({@code CockpitProbe}) logs
 * the camera against the ship every frame. Log lines start with "[cockpit test]".
 */
@EventBusSubscriber(modid = DeepSpace.MOD_ID)
public final class CockpitTest {
    private CockpitTest() {}

    public static boolean enabled() {
        String test = System.getProperty("deepspace.selftest");
        return test != null && (test.equals("cockpit") || test.startsWith("cockpit:") || flight());
    }

    /**
     * {@code -Ddeepspace.selftest=flight}: the same ship, flown for speed. Longer phases, the ship turned back before
     * the sector's edge except in the last phase ({@link #CROSSING}), which flies on through the edges. Tick and frame
     * times are logged for each phase, with the client's frame limit off.
     */
    public static boolean flight() {
        return "flight".equals(System.getProperty("deepspace.selftest"));
    }

    private static final double CROSSING = 100_001;
    private static final FlightMeter TICKS = new FlightMeter();
    private static PacketMeter packets;
    private static long packetsSince;
    private static double direction = 1;

    /**
     * Blocks per second, each held {@link #HOLD} ticks. {@code -Ddeepspace.selftest=cockpit:2000} stops at that
     * speed and closes the game with the player seated and the ship flying on: the save to log back in aboard.
     */
    private static final double[] SPEEDS = flight() ? new double[]{0, 100, 1_000, 10_000, 100_000, CROSSING, 1} : topSpeed(new double[]{0, 1_000, 2_000, 3_000, 4_000, 5_000, 6_000, 8_000, 10_000, 20_000, 50_000, 100_000});

    private static double[] topSpeed(double[] speeds) {
        String test = System.getProperty("deepspace.selftest", "");
        if (!test.startsWith("cockpit:")) return speeds;
        double top = Double.parseDouble(test.substring("cockpit:".length()));
        return java.util.Arrays.stream(speeds).filter(s -> s <= top).toArray();
    }
    private static final int HOLD = flight() ? 100 : 80;
    private static final int SETTLE = 60;
    private static final double START_X = -480_000;

    /** The speed the server now drives the ship at (blocks/s), or -1. Read by the client probe. */
    public static volatile double target = -1;
    /** A block set in empty space in the slow phases, or null. */
    public static volatile BlockPos marker;
    /** Set once the run is over: the client probe then closes the game. */
    public static volatile boolean finished;

    private static ServerPlayer player;
    private static ServerSubLevel ship;
    private static ArmorStand seat;
    private static int tick = -1;

    @SubscribeEvent
    static void join(PlayerEvent.PlayerLoggedInEvent e) {
        if (!enabled() || !(e.getEntity() instanceof ServerPlayer p) || player != null) return;
        player = p;
        tick = 0;
    }

    private static void log(String format, Object... args) {
        DeepSpace.LOG.info("[cockpit test] " + String.format(Locale.ROOT, format, args));
    }

    @SubscribeEvent
    static void tickStart(ServerTickEvent.Pre e) {
        if (flight() && target >= 0) TICKS.begin();
    }

    /** After a sector crossing the ship and its seat are new ones: the player's seat leads to them. */
    private static void follow() {
        if (!(player.getVehicle() instanceof ArmorStand mount) || mount.isRemoved()) return;
        if (Sable.HELPER.getContaining(player.level(), mount.blockPosition()) instanceof ServerSubLevel now && now != ship) {
            seat = mount;
            ship = now;
            log("ship followed to %s at %s", player.level().dimension().location(), fmt(ship.logicalPose().position()));
        }
    }

    private static void tickSummary() {
        log("server @%.0f blocks/s: ticks %s; %d chunks loaded in %s", target, TICKS,
                player.serverLevel().getChunkSource().getLoadedChunksCount(), player.level().dimension().location().getPath());
        TICKS.reset();
        long since = packetsSince;
        packetsSince = System.nanoTime();
        if (packets != null && since != 0) log("packets @%.0f blocks/s:%s", target, packets.summary((packetsSince - since) / 1e9));
    }

    @SubscribeEvent
    static void tick(ServerTickEvent.Post e) {
        if (tick < 0 || player == null) return;
        if (flight() && target >= 0) TICKS.end();
        try {
            step(e.getServer().getTickCount());
        } catch (RuntimeException ex) {
            DeepSpace.LOG.error("[cockpit test] failed", ex);
            end();
        }
    }

    private static void step(int now) {
        int t = tick++;
        // Sector 2_0, 1.5 million blocks and more from the Earth: deep space, no planet to fall back into.
        ServerLevel space = SpaceSectors.level(player.server, Space.key(Planet.OVERWORLD, 2, 0));
        if (t == 20) {
            player.setGameMode(GameType.CREATIVE);
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
            player.teleportTo(space, START_X + 3.5, 201, 3.5, -90, 0); // facing +x
            log("player sent to %s", space.dimension().location());
            return;
        }
        if (t > 20 && t < 100 && player.level() != space) {
            log("player left space for %s at tick %d, sending back", player.level().dimension().location(), t);
            player.teleportTo(space, START_X + 3.5, 201, 3.5, -90, 0);
            return;
        }
        if (t == 100) {
            if (player.level() != space) {
                log("player is not in space (%s), giving up", player.level().dimension().location());
                end();
                return;
            }
            if (flight()) {
                packets = PacketMeter.attach(player);
                packetsSince = System.nanoTime();
            }
            build(space);
            return;
        }
        if (ship == null || t < 100) return;
        if (flight()) follow();
        if (ship.isRemoved() || seat.isRemoved()) {
            log("ship or seat lost at tick %d (ship removed %s, seat removed %s)", t, ship.isRemoved(), seat.isRemoved());
            // The ship may have moved into the next sector: the run is still useful up to here.
            end();
            return;
        }
        int phase = (t - 100 - SETTLE) / HOLD;
        if (t - 100 < SETTLE) phase = 0;
        // the crossing phase is held longer: it has up to 900 000 blocks to the edge
        int crossing = SPEEDS.length - 2;
        if (flight() && phase > crossing) phase = Math.max(crossing, (t - 100 - SETTLE - 80) / HOLD);
        if (flight() && target >= 0 && (phase >= SPEEDS.length || SPEEDS[phase] != target)) tickSummary();
        if (phase >= SPEEDS.length) {
            log("done");
            end();
            return;
        }
        double speed = SPEEDS[phase];
        // a block in an empty chunk the client was never sent, seen by it all the same (CockpitProbe)
        if (flight() && speed != target && (speed == 0 || speed == 1)) marker = null;
        if (flight() && marker == null && (speed == 0 || speed == 1) && t % HOLD == 40) {
            BlockPos at = player.blockPosition().offset(0, 0, 60);
            player.serverLevel().setBlock(at, Blocks.GLOWSTONE.defaultBlockState(), 3);
            marker = at;
        }
        if (target != speed) log("speed %.0f blocks/s at tick %d, ship at %s", speed, now, fmt(ship.logicalPose().position()));
        target = speed;
        double x = ship.logicalPose().position().x();
        if (speed == CROSSING) direction = 1; // away from the Earth
        else if (flight() && Math.abs(x) > 400_000) direction = -Math.signum(x);
        speed *= direction;
        RigidBodyHandle h = RigidBodyHandle.of(ship);
        if (h != null && h.isValid()) {
            Vector3d v = h.getLinearVelocity(new Vector3d());
            Vector3d w = h.getAngularVelocity(new Vector3d());
            h.addLinearAndAngularVelocity(new Vector3d(speed, 0, 0).sub(v), w.negate());
        }
        if (!player.isPassenger() || player.getVehicle() != seat) {
            log("player not seated at tick %d (vehicle %s)", t, player.getVehicle());
            player.startRiding(seat, true);
        }
        if (t % 20 == 0) {
            log("tick %d: ship %s, player %s, seat %s", now, fmt(ship.logicalPose().position()),
                    fmt(player.position()), player.level().dimension().location().getPath());
        }
    }

    /** A 7x7 floor, a wall in front and behind, a pillar on the right; the seat in the middle. */
    private static void build(ServerLevel level) {
        BlockPos o = BlockPos.containing(START_X, 199, 0);
        List<BlockPos> blocks = new ArrayList<>();
        for (int x = 0; x < 7; x++)
            for (int z = 0; z < 7; z++) {
                blocks.add(o.offset(x, 0, z));
                if (x == 6 || x == 0) for (int y = 1; y < 4; y++) blocks.add(o.offset(x, y, z));
            }
        for (int y = 1; y < 4; y++) blocks.add(o.offset(3, y, 6));
        for (BlockPos p : blocks) {
            var state = p.getX() == o.getX() + 6 ? Blocks.GLASS : p.getY() == o.getY() ? Blocks.IRON_BLOCK : Blocks.GOLD_BLOCK;
            level.setBlock(p, state.defaultBlockState(), 3);
        }
        ship = SubLevelAssemblyHelper.assembleBlocks(level, o, blocks, new BoundingBox3i(o, o.offset(6, 3, 6)));
        if (ship == null) {
            log("assembly failed");
            end();
            return;
        }
        ship.setName("Cockpit test");
        Vec3 world = new Vec3(o.getX() + 3.5, o.getY() + 1, o.getZ() + 3.5);
        Vec3 plot = ship.logicalPose().transformPositionInverse(world);
        seat = new ArmorStand(EntityType.ARMOR_STAND, level);
        seat.setNoGravity(true);
        seat.setInvisible(true);
        seat.moveTo(plot.x, plot.y, plot.z, -90, 0);
        level.addFreshEntity(seat);
        boolean seated = player.startRiding(seat, true);
        log("ship %s assembled at %s, seat at plot %s, seated %s", ship.getUniqueId(), fmt(ship.logicalPose().position()), fmt(plot), seated);
    }

    private static void end() {
        tick = -1;
        target = -1;
        finished = true;
    }

    private static String fmt(Vec3 v) {
        return String.format(Locale.ROOT, "(%.2f %.2f %.2f)", v.x, v.y, v.z);
    }

    private static String fmt(org.joml.Vector3dc v) {
        return String.format(Locale.ROOT, "(%.2f %.2f %.2f)", v.x(), v.y(), v.z());
    }
}
