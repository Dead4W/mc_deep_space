package dev.dead4w.deepspace.planet;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

/** One watch per physical chunk, even when the view crosses two edges at a corner. */
public final class SeamView implements ChunkTrackingView {
    private final Positioned main;
    private final LongSet watched = new LongOpenHashSet(), inner = new LongOpenHashSet();
    private final LongSet tickets = new LongOpenHashSet();

    public Positioned main() { return main; }

    private SeamView(Planet p, Positioned main) {
        this.main = main;
        main.forEach(pos -> {
            ChunkPos actual = canonical(p, pos.x, pos.z);
            if (actual == null) actual = pos;
            // Keep both sides ticking before the player ticket moves. One ticket per 4x4 group.
            tickets.add(ChunkPos.asLong((actual.x & ~3) + 2, (actual.z & ~3) + 2));
            long key = actual.toLong();
            watched.add(key);
            if (main.contains(pos.x, pos.z, false)) inner.add(key);
        });
    }

    public void tickets(Consumer<ChunkPos> action) {
        tickets.forEach((long key) -> action.accept(new ChunkPos(key)));
    }

    public static ChunkTrackingView wrap(Planet p, Positioned view) {
        int x = view.center().x, z = view.center().z;
        int dx = p.halfC() / 16 - Math.max(x + 1, -x);
        int dz = p.quarterC() / 16 - Math.max(z + 1, -z);
        if (Math.min(dx, dz) > view.viewDistance() + 1 || Math.min(dx, dz) < -Planet.BAND / 16) return view;
        return new SeamView(p, view);
    }

    /** Block and chunk coordinates denote cells, so reflecting index i gives -i-1. */
    public static @Nullable ChunkPos canonical(Planet p, int x, int z) {
        int h = p.halfC() / 16, q = p.quarterC() / 16;
        if (x >= -h && x < h && z >= -q && z < q) return null;
        if (Math.abs((long)x) > h + Planet.BAND / 16 || Math.abs((long)z) > q + Planet.BAND / 16) return null;
        if (z < -q || z >= q) {
            x += h;
            z = (z < 0 ? -2 : 2) * q - 1 - z;
        }
        return new ChunkPos(Math.floorMod(x + h, 2 * h) - h, z);
    }

    public static @Nullable BlockPos canonical(Level level, BlockPos at) {
        Planet p = Planet.of(level.dimension());
        if (p == null) return null;
        ChunkPos real = canonical(p, at.getX() >> 4, at.getZ() >> 4);
        if (real == null) return null;
        boolean pole = real.z != at.getZ() >> 4;
        return new BlockPos(real.getMinBlockX() + (at.getX() & 15), at.getY(),
                real.getMinBlockZ() + ((pole ? ~at.getZ() : at.getZ()) & 15));
    }

    /** All nearby map images of a canonical chunk. A corner also needs the diagonal image. */
    public static void images(Planet p, int x, int z, Consumer<ChunkPos> out) {
        int h = p.halfC() / 16, q = p.quarterC() / 16;
        if (x < -h || x >= h || z < -q || z >= q) return;
        if (x < -h + 40) out.accept(new ChunkPos(x + 2 * h, z));
        if (x >= h - 40) out.accept(new ChunkPos(x - 2 * h, z));
        if (z < -q + 40 || z >= q - 40) {
            int reflected = (z < 0 ? -2 : 2) * q - 1 - z;
            if (x < 40) out.accept(new ChunkPos(x + h, reflected));
            if (x >= -40) out.accept(new ChunkPos(x - h, reflected));
        }
    }

    /** The same point expressed in the observer's local patch of the planet. */
    public static @Nullable Planet.Crossing image(Planet p, double x, double z, double eyeX, double eyeZ) {
        double h = p.halfC(), q = p.quarterC();
        if (Math.abs(x - eyeX) < h / 2) return null;
        boolean pole = Math.abs(x - eyeX) < h * 1.5;
        if (pole && Math.abs(eyeZ) < q - Planet.BAND) return null;
        double xx = x + Math.copySign(pole ? h : 2 * h, eyeX - x);
        double zz = pole ? Math.copySign(2 * q, eyeZ) - z : z;
        if (Math.abs(xx - eyeX) > Planet.BAND || Math.abs(zz - eyeZ) > Planet.BAND) return null;
        return new Planet.Crossing(xx, zz, pole);
    }

    @Override public boolean contains(int x, int z, boolean outer) {
        return (outer ? watched : inner).contains(ChunkPos.asLong(x, z));
    }

    @Override public void forEach(Consumer<ChunkPos> action) {
        watched.forEach((long key) -> action.accept(new ChunkPos(key)));
    }
}
