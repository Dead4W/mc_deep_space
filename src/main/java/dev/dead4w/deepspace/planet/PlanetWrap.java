package dev.dead4w.deepspace.planet;

import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.level.ChunkPos;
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
    /** Entities are carried over this far past an edge: ships first (at the edge), then whoever rode them. */
    public static final double MARGIN = 128;
    private static final boolean SABLE = net.neoforged.fml.ModList.get().isLoaded("sable");

    @SubscribeEvent
    public static void tick(LevelTickEvent.Post e) {
        if (!(e.getLevel() instanceof ServerLevel level)) return;
        Planet p = Planet.of(level.dimension());
        if (p == null) return;
        long t = level.getGameTime();
        if (SABLE) dev.dead4w.deepspace.sable.SableWrap.tick(level, p);
        for (ServerPlayer pl : List.copyOf(level.players())) {
            if (pl.isPassenger()) continue;
            carry(pl, p);
            if (t % 20 == 0) preload(level, p, pl);
        }
        if (t % 10 == 0) {
            List<Entity> moving = new ArrayList<>();
            for (Entity en : level.getAllEntities())
                if (!(en instanceof ServerPlayer) && !en.isPassenger() && p.cross(en.getX(), en.getZ(), MARGIN) != null) moving.add(en);
            for (Entity en : moving) carry(en, p);
        }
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
        if (en instanceof ServerPlayer pl) {
            // relative move: the client keeps its velocity and the view does not jump
            pl.teleportTo(level, x - en.getX(), 0, z - en.getZ(),
                    EnumSet.of(RelativeMovement.X, RelativeMovement.Y, RelativeMovement.Z, RelativeMovement.X_ROT, RelativeMovement.Y_ROT),
                    turn ? 180 : 0, 0);
        } else {
            var v = en.getDeltaMovement();
            en.teleportTo(level, x, en.getY(), z, EnumSet.noneOf(RelativeMovement.class), en.getYRot() + (turn ? 180 : 0), en.getXRot());
            en.setDeltaMovement(turn ? v.multiply(-1, 1, -1) : v);
        }
    }

    private static void preload(ServerLevel level, Planet p, ServerPlayer pl) {
        int view = level.getServer().getPlayerList().getViewDistance();
        Planet.Crossing m = p.mirror(pl.getX(), pl.getZ(), (view + 2) * 16);
        if (m == null) return;
        ChunkPos cp = new ChunkPos((int) Math.floor(m.x()) >> 4, (int) Math.floor(m.z()) >> 4);
        level.getChunkSource().addRegionTicket(SEAM, cp, Math.min(view, 10), cp);
    }
}
