package dev.dead4w.deepspace.sable;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3i;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import dev.dead4w.deepspace.planet.Asteroids;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import java.util.List;
import java.util.UUID;

/** Space objects as Sable sub-levels: asteroids made from their seed, and blocks set down in empty space. */
public final class SableAsteroids {
    private SableAsteroids() {}

    /** Keeps a half-built asteroid loaded (Sable puts a sub-level away when a chunk under it is not loaded enough). */
    private static final dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicketType<net.minecraft.util.Unit> BUILDING =
            dev.ryanhcode.sable.api.sublevel.ticket.SubLevelLoadingTicketType.create(
                    dev.dead4w.deepspace.DeepSpace.id("asteroid_building"), net.minecraft.util.Unit.CODEC);

    /** An asteroid's blocks, worked out off the main thread: offsets from its centre and states. */
    public record Shape(Asteroids.Asteroid asteroid, int[] offsets, BlockState[] states) {
        public static Shape of(Asteroids.Asteroid a) {
            int m = a.reach();
            java.util.List<BlockState> st = new java.util.ArrayList<>();
            it.unimi.dsi.fastutil.ints.IntArrayList off = new it.unimi.dsi.fastutil.ints.IntArrayList();
            for (int dy = -m; dy <= m; dy++)
                for (int dx = -m; dx <= m; dx++)
                    for (int dz = -m; dz <= m; dz++) {
                        BlockState s = Asteroids.stateAt(a, a.x() + dx, a.y() + dy, a.z() + dz);
                        if (s == null) continue;
                        off.add(dx + 128 | dy + 128 << 8 | dz + 128 << 16);
                        st.add(s);
                    }
            return new Shape(a, off.toIntArray(), st.toArray(BlockState[]::new));
        }
    }

    /** An asteroid being built over several ticks. */
    public static final class Build {
        final ServerLevel level;
        final Shape shape;
        final ServerSubLevel sub;
        final BlockPos c;
        int next;
        boolean done;

        Build(ServerLevel level, Shape shape, ServerSubLevel sub, BlockPos c) {
            this.level = level;
            this.shape = shape;
            this.sub = sub;
            this.c = c;
        }

        public UUID id() {
            return sub.getUniqueId();
        }

        public Asteroids.Asteroid asteroid() {
            return shape.asteroid();
        }

        /** Sable dropped the sub-level (it may not stay empty over a tick): give up on it. */
        public boolean removed() {
            return !done && sub.isRemoved();
        }

        /** Sets up to {@code n} more blocks; true when the asteroid is whole (and stands where it should) or gone. */
        public boolean step(int n) {
            if (done || sub.isRemoved()) return true;
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
            int end = Math.min(shape.offsets.length, next + n);
            for (; next < end; next++) {
                int o = shape.offsets[next];
                at.set(c.getX() + (o & 255) - 128, c.getY() + (o >> 8 & 255) - 128, c.getZ() + (o >> 16 & 255) - 128);
                level.setBlock(at, shape.states[next], Block.UPDATE_CLIENTS);
            }
            if (next < shape.offsets.length) return false;
            place();
            SubLevelContainer.getContainer(level).removeForceLoadTicket(sub, BUILDING, net.minecraft.util.Unit.INSTANCE);
            done = true;
            return true;
        }

        /** As Sable's own assembly: the body turns about its centre of mass, standing where the blocks were meant. */
        private void place() {
            Asteroids.Asteroid a = shape.asteroid;
            Vector3dc com = sub.getMassTracker().getCenterOfMass();
            Vector3d where = local(level, a);
            if (com != null) where.add(com.x() - c.getX(), com.y() - c.getY(), com.z() - c.getZ());
            else {
                sub.logicalPose().rotationPoint().set(c.getX() + 0.5, c.getY() + 0.5, c.getZ() + 0.5);
                where.add(0.5, 0.5, 0.5);
            }
            sub.logicalPose().position().set(where);
            SubLevelContainer.getContainer(level).physicsSystem().getPipeline()
                    .teleport(sub, sub.logicalPose().position(), sub.logicalPose().orientation());
            sub.updateLastPose();
        }
    }

    /** The asteroid's centre in the level's own positions (asteroids are worked out in global space positions). */
    public static Vector3d local(ServerLevel level, Asteroids.Asteroid a) {
        return dev.dead4w.deepspace.planet.Space.toLocal(level.dimension(), new Vector3d(a.x(), a.y(), a.z()));
    }

