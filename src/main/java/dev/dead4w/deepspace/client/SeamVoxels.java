package dev.dead4w.deepspace.client;

import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.handlers.ClientPayloadHandler;
import net.neoforged.neoforge.network.payload.SyncAttachmentsPayload;

import java.util.ArrayDeque;
import java.util.concurrent.CompletableFuture;

/**
 * The data that comes with chunks (terrain_voxel's shapes above all) takes milliseconds a chunk to read, and across a
 * seam it comes for all of them at once. A frame reads as much as it has time for, the rest waits, in order.
 */
@EventBusSubscriber(modid = DeepSpace.MOD_ID, value = Dist.CLIENT)
public final class SeamVoxels {
    private SeamVoxels() {}

    private static final long BUDGET = 5_000_000;
    private record Waiting(SyncAttachmentsPayload payload, IPayloadContext context) {}
    private static final ArrayDeque<Waiting> QUEUE = new ArrayDeque<>();
    /** What is left to do for the images of chunks across a seam: their blocks first, then this data. */
    private static final ArrayDeque<Runnable> CHUNKS = new ArrayDeque<>(), IMAGES = new ArrayDeque<>();
    /** Images whose data is being read on other threads. */
    private static int reads;
    private static long spent, started;
    private static boolean reading;

    /** Whether it has to wait. */
    public static boolean defer(SyncAttachmentsPayload payload, IPayloadContext context) {
        if (reading || !(payload.target() instanceof SyncAttachmentsPayload.ChunkTarget)) return false;
        if (QUEUE.isEmpty() && spent < BUDGET) {
            started = System.nanoTime();
            return false;
        }
        QUEUE.add(new Waiting(payload, context));
        return true;
    }

    /** One was read at once. */
    public static void done() {
        if (!reading && started != 0) spent += System.nanoTime() - started;
        started = 0;
    }

    /** Whether chunks still lack their data. */
    public static boolean pending() {
        return reads > 0 || !QUEUE.isEmpty() || !CHUNKS.isEmpty() || !IMAGES.isEmpty();
    }

    public static void later(Runnable image) {
        IMAGES.add(image);
    }

    public static void chunk(Runnable image) {
        CHUNKS.add(image);
    }

    /** Reads what only touches the data itself on another thread: it waits there for others who read. */
    public static void read(LevelChunk chunk, Runnable reading) {
        reads++;
        CompletableFuture.runAsync(reading, Util.backgroundExecutor()).whenCompleteAsync((done, failed) -> {
            reads--;
            if (failed != null) DeepSpace.LOG.warn("Could not read the shapes of the chunk image at {}", chunk.getPos(), failed);
            redraw(chunk);
        }, Minecraft.getInstance());
    }

    /** What was drawn before its shapes came. */
    private static void redraw(LevelChunk chunk) {
        var level = Minecraft.getInstance().level;
        if (chunk.getLevel() != level) return;
        var sections = chunk.getSections();
        for (int i = 0; i < sections.length; i++)
            if (!sections[i].hasOnlyAir() && sections[i].maybeHas(state -> state.getBlockHolder().unwrapKey()
                    .filter(key -> key.location().getNamespace().equals("terrain_voxel")).isPresent()))
                Minecraft.getInstance().levelRenderer.setSectionDirty(chunk.getPos().x, chunk.getSectionYFromSectionIndex(i), chunk.getPos().z);
    }

    @SubscribeEvent
    static void frame(RenderFrameEvent.Pre event) {
        spent = 0;
        if (QUEUE.isEmpty() && CHUNKS.isEmpty() && IMAGES.isEmpty()) return;
        var level = Minecraft.getInstance().level;
        long start = System.nanoTime();
        reading = true;
        try {
            while (!CHUNKS.isEmpty() && System.nanoTime() - start < BUDGET) CHUNKS.poll().run();
            while (!QUEUE.isEmpty() && System.nanoTime() - start < BUDGET) {
                var next = QUEUE.poll();
                if (level != null && next.payload.target() instanceof SyncAttachmentsPayload.ChunkTarget(var pos)
                        && level.getChunkSource().getChunkNow(pos.x, pos.z) instanceof LevelChunk chunk) {
                    ClientPayloadHandler.handle(next.payload, next.context);
                    redraw(chunk);
                }
            }
            while (!IMAGES.isEmpty() && System.nanoTime() - start < BUDGET) IMAGES.poll().run();
        } finally {
            reading = false;
        }
        spent = System.nanoTime() - start;
    }

    @SubscribeEvent
    static void unload(LevelEvent.Unload event) {
        if (!event.getLevel().isClientSide()) return;
        QUEUE.clear();
        CHUNKS.clear();
        IMAGES.clear();
    }

    @SubscribeEvent
    static void left(ClientPlayerNetworkEvent.LoggingOut event) {
        QUEUE.clear();
        CHUNKS.clear();
        IMAGES.clear();
    }
}
