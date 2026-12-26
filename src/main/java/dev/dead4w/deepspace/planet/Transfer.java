package dev.dead4w.deepspace.planet;

import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.ArrayList;
import java.util.List;

/**
 * Planet ↔ space (PLAN.md 6.3, S3). Above a planet's {@link Planet#spaceY} its map gives way to space: ships,
 * players and anything else are moved into the planet's own space ({@link Space}) at the same point of the globe,
 * turned from the map's local frame (east, up, south) into space. Coming down below {@code spaceY} of a planet
 * takes them to the planet's map at the column under them. In space they are carried into the next sector, and into
 * another body's space when they cross its sphere of influence.
 */
@EventBusSubscriber(modid = DeepSpace.MOD_ID)
public final class Transfer {
    private Transfer() {}

    private static final boolean SABLE = net.neoforged.fml.ModList.get().isLoaded("sable");

    /**
     * Where to: the level, the position there, the turn from this level's frame into that one, and what is added to
     * the (turned) motion there: {@code push} blocks/tick and {@code spin} radians/tick. Planets turn
     * ({@link Planet#spin}): what stands on the ground moves with it, so leaving a planet keeps the ground's speed
     * (≈ 2 600 blocks/s of space on the Overworld's equator) and coming down one has to match it. {@code scale}: a
     * block here is this many blocks there ({@link Planet#SIZE} going up from a map, its inverse coming down), so
     * speeds scale by it; {@code push} is in blocks there.
     */
    public record Target(ServerLevel level, Vector3d pos, Quaterniond turn, Vector3d push, Vector3d spin, double scale) {
        Target(ServerLevel level, Vector3d pos, Quaterniond turn) {
            this(level, pos, turn, new Vector3d(), new Vector3d(), 1);
        }

        /** A velocity here (blocks/tick or /s, as {@code push} is given) as it is there. */
        public Vector3d velocity(Vector3dc v, double pushUnit) {
            return turn.transform(new Vector3d(v)).mul(scale).add(new Vector3d(push).mul(pushUnit));
        }
    }

    @FunctionalInterface
    public interface Rule {
        @Nullable Target target(Vector3dc pos);
    }

    /**
     * The rule of a level: leaving a planet upwards (into the sector of its space above), falling onto a planet from
     * its space, or crossing into the next sector or another body's space; null elsewhere.
     */
    public static @Nullable Rule rule(ServerLevel level) {
        var server = level.getServer();
        int layer = Interior.index(level.dimension());
        if (layer > 0) return Interior.rule(level, layer);
        Rule down = layer == 0 ? Interior.rule(level, 0) : null;
        Planet planet = Planet.of(level.dimension());
        if (planet != null) {
            boolean orbit = Planet.isOrbit(level.dimension());
            return p -> {
                if (down != null && p.y() < Interior.FLOOR) return down.target(p);
                if (p.y() <= planet.spaceY()) {
                    // Same rotating map on both sides. Keep a small dead band for hovering ships.
                    if (orbit ? p.y() >= Planet.ORBIT_Y - 16 : p.y() < Planet.ORBIT_Y) return null;
                    ServerLevel there = server.getLevel(orbit ? planet.dimension() : planet.orbitDimension());
                    return there == null ? null : new Target(there, new Vector3d(p), new Quaterniond());
                }
                Quaterniond turn = new Quaterniond().setFromNormalized(planet.frame(p.x(), p.z()));
                // a margin above the crossing (Planet.ENTRY_UP), so the way down is not taken at once
                Vector3d g = planet.toSpace(p.x(), Math.max(p.y(), planet.spaceY() * Planet.ENTRY_UP), p.z());
                var key = Space.sectorOf(planet, g);
                return new Target(SpaceSectors.level(server, key), Space.toLocal(key, g), turn, planet.groundVelocity(g),
                        planet.omegaVec(), Planet.SIZE);
            };
        }
        if (!Space.is(level)) return null;
        var here = level.dimension();
        Planet frame = Space.frame(here);
        return p -> {
            Vector3d g = Space.toGlobal(here, p);
            // landing: only on the body whose space this is (any other lies inside a sphere of its own)
            if (frame != null && frame.altitudeY(g) < frame.spaceY()) {
                Vector3d m = frame.fromSpace(g);
                m.y = Math.min(m.y, frame.spaceY() * Planet.ENTRY_DOWN);
                ServerLevel there = m.y >= Planet.ORBIT_Y ? server.getLevel(frame.orbitDimension()) : null;
                if (there == null) there = server.getLevel(frame.dimension());
                if (there != null) {
                    Quaterniond turn = new Quaterniond().setFromNormalized(frame.frame(m.x, m.z)).conjugate();
                    return new Target(there, m, turn, turn.transform(frame.groundVelocity(g)).negate().div(Planet.SIZE),
                            turn.transform(frame.omegaVec().negate()), 1 / Planet.SIZE);
                }
            }
            // into another body's space (the velocity kept as it was in this one), or the next sector of this one
            Planet to = Space.frameAt(g, frame);
            if (to == frame && !Space.outside(p.x(), p.z())) return null;
            var key = Space.sectorOf(to, g);
            if (key.equals(here)) return null;
            return new Target(SpaceSectors.level(server, key), Space.toLocal(key, g), new Quaterniond());
        };
    }

