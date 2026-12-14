package dev.dead4w.deepspace.planet;

import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.ArrayList;
import java.util.List;

/**
 * Planet ↔ space (PLAN.md 6.3, S3). Above a planet's {@link Planet#spaceY} its map gives way to space: ships,
 * players and anything else are moved into {@code deep_space:space} at the same point of the globe, turned from the
 * map's local frame (east, up, south) into space. Coming down within {@code spaceY - 64} of a planet takes them to
 * the planet's map at the column under them.
 */
@EventBusSubscriber(modid = DeepSpace.MOD_ID)
public final class Transfer {
    private Transfer() {}

    private static final boolean SABLE = net.neoforged.fml.ModList.get().isLoaded("sable");

    /** Where to: the level, the position there, and the turn from this level's frame into that one. */
    /**
     * Where to: the level, the position there, the turn from this level's frame into that one, and what is added to
     * the (turned) motion there: {@code push} blocks/tick and {@code spin} radians/tick. Planets turn
     * ({@link Planet#spin}): what stands on the ground moves with it, so leaving a planet keeps the ground's speed
     * (≈ 870 blocks/s on the Overworld's equator) and coming down one has to match it.
     */
    public record Target(ServerLevel level, Vector3d pos, Quaterniond turn, Vector3d push, Vector3d spin) {
        Target(ServerLevel level, Vector3d pos, Quaterniond turn) {
            this(level, pos, turn, new Vector3d(), new Vector3d());
        }
    }

    @FunctionalInterface
    public interface Rule {
        @Nullable Target target(Vector3dc pos);
    }

