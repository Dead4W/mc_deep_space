package dev.dead4w.deepspace.client;

import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.network.VoidChunkPayload;
import dev.dead4w.deepspace.planet.SpaceChunks;
import io.netty.buffer.Unpooled;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.connection.ConnectionType;

/**
 * The server does not send the empty chunks of space ({@code VoidChunkSendMixin}). They are made here, around the
 * player, as copies of the one it did send: entities tick and blocks are placed only where the client has a chunk.
 * None are made while flying fast, as none were sent then.
 */
@EventBusSubscriber(modid = DeepSpace.MOD_ID, value = Dist.CLIENT)
public final class VoidChunksClient {
    private VoidChunksClient() {}

    private static final int PER_TICK = 64;
    /** Blocks a tick, as the server's {@code FastFlightChunksMixin}. */
    private static final double FAST = 8;

    /** The level the sample is of, and its bytes: the position, then the rest. */
    private static ResourceLocation dim;
    private static byte[] sample;

    private static ClientLevel in;
    private static int centerX, centerZ;
    private static Vec3 last = Vec3.ZERO;
    private static final LongOpenHashSet made = new LongOpenHashSet();

    public static void receive(VoidChunkPayload p) {
        var connection = Minecraft.getInstance().getConnection();
        if (connection == null) return;
        var buf = buffer(connection, Unpooled.buffer());
        ClientboundLevelChunkWithLightPacket.STREAM_CODEC.encode(buf, p.chunk());
        sample = new byte[buf.readableBytes()];
        buf.readBytes(sample);
        dim = p.dim();
    }

    /** The middle of the client's chunk storage, as the server sets it. */
    public static void center(ClientLevel level, int x, int z) {
        enter(level);
        centerX = x;
        centerZ = z;
    }

    private static void enter(ClientLevel level) {
        if (in == level) return;
        in = level;
        made.clear();
    }

    /** A change is coming for a chunk: if it is one that is not made yet, now is the time. */
    public static void need(ClientLevel level, int x, int z) {
        if (ready(level) && SpaceChunks.outsidePlotsInSpace(level, x << 4, z << 4, x << 4, z << 4) && inView(x, z)) make(level, x, z);
    }

    @SubscribeEvent
    static void tick(ClientTickEvent.Pre e) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        Vec3 now = mc.player.position();
        double moved = now.distanceTo(last);
        last = now;
        if (moved > FAST || !ready(mc.level)) return;

        // what is left behind: its light too, which the storage alone would not forget
        int keep = radius() + 2;
        for (var it = made.iterator(); it.hasNext(); ) {
            long p = it.nextLong();
            int x = ChunkPos.getX(p), z = ChunkPos.getZ(p);
            if (ChunkTrackingView.isWithinDistance(centerX, centerZ, keep, x, z, true)) continue;
            it.remove();
            mc.getConnection().handleForgetLevelChunk(new ClientboundForgetLevelChunkPacket(new ChunkPos(x, z)));
        }
        int left = PER_TICK;
        for (int d = 0; d <= radius() + 1; d++)
            for (int dz = -d; dz <= d; dz++)
                for (int dx = -d; dx <= d; dx += Math.abs(dz) == d ? 1 : 2 * d)
                    if (inView(centerX + dx, centerZ + dz) && make(mc.level, centerX + dx, centerZ + dz) && --left == 0) return;
    }

    private static boolean ready(ClientLevel level) {
        return level == in && sample != null && level.dimension().location().equals(dim) && SpaceChunks.emptyTerrain(level);
    }

    private static int radius() {
        return Minecraft.getInstance().options.getEffectiveRenderDistance();
    }

    private static boolean inView(int x, int z) {
        return ChunkTrackingView.isWithinDistance(centerX, centerZ, radius(), x, z, true);
    }

    private static boolean make(ClientLevel level, int x, int z) {
        var connection = Minecraft.getInstance().getConnection();
        if (connection == null || level.getChunkSource().getChunkNow(x, z) != null) return false;
        byte[] bytes = sample.clone();
        var buf = buffer(connection, Unpooled.wrappedBuffer(bytes));
        buf.setInt(0, x).setInt(4, z);
        // as if it had come: whoever watches for chunks sees this one too
        connection.handleLevelChunkWithLight(ClientboundLevelChunkWithLightPacket.STREAM_CODEC.decode(buf));
        made.add(ChunkPos.asLong(x, z));
        return true;
    }

    private static RegistryFriendlyByteBuf buffer(ClientPacketListener connection, io.netty.buffer.ByteBuf bytes) {
        return new RegistryFriendlyByteBuf(bytes, connection.registryAccess(), ConnectionType.NEOFORGE);
    }

    @SubscribeEvent
    static void loggedOut(ClientPlayerNetworkEvent.LoggingOut e) {
        in = null;
        dim = null;
        sample = null;
        made.clear();
    }
}
