package dev.dead4w.deepspace;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import dev.dead4w.deepspace.planet.Asteroids;
import dev.dead4w.deepspace.planet.PlanetDebug;
import dev.dead4w.deepspace.planet.Space;
import dev.dead4w.deepspace.planet.SpaceAsteroids;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.ArrayList;
import java.util.List;

/** {@code /deepspace planet ...}: checks of planet generation, air, local time and asteroids (operators). */
@EventBusSubscriber(modid = DeepSpace.MOD_ID)
public final class DeepSpaceCommands {
    private DeepSpaceCommands() {}

    private static int send(CommandContext<CommandSourceStack> c, List<String> lines) {
        for (String l : lines) c.getSource().sendSuccess(() -> Component.literal(l), false);
        return lines.size();
    }

    private static int lod(CommandContext<CommandSourceStack> c, boolean load) {
        return send(c, dev.dead4w.deepspace.dh.LodCheck.run(c.getSource().getLevel(),
                new net.minecraft.world.level.ChunkPos(BlockPos.containing(c.getSource().getPosition())),
                IntegerArgumentType.getInteger(c, "radius"), load));
    }

    private static int eclipse(CommandContext<CommandSourceStack> c, boolean solar, int lead) {
        return eclipse(c, solar, lead, false);
    }

    private static int eclipse(CommandContext<CommandSourceStack> c, boolean solar, int lead, boolean zenith) {
        return send(c, PlanetDebug.goToEclipse(c.getSource().getLevel(), solar, lead, zenith, c.getSource().getPlayer()));
    }

    @SubscribeEvent
    public static void register(RegisterCommandsEvent e) {
        e.getDispatcher().register(Commands.literal("deepspace").requires(s -> s.hasPermission(2))
                // ships around the player in space, also in the next space level, and how they are shown
                .then(Commands.literal("ships").executes(c -> send(c, dev.dead4w.deepspace.sable.ShipGhosts.describe(c.getSource().getPlayerOrException())))
                        // self-test of the ship range, without players (ShipRangeTest): PASS/FAIL lines
                        .then(Commands.literal("test").executes(c -> {
                            var src = c.getSource();
                            boolean ok = dev.dead4w.deepspace.sable.ShipRangeTest.start(
                                    l -> src.sendSuccess(() -> Component.literal(l), false), false);
                            if (!ok) src.sendFailure(Component.literal("A ship range test is running"));
                            return ok ? 1 : 0;
                        }))
                        // a test ship here (a cube of that many blocks a side)
                        .then(Commands.literal("make").then(Commands.argument("size", IntegerArgumentType.integer(1, 16)).executes(c -> {
                            String r = dev.dead4w.deepspace.sable.ShipGhosts.make(c.getSource().getLevel(),
                                    BlockPos.containing(c.getSource().getPosition()), IntegerArgumentType.getInteger(c, "size"));
                            c.getSource().sendSuccess(() -> Component.literal(r), false);
                            return 1;
                        }))))
                // far terrain for Distant Horizons: error against generated chunks around, and speed
                .then(Commands.literal("lod")
                        // the generator as DH runs it, checked by DH's own validation
                        .then(Commands.literal("dh").executes(c -> {
                            BlockPos pos = BlockPos.containing(c.getSource().getPosition());
                            return send(c, dev.dead4w.deepspace.dh.LodDhCheck.run(c.getSource().getLevel(), pos.getX(), pos.getZ()));
                        }))
                        // error against generated chunks around, and speed ("load": load them from disk)
                        .then(Commands.argument("radius", IntegerArgumentType.integer(0, 64))
                                .executes(c -> lod(c, false))
                                .then(Commands.literal("load").executes(c -> lod(c, true)))))
                .then(Commands.literal("planet")
                        // heights straight from the generator on both sides of the seam and the pole
                        .then(Commands.literal("seam").executes(c -> send(c, PlanetDebug.seam(c.getSource().getLevel()))))
                        // air by height, gravity in space
                        .then(Commands.literal("air").executes(c -> send(c, PlanetDebug.air(c.getSource().getLevel()))))
                        // ASCII height map around
                        .then(Commands.literal("map").then(Commands.argument("step", IntegerArgumentType.integer(1, 4096)).executes(c -> {
                            BlockPos pos = BlockPos.containing(c.getSource().getPosition());
                            return send(c, PlanetDebug.map(c.getSource().getLevel(), pos.getX(), pos.getZ(),
                                    IntegerArgumentType.getInteger(c, "step"), 64, 32));
                        })))
                        // local time of day by place
                        .then(Commands.literal("sun").executes(c -> send(c, PlanetDebug.sun(c.getSource().getLevel()))))
                        // where the bodies are: distances, the Moon's phase, the season, sizes
                        .then(Commands.literal("bodies").executes(c -> send(c, PlanetDebug.bodies(c.getSource().getLevel()))))
                        // the next eclipses; "solar"/"lunar": the clock set to a game hour (or [lead] ticks) before the
                        // next one; a player running it for a solar one is put where it is seen, looking at the sun
                        .then(Commands.literal("eclipse").executes(c -> send(c, PlanetDebug.eclipses()))
                                .then(Commands.literal("solar").executes(c -> eclipse(c, true, 1000))
                                        // the total one of the next ten years with the sun highest, at its greatest
                                        .then(Commands.literal("zenith").executes(c -> eclipse(c, true, 0, true)))
                                        .then(Commands.argument("lead", IntegerArgumentType.integer(0, 24000)).executes(c ->
                                                eclipse(c, true, IntegerArgumentType.getInteger(c, "lead")))))
                                .then(Commands.literal("lunar").executes(c -> eclipse(c, false, 1000))
                                        .then(Commands.argument("lead", IntegerArgumentType.integer(0, 24000)).executes(c ->
                                                eclipse(c, false, IntegerArgumentType.getInteger(c, "lead"))))))
                        // asteroids near here (space) and the nearest field
                        .then(Commands.literal("asteroids").executes(c -> {
                            var level = c.getSource().getLevel();
                            var here = c.getSource().getPosition();
                            var g = Space.toGlobal(level.dimension(), here.x, here.y, here.z);
                            long gx = (long) Math.floor(g.x), gz = (long) Math.floor(g.z);
                            int gy = (int) Math.floor(g.y);
                            List<String> lines = new ArrayList<>();
                            lines.add(level.dimension().location() + ", global " + gx + " " + gy + " " + gz);
                            lines.addAll(Asteroids.near(level.getSeed(), gx, gy, gz, 256, Asteroids.MIN_Y, Asteroids.MAX_Y));
                            lines.add(Asteroids.nearestField(level.getSeed(), gx, gz));
                            return send(c, lines);
                        }).then(Commands.literal("make").executes(c -> { // make the nearest asteroid now
                            String r = SpaceAsteroids.makeNearest(c.getSource().getLevel(), BlockPos.containing(c.getSource().getPosition()));
                            c.getSource().sendSuccess(() -> Component.literal(r), false);
                            return 1;
                        })))));
    }
}