    /** Starts an asteroid: a new sub-level where it stands, its plot chunks ready; the blocks come in {@link Build#step}. */
    public static Build start(ServerLevel level, Shape shape) {
        Asteroids.Asteroid a = shape.asteroid();
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        Pose3d pose = new Pose3d();
        pose.position().set(local(level, a).add(0.5, 0.5, 0.5));
        ServerSubLevel sub = (ServerSubLevel) container.allocateNewSubLevel(pose);
        LevelPlot plot = sub.getPlot();
        BlockPos c = plot.getCenterBlock();
        int m = a.reach();
        for (int cx = (c.getX() - m) >> 4; cx <= (c.getX() + m) >> 4; cx++)
            for (int cz = (c.getZ() - m) >> 4; cz <= (c.getZ() + m) >> 4; cz++) {
                ChunkPos cp = new ChunkPos(cx, cz);
                if (plot.getChunkHolder(plot.toLocal(cp)) == null) plot.newEmptyChunk(cp);
            }
        sub.setName("Asteroid");
        // the plot's centre stands at the asteroid's centre from the start (not plot (0,0,0) there, which would put the
        // blocks far off, in an unloaded chunk, and Sable would put the sub-level away)
        sub.logicalPose().rotationPoint().set(c.getX() + 0.5, c.getY() + 0.5, c.getZ() + 0.5);
        sub.updateLastPose();
        container.addForceLoadTicket(sub, BUILDING, net.minecraft.util.Unit.INSTANCE);
        Build b = new Build(level, shape, sub, c);
        b.step(4096); // some blocks in this same tick: Sable removes a sub-level that is empty at the end of one
        return b;
    }

    /** All at once (debug). */
    public static UUID spawn(ServerLevel level, Asteroids.Asteroid a) {
        Build b = start(level, Shape.of(a));
        b.step(Integer.MAX_VALUE);
        return b.id();
    }

    /**
     * Removes asteroids standing at this one's place that are not it: halves of earlier builds cut short (Sable put
     * them away when their chunk unloaded). {@code keep}: ids that are real asteroids.
     */
    public static int removeStrays(ServerLevel level, Asteroids.Asteroid a, java.util.Collection<UUID> keep) {
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        double reach2 = Math.pow(a.reach() + 8, 2);
        int n = 0;
        for (ServerSubLevel s : new java.util.ArrayList<>(container.getAllSubLevels())) {
            if (s.isRemoved() || !"Asteroid".equals(s.getName()) || keep.contains(s.getUniqueId())) continue;
            if (s.logicalPose().position().distanceSquared(local(level, a)) > reach2) continue;
            var origin = container.getOrigin();
            container.removeSubLevel(s.getPlot().plotPos.x - origin.x, s.getPlot().plotPos.z - origin.y,
                    dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
            n++;
        }
        return n;
    }

    /** Removes every loaded "Asteroid" sub-level that is not a known asteroid (halves of builds cut short). */
    public static int removeUnknown(ServerLevel level, java.util.Collection<UUID> keep) {
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        int n = 0;
        for (ServerSubLevel s : new java.util.ArrayList<>(container.getAllSubLevels())) {
            if (s.isRemoved() || !"Asteroid".equals(s.getName()) || keep.contains(s.getUniqueId())) continue;
            var origin = container.getOrigin();
            container.removeSubLevel(s.getPlot().plotPos.x - origin.x, s.getPlot().plotPos.z - origin.y,
                    dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason.REMOVED);
            n++;
        }
        return n;
    }

    /** Where a sub-level is now (null when it is not loaded or gone). */
    public static Vector3d position(ServerLevel level, UUID id) {
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) return null;
        for (ServerSubLevel s : container.getAllSubLevels())
            if (id.equals(s.getUniqueId()) && !s.isRemoved()) return new Vector3d(s.logicalPose().position());
        return null;
    }

    /** The chunk belongs to a sub-level's plot (its blocks), not to the empty world. */
    public static boolean plotChunk(ServerLevel level, ChunkPos pos) {
        return Sable.HELPER.getContaining(level, pos) != null;
    }

    /** A block set down in the world itself (not on a ship): it becomes a grid of its own, as in SE. */
    public static void assembleSingle(ServerLevel level, BlockPos pos) {
        if (level.getBlockState(pos).isAir() || Sable.HELPER.getContaining(level, pos) != null) return;
        SubLevelAssemblyHelper.assembleBlocks(level, pos, List.of(pos), new BoundingBox3i(pos, pos));
    }
}