    private static final ResourceLocation NO_GRAVITY = ResourceLocation.fromNamespaceAndPath(DeepSpace.MOD_ID, "space_no_gravity");

    /**
     * Space has no "down": vanilla gravity (always -y) is switched off there; mobs are pulled towards the planets
     * instead ({@link SpaceGravity}). Players are not: their motion is the client's, a push from the server would fight it.
     */
    @SubscribeEvent
    public static void entityTick(net.neoforged.neoforge.event.tick.EntityTickEvent.Pre e) {
        if (!(e.getEntity() instanceof net.minecraft.world.entity.LivingEntity le) || le.level().isClientSide) return;
        var g = le.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.GRAVITY);
        if (g == null) return;
        boolean space = Space.is(le.level());
        // flying into the sun burns
        if (space && le.tickCount % 10 == 0 && Space.frame(le.level().dimension()) == null
                && Space.toGlobal(le.level().dimension(), le.getX(), le.getY(), le.getZ()).length() < Sun.RADIUS * 1.01) {
            le.igniteForSeconds(10);
            le.hurt(le.damageSources().inFire(), 40);
        }
        if (space && !(le instanceof ServerPlayer) && !le.isNoGravity()) {
            // mobs fall towards the planet (vanilla 0.08 blocks/tick² is Sable's 11 blocks/s²)
            Vector3d a = SpaceGravity.at(Space.toGlobal(le.level().dimension(), le.getX(), le.getY(), le.getZ()), new Vector3d()).mul(0.08 / SpaceGravity.G0);
            if (a.lengthSquared() > 0) le.setDeltaMovement(le.getDeltaMovement().add(a.x, a.y, a.z));
        }
        // vanilla gravity scaled to the planet's (the Moon 0.165 g), none in space; plus the vertical part of extra
        // gravity (DeepSpaceHooks, e.g. gravity generators): a field pulling down adds, one pulling up takes away — Minecraft has only one "down"
        Planet planet = Planet.of(le.level().dimension());
        double natural = space ? 0 : planet != null ? planet.gravity() : SpaceGravity.G0;
        int layer = Interior.index(le.level().dimension());
        if (layer > 0 && le.getY() + Interior.depth() - layer * Interior.STEP < 4) natural = 0;
        Vector3d extra = dev.dead4w.deepspace.api.DeepSpaceHooks.extraGravity(le.level(), new Vector3d(le.getX(), le.getY() + le.getBbHeight() / 2, le.getZ()));
        if (extra != null) natural -= extra.y;
        double want = Math.max(0, natural) / SpaceGravity.G0 - 1;
        if (Math.abs(want) < 1e-3) want = 0;
        var have = g.getModifier(NO_GRAVITY);
        if (have == null ? want == 0 : have.amount() == want) return;
        g.removeModifier(NO_GRAVITY);
        if (want != 0) g.addPermanentModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(NO_GRAVITY, want,
                net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
    }

    /** The clock planets turn by (the Overworld's day time). */
    @SubscribeEvent
    public static void clock(net.neoforged.neoforge.event.tick.ServerTickEvent.Pre e) {
        Planet.serverTime(e.getServer().overworld().getDayTime());
    }

    /**
     * A player's motion is the client's: the server's {@code getDeltaMovement} of a player is stale (zero for a
     * flying one). So it is measured here from where the client puts the player, tick by tick (smoothed: moves come
     * in bursts), and carried over from that.
     */
    private record Track(ResourceKey<Level> level, Vec3 pos, Vec3 vel) {}

    private static final java.util.Map<java.util.UUID, Track> TRACKS = new java.util.HashMap<>();

    @SubscribeEvent
    public static void track(net.neoforged.neoforge.event.tick.ServerTickEvent.Post e) {
        java.util.Set<java.util.UUID> seen = new java.util.HashSet<>();
        for (ServerPlayer p : e.getServer().getPlayerList().getPlayers()) {
            seen.add(p.getUUID());
            Track t = TRACKS.get(p.getUUID());
            Vec3 pos = p.position(), vel = Vec3.ZERO;
            if (t != null && t.level == p.level().dimension()) vel = t.vel.scale(0.5).add(pos.subtract(t.pos).scale(0.5));
            TRACKS.put(p.getUUID(), new Track(p.level().dimension(), pos, vel));
        }
        TRACKS.keySet().retainAll(seen);
    }

