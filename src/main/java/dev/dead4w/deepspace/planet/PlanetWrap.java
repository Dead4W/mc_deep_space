package dev.dead4w.deepspace.planet;

import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.network.PoleTurnPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.pathfinder.Path;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;

/**
 * Keeps everything on the globe (PLAN.md 6.3, S2): whatever passes the x seam or a pole is carried to the same
 * place on the other side of the map. The terrain there is the same (the noise is sampled on the sphere), and
 * the chunks across a seam are kept loaded while a player is near it, so the jump does not show.
 */
@EventBusSubscriber(modid = DeepSpace.MOD_ID)
public final class PlanetWrap {
    private PlanetWrap() {}

    private static final TicketType<ChunkPos> SEAM = TicketType.create("deep_space_seam", Comparator.comparingLong(ChunkPos::toLong), 60);
    /** Cross at the physical edge so interactions stay in the authoritative chunk. */
    public static final double MARGIN = 0;
    private static final boolean SABLE = net.neoforged.fml.ModList.get().isLoaded("sable");

    @SubscribeEvent
    public static void tick(LevelTickEvent.Post e) {
        if (!(e.getLevel() instanceof ServerLevel level)) return;
        Planet p = Planet.of(level.dimension());
        if (p == null) return;
        long t = level.getGameTime();
        if (SABLE) dev.dead4w.deepspace.sable.SableWrap.tick(level, p);
        for (ServerPlayer pl : List.copyOf(level.players())) {
            if (t % 10 == 0 && pl.getChunkTrackingView() instanceof SeamView view) preload(level, view);
            if (pl.isPassenger() || (SABLE && (dev.dead4w.deepspace.sable.SableTransfer.aboard(pl)
                    || dev.dead4w.deepspace.sable.SableWrap.crossing(pl)))) continue;
            carry(pl, p);
        }
        // Every tick: past the edge an entity is in a chunk no client is sent.
        List<Entity> moving = new ArrayList<>();
        for (Entity en : level.getAllEntities())
            if (!(en instanceof ServerPlayer || en instanceof Projectile) && !en.isPassenger() && p.cross(en.getX(), en.getZ(), MARGIN) != null) moving.add(en);
        for (Entity en : moving) carry(en, p);
    }

    /** Moves an entity (with its passengers) across a seam if it is past one. */
    public static boolean carry(Entity en, Planet p) {
        Planet.Crossing c = p.cross(en.getX(), en.getZ(), MARGIN);
        if (c == null) return false;
        moveTo(en, c.x(), c.z(), c.overPole());
        return true;
    }

    /** Puts an entity at (x, z), keeping height and velocity; {@code turn}: half a turn about the vertical. */
    public static void moveTo(Entity en, double x, double z, boolean turn) {
        if (!(en.level() instanceof ServerLevel level)) return;
        // teleportTo takes an absolute destination. The connection computes the packet
        // deltas itself; relative flags preserve client motion and camera interpolation.
        var flags = en instanceof ServerPlayer && !(SABLE && dev.dead4w.deepspace.sable.SableTransfer.aboard(en))
                ? EnumSet.allOf(RelativeMovement.class)
                : EnumSet.noneOf(RelativeMovement.class);
        var before = en.position();
        var velocity = en.getDeltaMovement();
        // First, so that the client knows what the teleport is.
        if (turn && en instanceof ServerPlayer pl) pl.connection.send(new PoleTurnPayload(before.x + x, before.z + z));
        if (!en.teleportTo(level, x, before.y, z, flags, en.getYRot() + (turn ? 180 : 0), en.getXRot())) return;
        en.setDeltaMovement(turn ? velocity.multiply(-1, 1, -1) : velocity);
        if (en instanceof Mob mob) rebase(mob.getNavigation().getPath(), before, x, z, turn);
        if (en instanceof ServerPlayer pl) Transfer.rebase(pl, before, turn);
    }

    /** The way ahead of a mob, in the coordinates it has now. */
    private static void rebase(@org.jetbrains.annotations.Nullable Path path, net.minecraft.world.phys.Vec3 before, double x, double z, boolean pole) {
        if (path == null) return;
        int dx = (int) Math.round(pole ? x + before.x : x - before.x), dz = (int) Math.round(pole ? z + before.z : z - before.z);
        for (int i = 0; i < path.getNodeCount(); i++) {
            var node = path.getNode(i);
            path.replaceNode(i, pole ? node.cloneAndMove(dx - 1 - node.x, node.y, dz - 1 - node.z)
                    : node.cloneAndMove(node.x + dx, node.y, node.z + dz));
        }
    }

    /** Nothing is put into the level past its edge, e.g. the drops of a mob hit from the other side. */
    @SubscribeEvent
    public static void join(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent e) {
        Entity en = e.getEntity();
        if (!(e.getLevel() instanceof ServerLevel level) || en instanceof ServerPlayer || en.isPassenger()) return;
        Planet p = Planet.of(level.dimension());
        var c = p == null ? null : p.cross(en.getX(), en.getZ(), MARGIN);
        if (c == null) return;
        en.setPos(c.x(), en.getY(), c.z());
        if (c.overPole()) {
            en.setYRot(180 + en.getYRot());
            en.setDeltaMovement(en.getDeltaMovement().multiply(-1, 1, -1));
        }
    }

    public static void preload(ServerLevel level, SeamView view) {
        view.tickets(pos -> level.getChunkSource().addRegionTicket(SEAM, pos, 4, pos));
    }
}
