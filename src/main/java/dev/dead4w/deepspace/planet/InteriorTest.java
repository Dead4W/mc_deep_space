package dev.dead4w.deepspace.planet;

import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import org.joml.Vector3d;

/** Run only in a disposable world with -PselfTest=interior. */
@EventBusSubscriber(modid = DeepSpace.MOD_ID)
public final class InteriorTest {
    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
    }

    @SubscribeEvent
    static void test(ServerStartedEvent event) {
        if (!"interior".equals(System.getProperty("deepspace.selftest"))) return;
        var server = event.getServer();
        try {
            var earth = server.overworld();
            var bottom = new BlockPos(8, -64, 8);
            check(earth.getMinBuildHeight() == -64 && earth.getBlockState(bottom).is(Blocks.DEEPSLATE), "floor");
            var rule = Transfer.rule(earth);
            check(rule.target(new Vector3d(8, -64, 8)) == null, "surface");
            var first = rule.target(new Vector3d(8, -64.1, 8));
            check(first.pos().y == 352 && Transfer.rule(first.level()).target(first.pos()) == null, "entry");
            var fresh = first.level().getChunk(0, 0);
            check(fresh.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, 8, 8) == 367,
                    "solid chunk height");
            check(fresh.getSections()[0].getStates().getSerializedSize() < 16, "single-state section");
            earth.setBlock(new BlockPos(3, -55, 3), Blocks.LAVA.defaultBlockState(), 2 | 16);
            InteriorOverlap.copy(server, new net.minecraft.world.level.ChunkPos(0, 0));
            for (var pos : BlockPos.betweenClosed(0, -64, 0, 15, -49, 15))
                check(earth.getBlockState(pos) == first.level().getBlockState(pos.above(416)), "overlap as generated");
            earth.removeBlock(bottom, false);
            check(first.level().getBlockState(bottom.above(416)).isAir(), "shaft");
            check(first.level().getBlockState(bottom.above(415)).is(Blocks.DEEPSLATE), "rock");
            var window = InteriorWindow.sample(earth, bottom.getCenter(), false);
            check(window.stream().anyMatch(s -> s.pos().equals(bottom.below()) && s.state().is(Blocks.DEEPSLATE)), "view down");
            first.level().removeBlock(bottom.above(415), false);
            window = InteriorWindow.sample(earth, bottom.getCenter(), false);
            check(window.stream().noneMatch(s -> s.pos().equals(bottom.below()) && !s.state().isAir())
                    && window.stream().anyMatch(s -> s.pos().equals(bottom.below(2))), "deeper shaft");
            var layer = first.level();
            for (int y = 0; y <= 80; y++) earth.setBlock(bottom.above(y), Blocks.AIR.defaultBlockState(), 2);
            earth.setBlock(bottom.above(81), Blocks.GOLD_BLOCK.defaultBlockState(), 2);
            var eye = bottom.above(415).getCenter();
            check(InteriorWindow.sample(layer, eye, true).stream().anyMatch(s ->
                    s.pos().equals(bottom.above(497)) && s.state().is(Blocks.GOLD_BLOCK)), "look up past overlap");
            earth.setBlock(bottom.above(5), Blocks.DEEPSLATE.defaultBlockState(), 2);
            check(InteriorWindow.sample(layer, eye, true).isEmpty(), "closed shaft");
            int count = (Interior.depth() + 351) / 352;
            for (int i = 1; i < count; i++) {
                var down = Transfer.rule(layer).target(new Vector3d(8, -0.5, 8));
                check(down.pos().y == 351.5 && down.level().dimension() == Interior.key(i + 1), "down");
                if (i == 1) {
                    layer.removeBlock(new BlockPos(8, 0, 8), false);
                    check(down.level().getBlockState(new BlockPos(8, 352, 8)).isAir(), "overlap");
                }
                layer = down.level();
            }
            int core = count * 352 - Interior.depth();
            var flip = Transfer.rule(layer).target(new Vector3d(8.5, core - 0.5, 8.5));
            int opposite = 8 - Planet.OVERWORLD.halfC();
            check(flip.pos().equals(opposite + 0.5, core + 0.5, -8.5), "antipode");
            layer.removeBlock(new BlockPos(8, core, 8), false);
            check(layer.getBlockState(new BlockPos(opposite, core - 1, -9)).isAir(), "core block");
            for (int i = count; i > 0; i--) {
                var up = Transfer.rule(layer).target(new Vector3d(opposite, 352.5, -9));
                check(up.level().dimension() == Interior.key(i - 1) && up.pos().y == (i == 1 ? -63.5 : 0.5), "up");
                layer = up.level();
            }
            DeepSpace.LOG.info("Interior test passed: {} layers", count);
        } finally {
            server.halt(false);
        }
    }
}