    /** Move the previous sample into the new local frame so a seam jump never counts as flight. */
    static void rebase(ServerPlayer player, Vec3 before, boolean turn) {
        Track t = TRACKS.get(player.getUUID());
        if (t == null || t.level != player.level().dimension()) return;
        Vec3 offset = t.pos.subtract(before);
        Vec3 previous = player.position().add(turn ? offset.multiply(-1, 1, -1) : offset);
        TRACKS.put(player.getUUID(), new Track(t.level, previous, turn ? t.vel.multiply(-1, 1, -1) : t.vel));
    }

    /** The player's velocity now (blocks/tick), as measured; else the entity's own. */
    static Vec3 velocity(Entity e) {
        if (!(e instanceof ServerPlayer)) return e.getDeltaMovement();
        Track t = TRACKS.get(e.getUUID());
        if (t == null || t.level != e.level().dimension()) return e.getDeltaMovement();
        // the latest step counts as much as the smoothed past
        return t.vel.scale(0.5).add(e.position().subtract(t.pos).scale(0.5));
    }

    // Defer dimension changes until all levels finish so a projectile cannot tick twice.
    private static final TicketType<ChunkPos> FLIGHT = TicketType.create("deep_space_flight",
            java.util.Comparator.comparingLong(ChunkPos::toLong), 40);
    private static final List<Projectile> SHOTS = new ArrayList<>();