    /**
     * The rule of a level: leaving a planet upwards (into the space sector above), falling onto a planet from space,
     * or crossing into the next sector of space; null elsewhere.
     */
    public static @Nullable Rule rule(ServerLevel level) {
        var server = level.getServer();
        Planet planet = Planet.of(level.dimension());
        if (planet != null) {
            return p -> {
                if (p.y() <= planet.spaceY()) return null;
                Quaterniond turn = new Quaterniond().setFromNormalized(planet.frame(p.x(), p.z()));
                Vector3d g = planet.toSpace(p.x(), p.y(), p.z());
                var key = Space.sectorOf(g);
                return new Target(SpaceSectors.level(server, key), Space.toLocal(key, g), turn, planet.groundVelocity(g),
                        new Vector3d(0, planet.omega(), 0));
            };
        }
        if (!Space.is(level)) return null;
        var here = level.dimension();
        return p -> {
            Vector3d g = Space.toGlobal(here, p);
            for (Planet pl : Planet.all()) {
                if (pl.altitudeY(g) >= pl.spaceY() - Planet.ENTRY_DROP) continue;
                ServerLevel there = server.getLevel(pl.dimension());
                if (there == null) continue;
                Vector3d m = pl.fromSpace(g);
                Quaterniond turn = new Quaterniond().setFromNormalized(pl.frame(m.x, m.z)).conjugate();
                return new Target(there, m, turn, turn.transform(pl.groundVelocity(g)).negate(),
                        turn.transform(new Vector3d(0, -pl.omega(), 0)));
            }
            if (!Space.outside(p.x(), p.z())) return null;
            var key = Space.sectorOf(g);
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
        if (space && le.tickCount % 10 == 0
                && Space.toGlobal(le.level().dimension(), le.getX(), le.getY(), le.getZ()).length() < Sun.RADIUS * 1.01) {
            le.igniteForSeconds(10);
            le.hurt(le.damageSources().inFire(), 40);
        }
        if (space && !(le instanceof ServerPlayer) && !le.isNoGravity()) {
            // mobs fall towards the planet (vanilla 0.08 blocks/tick² is Sable's 11 blocks/s²)
            Vector3d a = SpaceGravity.at(Space.toGlobal(le.level().dimension(), le.getX(), le.getY(), le.getZ()), new Vector3d()).mul(0.08 / SpaceGravity.G0);
            if (a.lengthSquared() > 0) le.setDeltaMovement(le.getDeltaMovement().add(a.x, a.y, a.z));
        }
        // vanilla gravity scaled to the planet's (Moon ¼ g), none in space; plus the vertical part of extra
        // gravity (DeepSpaceHooks, e.g. gravity generators): a field pulling down adds, one pulling up takes away — Minecraft has only one "down"
        Planet planet = Planet.of(le.level().dimension());
        double natural = space ? 0 : planet != null ? planet.gravity() : SpaceGravity.G0;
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

    @SubscribeEvent
    public static void stopped(net.neoforged.neoforge.event.server.ServerStoppedEvent e) {
        Planet.serverStopped();
    }

    @SubscribeEvent
    public static void tick(LevelTickEvent.Post e) {
        if (!(e.getLevel() instanceof ServerLevel level)) return;
        Rule rule = rule(level);
        if (rule == null) return;
        if (SABLE) dev.dead4w.deepspace.sable.SableTransfer.tick(level, rule);
        boolean all = level.getGameTime() % 10 == 0;
        List<Entity> moving = new ArrayList<>();
        for (Entity en : all ? level.getAllEntities() : List.copyOf(level.players())) {
            if (en.isPassenger() || en.isRemoved()) continue;
            if (en.getY() > 30_000_000 || Math.abs(en.getX()) > 10_000_000) continue; // Sable's ship plots
            Target t = rule.target(new Vector3d(en.getX(), en.getY(), en.getZ()));
            if (t != null) moving.add(en);
        }
        for (Entity en : moving) {
            Target t = rule.target(new Vector3d(en.getX(), en.getY(), en.getZ()));
            if (t != null) teleport(en, t.level(), t.pos(), t.turn(), t.push());
        }
    }

    /**
     * Puts an entity into another level at {@code pos}, its look and velocity turned by {@code turn} (an entity
     * cannot roll: only where it looks is kept).
     */
    public static void teleport(Entity e, ServerLevel to, Vector3dc pos, Quaterniond turn) {
        teleport(e, to, pos, turn, new Vector3d());
    }

    /** As above, {@code push} (blocks/tick) added to the turned motion. */
    public static void teleport(Entity e, ServerLevel to, Vector3dc pos, Quaterniond turn, Vector3dc push) {
        Vec3 look = e.getLookAngle();
        Vector3d l = turn.transform(new Vector3d(look.x, look.y, look.z));
        float yaw = (float) (Mth.atan2(-l.x, l.z) * Mth.RAD_TO_DEG);
        float pitch = (float) (-Math.asin(Mth.clamp(l.y, -1, 1)) * Mth.RAD_TO_DEG);
        Vec3 v0 = e.getDeltaMovement();
        Vector3d v = turn.transform(new Vector3d(v0.x, v0.y, v0.z)).add(push);
        Vec3 vel = new Vec3(v.x, v.y, v.z);
        Vec3 at = new Vec3(pos.x(), pos.y(), pos.z());
        if (e.level() == to) {
            e.teleportTo(at.x, at.y, at.z);
            e.setDeltaMovement(vel);
            return;
        }
        Entity moved = e.changeDimension(new DimensionTransition(to, at, vel, yaw, pitch, DimensionTransition.DO_NOTHING));
        DeepSpace.LOG.info("{} moved {} -> {} ({}), {} blocks/s", e.getName().getString(), e.level().dimension().location(),
                to.dimension().location(), String.format(java.util.Locale.ROOT, "%.0f %.0f %.0f", at.x, at.y, at.z),
                String.format(java.util.Locale.ROOT, "%.1f", vel.length() * 20));
        if (moved instanceof ServerPlayer pl) {
            pl.setDeltaMovement(vel);
            pl.hurtMarked = true; // send the velocity to the client
        }
    }
}
