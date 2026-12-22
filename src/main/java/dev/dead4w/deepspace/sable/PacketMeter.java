package dev.dead4w.deepspace.sable;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.BundlePacket;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.GameProtocols;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.connection.ConnectionType;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.zip.Deflater;

/**
 * Every packet between the server and one player in {@link CockpitTest}'s flight run, by type. In single player they
 * are handed over as objects: each is encoded, and compressed as for a real connection, only to learn its size.
 */
final class PacketMeter extends ChannelDuplexHandler {
    private static final class Count {
        int packets;
        long bytes, wire;
    }

    private final Map<String, Count> counts = new HashMap<>();
    private final StreamCodec<ByteBuf, Packet<?>> out, in;
    private final Deflater deflater = new Deflater();
    private final byte[] sink = new byte[8192];

    @SuppressWarnings("unchecked")
    private PacketMeter(ServerPlayer player) {
        var buffer = RegistryFriendlyByteBuf.decorator(player.registryAccess(), ConnectionType.NEOFORGE);
        out = (StreamCodec<ByteBuf, Packet<?>>) (StreamCodec<?, ?>) GameProtocols.CLIENTBOUND_TEMPLATE.bind(buffer).codec();
        in = (StreamCodec<ByteBuf, Packet<?>>) (StreamCodec<?, ?>) GameProtocols.SERVERBOUND_TEMPLATE.bind(buffer).codec();
    }

    static PacketMeter attach(ServerPlayer player) {
        PacketMeter meter = new PacketMeter(player);
        player.connection.getConnection().channel().pipeline().addBefore("packet_handler", "deep_space_meter", meter);
        return meter;
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
        count(msg, true);
        super.write(ctx, msg, promise);
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        count(msg, false);
        super.channelRead(ctx, msg);
    }

    private synchronized void count(Object msg, boolean toClient) {
        if (msg instanceof BundlePacket<?> bundle) {
            for (Packet<?> p : bundle.subPackets()) count(p, toClient);
            return;
        }
        if (!(msg instanceof Packet<?> packet)) return;
        String name = packet instanceof ClientboundCustomPayloadPacket c ? c.payload().type().id().toString()
                : packet instanceof ServerboundCustomPayloadPacket s ? s.payload().type().id().toString()
                : packet.type().id().getPath();
        Count n = counts.computeIfAbsent((toClient ? "> " : "< ") + name, k -> new Count());
        n.packets++;
        ByteBuf buf = Unpooled.buffer();
        try {
            (toClient ? out : in).encode(buf, packet);
            int size = buf.readableBytes();
            n.bytes += size;
            n.wire += size < 256 ? size : deflated(buf.array(), size);
        } catch (RuntimeException e) {
            counts.computeIfAbsent("not measured: " + name, k -> new Count()).packets++;
        } finally {
            buf.release();
        }
    }

    private int deflated(byte[] data, int size) {
        deflater.setInput(data, 0, size);
        deflater.finish();
        int n = 0;
        while (!deflater.finished()) n += deflater.deflate(sink);
        deflater.reset();
        return n;
    }

    /** Per second, the heaviest types first ("&gt;" to the client, "&lt;" from it); starts over. */
    synchronized String summary(double seconds) {
        StringBuilder s = new StringBuilder();
        for (String way : new String[]{"> ", "< "}) {
            int packets = 0;
            long bytes = 0, wire = 0;
            for (var e : counts.entrySet()) {
                if (!e.getKey().startsWith(way)) continue;
                packets += e.getValue().packets;
                bytes += e.getValue().bytes;
                wire += e.getValue().wire;
            }
            s.append(String.format(Locale.ROOT, "%n  %s total %.1f/s, %.1f KB/s, compressed %.1f KB/s", way.equals("> ") ? "to client" : "to server",
                    packets / seconds, bytes / 1024.0 / seconds, wire / 1024.0 / seconds));
        }
        counts.entrySet().stream().sorted((a, b) -> Long.compare(b.getValue().wire, a.getValue().wire)).limit(16)
                .forEach(e -> s.append(String.format(Locale.ROOT, "%n    %-52s %7.1f/s %9.2f KB/s, compressed %8.2f", e.getKey(),
                        e.getValue().packets / seconds, e.getValue().bytes / 1024.0 / seconds, e.getValue().wire / 1024.0 / seconds)));
        counts.clear();
        return s.toString();
    }
}
