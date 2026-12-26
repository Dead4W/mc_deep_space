package dev.dead4w.deepspace.planet;

import dev.dead4w.deepspace.DeepSpace;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Disposable server only, run with -PselfTest=seams. */
@EventBusSubscriber(modid = DeepSpace.MOD_ID)
public final class SeamTest {
    private static Zombie target(ServerLevel level, double x, double y, double z) {
        var chunk = level.getChunkAt(BlockPos.containing(x, y, z));
        level.setChunkForced(chunk.getPos().x, chunk.getPos().z, true);
        level.getChunkSource().tick(() -> true, false);
        var mob = new Zombie(level);
        mob.moveTo(x, y, z, 0, 0);
        if (!level.addFreshEntity(mob)) throw new AssertionError("spawn");
        long end = System.nanoTime() + 10_000_000_000L;
        while (level.getEntity(mob.getId()) == null && System.nanoTime() < end) {
            if (!level.getChunkSource().pollTask()) java.util.concurrent.locks.LockSupport.parkNanos(1000000);
        }
        if (level.getEntity(mob.getId()) == null) throw new AssertionError("invisible target");
        return mob;
    }

    private static void fire(ServerLevel level, Vec3 start, Vec3 velocity, Zombie target, boolean expect, String name) {
        var arrow = new Arrow(EntityType.ARROW, level);
        arrow.setPos(start);
        arrow.setDeltaMovement(velocity);
        float before = target.getHealth();
        arrow.tick();
        if ((target.getHealth() < before) != expect) throw new AssertionError(name);
        arrow.discard();
        DeepSpace.LOG.info("Seam test passed: {}", name);
    }

    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
        DeepSpace.LOG.info("Seam test passed: {}", name);
    }

    /** The blocks of layer one under the surface level behave as its own. */
    private static void floor(ServerLevel earth, ServerLevel lower) {
        var hole = new BlockPos(24, -64, 24);
        for (int y = 0; y < 4; y++) earth.removeBlock(hole.above(y), false);
        check(earth.getBlockState(hole.below()).is(Blocks.DEEPSLATE), "read under the floor");
        check(!earth.noCollision(new net.minecraft.world.phys.AABB(24.2, -64.5, 24.2, 24.8, -63, 24.8)), "stand on layer one");
        var ball = new net.minecraft.world.entity.projectile.Snowball(EntityType.SNOWBALL, earth);
        ball.setPos(24.5, -63.5, 24.5);
        ball.setDeltaMovement(0, -2, 0);
        ball.tick();
        check(ball.isRemoved(), "snowball breaks on layer one");
        check(earth.destroyBlock(hole.below(), true), "dig through the floor");
        check(lower.getBlockState(hole.below().above(416)).isAir(), "dug in layer one");
        check(earth.noCollision(new net.minecraft.world.phys.AABB(24.2, -64.5, 24.2, 24.8, -63, 24.8)), "fall through");
        check(earth.setBlock(hole.below(), Blocks.GOLD_BLOCK.defaultBlockState(), 3)
                && lower.getBlockState(hole.below().above(416)).is(Blocks.GOLD_BLOCK), "build through the floor");
        earth.removeBlock(hole.below(), false);
        // a blast in the surface level reaches down the shaft
        for (int y = 348; y < 351; y++) lower.removeBlock(new BlockPos(24, y, 24), false);
        var victim = target(lower, 24.5, 348, 24.5);
        victim.setNoAi(true);
        earth.explode(null, 24.5, -62.5, 24.5, 4, net.minecraft.world.level.Level.ExplosionInteraction.NONE);
        check(victim.getHealth() < victim.getMaxHealth(), "blast through the floor");
        victim.discard();
    }

    private static void longitude(ServerLevel earth, int h) {
        for (int x = -8; x < 8; x++) for (int z = 0; z < 8; z++)
            earth.setBlock(new BlockPos(x < 0 ? h + x : x - h, 289, z), Blocks.STONE.defaultBlockState(), 2);
        var west = target(earth, h - 2, 290, 4.5);
        var east = target(earth, 2 - h, 290, 4.5);
        check(Math.abs(west.distanceTo(east) - 4) < 0.01, "distance");
        check(west.hasLineOfSight(east), "sight");
        west.setOnGround(true);
        var path = new net.minecraft.world.level.pathfinder.Path[1];
        SeamQuery.borrow(east, SeamQuery.between(west, east, 32), null, () -> path[0] = west.getNavigation().createPath(east, 0));
        check(path[0] != null && path[0].canReach(), "path");
        west.moveTo(h + 0.2, 290, 4.5);
        west.getNavigation().moveTo(path[0], 1);
        PlanetWrap.carry(west, Planet.OVERWORLD);
        check(west.getX() == 0.2 - h && path[0].getEndNode().x == 2 - h, "path goes on after the edge");
        west.moveTo(h - 2, 290, 4.5);
        earth.explode(null, h - 0.5, 290.5, 4.5, 3, net.minecraft.world.level.Level.ExplosionInteraction.NONE);
        check(east.getHealth() < east.getMaxHealth() && east.getDeltaMovement().x > 0, "blast pushes away across the edge");
        east.setDeltaMovement(Vec3.ZERO);
        east.invulnerableTime = 0;
        east.hurt(earth.damageSources().mobAttack(west), 1);
        check(east.getDeltaMovement().x > 0, "blow pushes away across the edge");
        var item = new net.minecraft.world.entity.item.ItemEntity(earth, h + 1.5, 291, 4.5, new net.minecraft.world.item.ItemStack(Blocks.STONE));
        check(earth.addFreshEntity(item) && item.getX() == 1.5 - h, "drops land on the map");
        item.discard();
        west.discard();
        east.discard();
    }

    /** The strips over the poles of every planet: there and back is where one was, for points and chunks alike. */
    private static void strips() {
        var random = new java.util.Random(1);
        for (var p : Planet.all()) {
            int h = p.halfC(), q = p.quarterC();
            for (int i = 0; i < 20000; i++) {
                double x = (random.nextDouble() * 2 - 1) * h, d = random.nextDouble() * 300 + 0.01;
                int side = random.nextBoolean() ? 1 : -1;
                var there = p.cross(x, side * (q + d), 0);
                var back = p.cross(there.x(), side * (q + d), 0);
                if (!there.overPole() || Math.abs(there.z() - side * (q - d)) > 1e-6 || Math.abs(back.x() - x) > 1e-6
                        || Math.abs(p.wrapX(there.x() - x - h)) > Planet.STRIP * 16) throw new AssertionError(p + " strip at " + x);
                int cx = (int) Math.floor(x / 16), cz = Math.floorDiv((int) Math.floor(side * (q + d)), 16);
                var real = SeamView.canonical(p, cx, cz);
                if (real.x != Math.floorDiv((int) Math.floor(there.x()), 16) || real.z != Math.floorDiv((int) Math.floor(there.z()), 16))
                    throw new AssertionError(p + " chunk at " + x);
                boolean[] seen = new boolean[1];
                SeamView.images(p, real.x, real.z, image -> {
                    seen[0] |= image.x == cx && image.z == cz;
                    if (!real.equals(SeamView.canonical(p, image.x, image.z))) throw new AssertionError(p + " image at " + x);
                });
                if (d < 40 * 16 && !seen[0]) throw new AssertionError(p + " no image at " + x);
            }
        }
        DeepSpace.LOG.info("Seam test passed: strips");
    }

    /** What is built over a pole is turned, not mirrored. */
    private static void pole(ServerLevel earth, int q) {
        target(earth, 8, 280, q - 1).discard();
        var stairs = Blocks.OAK_STAIRS.defaultBlockState().setValue(net.minecraft.world.level.block.StairBlock.FACING, net.minecraft.core.Direction.EAST);
        var out = new BlockPos(9, 285, q + 1);
        check(earth.setBlock(out, stairs, 3) && earth.getBlockState(out) == stairs, "build over the pole");
        var real = SeamView.canonical(earth, out);
        check(earth.getBlockState(real).getValue(net.minecraft.world.level.block.StairBlock.FACING) == net.minecraft.core.Direction.WEST, "turned over the pole");
        check(SeamView.canonical(earth, out.east()).equals(real.west()) && SeamView.canonical(earth, out.south()).equals(real.north()), "turned ground");
        earth.removeBlock(out, false);
        var mob = target(earth, 9.25, 280, q - 0.5);
        mob.setPos(9.25, 280, q + 0.5);
        mob.setYRot(0);
        mob.setDeltaMovement(0.1, 0, 0.3);
        PlanetWrap.carry(mob, Planet.OVERWORLD);
        var v = mob.getDeltaMovement();
        check(mob.getZ() == q - 0.5 && Math.abs(net.minecraft.util.Mth.wrapDegrees(mob.getYRot() - 180)) < 0.01
                && v.x == -0.1 && v.z == -0.3, "walk over the pole");
        mob.discard();
    }

    @SubscribeEvent
    static void test(ServerStartedEvent event) {
        if (!"seams".equals(System.getProperty("deepspace.selftest"))) return;
        var server = event.getServer();
        try {
            var earth = server.overworld();
            int h = Planet.OVERWORLD.halfC(), q = Planet.OVERWORLD.quarterC();
            var far = target(earth, -h+1, 280, 8);
            var start = new Vec3(h-2, 281, 8);
            var east = new Vec3(4, 0, 0);
            var near = target(earth, h-1, 280, 8);
            fire(earth, start, east, near, true, "nearest first");
            near.discard();
            fire(earth, start, east, far, true, "longitude");
            far.discard();
            strips();
            var over = Planet.OVERWORLD.cross(9, q + 1, 0);
            var pole = target(earth, over.x(), 280, over.z());
            fire(earth, new Vec3(8, 281, q-1), new Vec3(1.5, 0, 3), pole, true, "diagonal pole");
            pole(earth, q);
            var lower = SpaceSectors.level(server, Interior.key(1));
            var below = target(lower, 8.5, 348, 8.5);
            var floor = new BlockPos(8, -64, 8);
            earth.removeBlock(floor, false);
            earth.removeBlock(floor.above(), false);
            for (int y = 348; y < 351; y++) lower.removeBlock(new BlockPos(8, y, 8), false);
            var down = new Vec3(0, -5, 0);
            fire(earth, floor.getCenter(), down, below, false, "solid floor");
            lower.setBlock(new BlockPos(8, 351, 8), Blocks.AIR.defaultBlockState(), 2);
            fire(earth, floor.getCenter(), down, below, true, "open shaft");
            below.discard();
            var above = target(earth, 8.5, -64, 8.5);
            fire(lower, new Vec3(8.5, 350, 8.5), new Vec3(0, 3, 0), above, true, "upward shaft");
            above.discard();
            var deep = target(lower, 8.5, 345, 8.5);
            for (int y = 345; y <= 348; y++) lower.removeBlock(new BlockPos(8, y, 8), false);
            var arrow = new Arrow(EntityType.ARROW, earth);
            arrow.setPos(floor.getCenter());
            arrow.setDeltaMovement(0, -2, 0);
            earth.addFreshEntity(arrow);
            arrow.tick();
            Transfer.flight(new EntityTickEvent.Post(arrow));
            Transfer.finishFlight(new ServerTickEvent.Post(() -> true, server));
            if (!(lower.getEntity(arrow.getUUID()) instanceof Arrow moved) || moved.getY() != 350.5)
                throw new AssertionError("flight remainder");
            float before = deep.getHealth();
            moved.tick();
            moved.tick();
            if (deep.getHealth() >= before) throw new AssertionError("continued flight");
            deep.discard();
            floor(earth, lower);
            longitude(earth, h);
            DeepSpace.LOG.info("All seam tests passed");
        } finally {
            server.halt(false);
        }
    }
}
