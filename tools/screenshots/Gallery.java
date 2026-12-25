package dev.dead4w.deepspace.client;

import dev.dead4w.deepspace.planet.Planet;
import dev.dead4w.deepspace.planet.Space;
import dev.dead4w.deepspace.planet.SpaceSectors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.io.IOException;
import java.nio.file.Path;

/** Only compiled for tools/screenshots.sh. The game directory is disposable. */
@EventBusSubscriber(modid = "deep_space", value = Dist.CLIENT)
public final class Gallery {
    private record Shot(String name, int time, int height, int yaw, int pitch) {}
    private static final Shot[] SHOTS = {
            new Shot("dawn", 100, 160, -65, -16),
            new Shot("day", 6000, 160, 65, -28),
            new Shot("sunset", 11600, 160, 65, -16),
            new Shot("night", 18000, 160, 65, -28),
            new Shot("space", 11000, 0, 0, -5),
            new Shot("low", 9500, 5400, 65, 34),
            new Shot("high", 9500, 26000, 65, 89),
            new Shot("earth", 11000, 0, 101, 0)
    };
    private static boolean started;
    private static int index;
    private static long next;
    private static int frames;

    private static void checkMaps() {
        for (Planet p : Planet.all()) {
            var config = dev.dead4w.deepspace.DeepSpaceConfig.mapSize(p.name());
            int x = config.width() / 2, z = config.height() / 2;
            var seam = p.cross(x + 1, 0, 0);
            var pole = p.cross(0, z + 1, 0);
            var pos = p.fromSpace(p.toSpace(x - 10, 160, z * 0.8));
            if (seam == null || seam.x() != 1 - x || pole == null || pole.z() != z - 1
                    || pole.x() != -x || pos.distance(x - 10, 160, z * 0.8) > 0.01)
                throw new IllegalStateException("Map projection failed for " + p.name());
        }
    }

    @SubscribeEvent
    static void tick(ClientTickEvent.Post event) throws IOException {
        var mc = Minecraft.getInstance();
        if (!started && mc.screen instanceof TitleScreen && mc.getOverlay() == null) {
            started = true;
            checkMaps();
            var rules = new GameRules();
            rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
            rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, null);
            var settings = new LevelSettings("Gallery", GameType.SPECTATOR, false, Difficulty.PEACEFUL,
                    true, rules, WorldDataConfiguration.DEFAULT);
            mc.createWorldOpenFlows().createFreshLevel("gallery", settings, new WorldOptions(481516L, true, false),
                    WorldPresets::createNormalWorldDimensions, mc.screen);
            return;
        }
        if (!started || mc.player == null || mc.screen != null || mc.getOverlay() != null || index >= SHOTS.length) return;
        mc.options.hideGui = true;
        var shot = SHOTS[index];
        Planet earth = Planet.OVERWORLD;
        var dim = shot.height == 0 ? Space.key(earth, 0, 0)
                : shot.height >= Planet.ORBIT_Y ? earth.orbitDimension() : Level.OVERWORLD;
        if (next == 0) {
            System.out.println("Gallery: " + shot.name);
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            server.execute(() -> {
                var target = shot.height == 0 ? SpaceSectors.level(server, dim) : server.getLevel(dim);
                double distance = Math.max(earth.radius() * 2.5, earth.radius() + 100000);
                server.getAllLevels().forEach(level -> level.setDayTime(shot.time));
                server.getPlayerList().getPlayer(id).teleportTo(target, shot.height == 0 ? distance : 0,
                        shot.height == 0 ? 200 : shot.height, shot.height == 0 ? distance * 0.2 : 0, shot.yaw, shot.pitch);
            });
            next = System.currentTimeMillis() + (index == 0 ? 9000 : 5000);
            frames = 0;
            return;
        }
        if (mc.level.dimension() != dim || mc.level.getDayTime() != shot.time) return;
        mc.player.setYRot(shot.yaw);
        mc.player.setXRot(shot.pitch);
        if (++frames < 32 || System.currentTimeMillis() < next) return;
        try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            image.writeToFile(Path.of(shot.name + ".png"));
        }
        next = 0;
        if (++index == SHOTS.length) mc.stop();
    }
}
