package dev.dead4w.deepspace.client;

import dev.dead4w.deepspace.DeepSpace;
import dev.dead4w.deepspace.api.DeepSpaceHooks;
import dev.dead4w.deepspace.planet.Space;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent;
import org.joml.Vector3dc;

@EventBusSubscriber(modid = DeepSpace.MOD_ID, value = Dist.CLIENT)
public final class SpaceDebugCoordinates {
    private static final Pattern TARGET = Pattern.compile(ChatFormatting.UNDERLINE
            + "(Targeted (?:Block|Fluid): )(-?\\d+), (-?\\d+), (-?\\d+)");

    private SpaceDebugCoordinates() {}

    public static String xyz(Vector3dc pos) {
        return String.format(Locale.ROOT, "XYZ: %.3f / %.3f / %.3f", pos.x(), pos.y(), pos.z());
    }

    @SubscribeEvent
    public static void render(CustomizeGuiOverlayEvent.DebugText event) {
        Minecraft mc = Minecraft.getInstance();
        Entity camera = mc.getCameraEntity();
        if (camera == null || !Space.is(camera.level())) return;

        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vector3dc pos = DeepSpaceHooks.displayPosition(camera.level(), camera.getPosition(partial));
        long x = (long) Math.floor(pos.x()), y = (long) Math.floor(pos.y()), z = (long) Math.floor(pos.z());
        String withinChunk = (x & 15) + " " + (y & 15) + " " + (z & 15);
        String dimension = camera.level().dimension().location().toString();
        List<String> left = event.getLeft();
        for (int i = 0; i < left.size(); i++) {
            String line = left.get(i);
            if (line == null) continue;
            if (line.startsWith("XYZ: ")) left.set(i, xyz(pos));
            else if (line.startsWith("Block: ")) left.set(i, "Block: " + x + " " + y + " " + z + " [" + withinChunk + "]");
            else if (line.startsWith("Chunk: ")) left.set(i, "Chunk: " + (x >> 4) + " " + (y >> 4) + " " + (z >> 4));
            else if (line.startsWith("Chunk-relative: ")) left.set(i, "Chunk-relative: " + withinChunk);
            else if (line.startsWith(dimension + " FC: ")) left.set(i, DeepSpace.id("space").toString());
        }

        List<String> right = event.getRight();
        for (int i = 0; i < right.size(); i++) {
            String line = right.get(i);
            if (line == null) continue;
            var target = TARGET.matcher(line);
            if (!target.matches()) continue;
            Vec3 center = new Vec3(Integer.parseInt(target.group(2)) + 0.5, Integer.parseInt(target.group(3)) + 0.5,
                    Integer.parseInt(target.group(4)) + 0.5);
            Vector3dc at = DeepSpaceHooks.displayPosition(camera.level(), center);
            right.set(i, ChatFormatting.UNDERLINE + target.group(1) + (long) Math.floor(at.x())
                    + ", " + (long) Math.floor(at.y()) + ", " + (long) Math.floor(at.z()));
        }
    }
}