    @SubscribeEvent
    public static void flight(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof Projectile shot) || !(shot.level() instanceof ServerLevel level)
                || shot.isRemoved() || shot.isPassenger() || Math.abs(shot.getX()) > 10_000_000
                || shot.getY() > 30_000_000) return;
        Planet p = Planet.of(level.dimension());
        if (p != null) PlanetWrap.carry(shot, p);
        Rule rule = rule(level);
        if (rule != null && entityTarget(rule, shot) != null) SHOTS.add(shot);
    }

    @SubscribeEvent
    public static void finishFlight(ServerTickEvent.Post event) {
        for (var shot : SHOTS) {
            if (shot.isRemoved() || !(shot.level() instanceof ServerLevel level)) continue;
            var rule = rule(level);
            var t = rule == null ? null : entityTarget(rule, shot);
            if (t == null) continue;
            var chunk = new ChunkPos(net.minecraft.core.BlockPos.containing(t.pos().x, t.pos().y, t.pos().z));
            t.level().getChunkSource().addRegionTicket(FLIGHT, chunk, 2, chunk);
            teleport(shot, t.level(), t.pos(), t.turn(), t.push(), t.scale());
        }
        SHOTS.clear();
    }

    @SubscribeEvent
    public static void stopped(net.neoforged.neoforge.event.server.ServerStoppedEvent e) {
        SHOTS.clear();
        Planet.serverStopped();
    }

    @SubscribeEvent
    public static void tick(LevelTickEvent.Post e) {
        if (!(e.getLevel() instanceof ServerLevel level)) return;
        Rule rule = rule(level);
        if (rule == null) return;
        if (SABLE) dev.dead4w.deepspace.sable.SableTransfer.tick(level, rule);
        // The rules of space are costly, and nothing there marks where a sector ends.
        boolean all = !Space.is(level) || level.getGameTime() % 10 == 0;
        List<Entity> moving = new ArrayList<>();
        for (Entity en : all ? level.getAllEntities() : List.copyOf(level.players())) {
            if (en instanceof Projectile || en.isPassenger() || en.isRemoved()) continue;
            if (SABLE && dev.dead4w.deepspace.sable.SableTransfer.aboard(en)) continue;
            if (en.getY() > 30_000_000 || Math.abs(en.getX()) > 10_000_000) continue; // Sable's ship plots
            Target t = entityTarget(rule, en);
            if (t != null) moving.add(en);
        }
        for (Entity en : moving) {
            Target t = entityTarget(rule, en);
            if (t != null) teleport(en, t.level(), t.pos(), t.turn(), t.push(), t.scale());
        }
    }

    private static Target entityTarget(Rule rule, Entity en) {
        Vector3d feet = new Vector3d(en.getX(), en.getY(), en.getZ());
        Target target = rule.target(feet);
        if (target == null || target.level() != en.level() || Interior.index(en.level().dimension()) <= 0)
            return target;
        // At the centre rotate around the middle of the body, not its feet.
        double half = en.getBbHeight() / 2;
        target = rule.target(feet.add(0, half, 0));
        if (target != null) target.pos().y -= half;
        return target;
    }

    /**
     * Puts an entity into another level at {@code pos}, its look and velocity turned by {@code turn} (an entity
     * cannot roll: only where it looks is kept).
     */
    public static void teleport(Entity e, ServerLevel to, Vector3dc pos, Quaterniond turn) {
        teleport(e, to, pos, turn, new Vector3d(), 1);
    }

    /** As above, the motion scaled by {@code scale} (blocks here → there), then {@code push} (blocks/tick there) added. */
    public static void teleport(Entity e, ServerLevel to, Vector3dc pos, Quaterniond turn, Vector3dc push, double scale) {
        if (e.level() instanceof ServerLevel from && from.dimension() == Level.OVERWORLD
                && Interior.index(to.dimension()) == 1) {
            // A natural air pocket above the old floor has no block edit to mirror.
            var base = net.minecraft.core.BlockPos.containing(pos.x(), Interior.FLOOR, pos.z());
            for (int y = 0; y <= Math.ceil(e.getBbHeight()); y++) {
                var block = base.above(y);
                if (from.getBlockState(block).isAir()) Interior.mirror(from, block);
            }
        }
        Vec3 look = e.getLookAngle();
        Vector3d l = turn.transform(new Vector3d(look.x, look.y, look.z));
        float yaw = (float) (Mth.atan2(-l.x, l.z) * Mth.RAD_TO_DEG);
        float pitch = (float) (-Math.asin(Mth.clamp(l.y, -1, 1)) * Mth.RAD_TO_DEG);
        Vec3 v0 = velocity(e);
        Vector3d v = turn.transform(new Vector3d(v0.x, v0.y, v0.z)).mul(scale);
        // a flying player (spectator, creative) has no inertia: vanilla flight brakes to the keys held within a
        // second. The ground's speed (thousands of blocks/s) would be a lurch of a thousand blocks, then a stop; so
        // they keep only their own speed, turned into the new level's axes.
        boolean flying = e instanceof net.minecraft.world.entity.player.Player pl && pl.getAbilities().flying;
        if (!flying) v.add(push);
        Vec3 vel = new Vec3(v.x, v.y, v.z);
        Vec3 at = new Vec3(pos.x(), pos.y(), pos.z());
        if (e.level() == to) {
            if (turn.equals(new Quaterniond(), 1e-12)) e.teleportTo(at.x, at.y, at.z);
            else {
                if (e instanceof ServerPlayer player) player.connection.teleport(at.x, at.y, at.z, yaw, pitch);
                else e.moveTo(at.x, at.y, at.z, yaw, pitch);
            }
            e.setDeltaMovement(vel);
            if (e instanceof ServerPlayer sp) sp.connection.send(new dev.dead4w.deepspace.network.PlayerMotionPayload(vel.x, vel.y, vel.z, false, Vec3.ZERO));
            return;
        }
        // Where nothing turns or scales the client keeps its own position and velocity.
        Vec3 shift = at.subtract(e.position());
        boolean own = scale == 1 && push.lengthSquared() == 0 && turn.equals(new Quaterniond(), 1e-12)
                && (Space.is(e.level()) && Space.is(to) || Planet.of(to.dimension()) != null && Planet.of(to.dimension()) == Planet.of(e.level().dimension())
                || Interior.level(e.level(), to, shift));
        var source = e.level().dimension().location();
        // All of it at once: a client that has the new level but not yet its place there can draw nothing
        var held = e instanceof ServerPlayer going && !going.connection.suspendFlushingOnServerThread ? going.connection : null;
        if (held != null) held.suspendFlushing();
        Entity moved = e.changeDimension(new DimensionTransition(to, at, vel, yaw, pitch, DimensionTransition.DO_NOTHING));
        DeepSpace.LOG.info("{} moved {} -> {} ({}), {} blocks/s", e.getName().getString(), source,
                to.dimension().location(), String.format(java.util.Locale.ROOT, "%.0f %.0f %.0f", at.x, at.y, at.z),
                String.format(java.util.Locale.ROOT, "%.1f", vel.length() * 20));
        if (e instanceof net.minecraft.world.entity.Mob mob && moved instanceof net.minecraft.world.entity.Mob next) SeamQuery.follow(mob, next);
        if (moved instanceof ServerPlayer pl) {
            pl.setDeltaMovement(vel);
            // to the client, after its respawn in the new level (vanilla's motion packet would clamp it to 78 blocks/s)
            pl.connection.send(new dev.dead4w.deepspace.network.PlayerMotionPayload(vel.x, vel.y, vel.z, own, shift));
        }
        if (held != null) held.resumeFlushing();
    }
}
