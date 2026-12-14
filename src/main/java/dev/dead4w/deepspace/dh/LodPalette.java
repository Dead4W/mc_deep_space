package dev.dead4w.deepspace.dh;

import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What a far column is made of, by biome: the surface rules of our planets and of vanilla's Overworld, boiled down
 * to a top block, what lies under it, bare rock on steep slopes, the floor under water, and statistical tree
 * canopies so far forests read as forests. Distant Horizons tints grass, leaves and water by the biome.
 */
final class LodPalette {
    private LodPalette() {}

    /**
     * @param top    the surface block on flat ground
     * @param under  the few blocks under it
     * @param steep  the surface on steep slopes
     * @param floor  the surface under water
     * @param frozen water freezes on top
     */
    record Ground(BlockState top, BlockState under, BlockState steep, BlockState floor, boolean frozen) {}

    /**
     * @param cover share of the ground under canopy (0: no trees)
     * @param minH  lowest canopy top above the ground
     * @param maxH  highest canopy top above the ground
     * @param depth canopy thickness
     */
    record Trees(float cover, BlockState leaves, BlockState log, int minH, int maxH, int depth) {
        static final Trees NONE = new Trees(0, Blocks.AIR.defaultBlockState(), Blocks.AIR.defaultBlockState(), 0, 0, 0);
    }

    private static final Map<Holder<Biome>, Ground> GROUND = new ConcurrentHashMap<>();
    private static final Map<Holder<Biome>, Trees> TREES = new ConcurrentHashMap<>();

    static Ground ground(Holder<Biome> biome) {
        return GROUND.computeIfAbsent(biome, LodPalette::groundOf);
    }

    static Trees trees(Holder<Biome> biome) {
        return TREES.computeIfAbsent(biome, LodPalette::treesOf);
    }

    private static String name(Holder<Biome> biome) {
        return biome.unwrapKey().map(k -> k.location().getPath()).orElse("");
    }

    private static BlockState s(net.minecraft.world.level.block.Block b) {
        return b.defaultBlockState();
    }

    private static Ground groundOf(Holder<Biome> biome) {
        String n = name(biome);
        BlockState stone = s(Blocks.STONE), dirt = s(Blocks.DIRT), sand = s(Blocks.SAND), gravel = s(Blocks.GRAVEL);
        // our planets (their noise settings' surface rules)
        if (n.equals("moon")) return new Ground(s(Blocks.CALCITE), s(Blocks.ANDESITE), s(Blocks.ANDESITE), s(Blocks.ANDESITE), false);
        if (n.equals("mars_polar")) return new Ground(s(Blocks.SNOW_BLOCK), s(Blocks.PACKED_ICE), s(Blocks.PACKED_ICE), s(Blocks.PACKED_ICE), false);
        if (n.startsWith("mars")) return new Ground(s(Blocks.RED_SAND), s(Blocks.RED_SANDSTONE), s(Blocks.TERRACOTTA), s(Blocks.RED_SAND), false);
        boolean frozen = n.contains("frozen") || n.contains("ice") || n.contains("snowy_");
        // vanilla Overworld
        if (n.contains("ocean")) {
            BlockState f = n.contains("deep") || n.contains("cold") || n.contains("frozen") ? gravel : sand;
            return new Ground(f, f, stone, f, n.contains("frozen"));
        }
        if (n.contains("river")) return new Ground(sand, sand, stone, gravel, frozen);
        if (n.equals("snowy_beach")) return new Ground(s(Blocks.SNOW_BLOCK), sand, stone, sand, true);
        if (n.contains("beach") || n.equals("desert")) return new Ground(sand, s(Blocks.SANDSTONE), s(Blocks.SANDSTONE), sand, false);
        if (n.contains("badlands")) return new Ground(s(Blocks.RED_SAND), s(Blocks.TERRACOTTA), s(Blocks.ORANGE_TERRACOTTA), s(Blocks.RED_SAND), false);
        if (n.equals("stony_shore") || n.equals("stony_peaks")) return new Ground(stone, stone, stone, gravel, false);
        if (n.equals("windswept_gravelly_hills")) return new Ground(gravel, gravel, stone, gravel, false);
        if (n.contains("peaks") || n.contains("snowy_slopes") || n.equals("ice_spikes") || n.equals("grove"))
            return new Ground(s(Blocks.SNOW_BLOCK), s(Blocks.SNOW_BLOCK), stone, gravel, true);
        if (n.contains("mushroom")) return new Ground(s(Blocks.MYCELIUM), dirt, stone, dirt, false);
        if (n.equals("mangrove_swamp")) return new Ground(s(Blocks.MUD), s(Blocks.MUD), s(Blocks.MUD), s(Blocks.MUD), false);
        if (n.contains("swamp")) return new Ground(s(Blocks.GRASS_BLOCK), dirt, dirt, dirt, false);
        boolean snow = frozen || biome.value().getBaseTemperature() < 0.15f;
        BlockState grass = snow ? s(Blocks.SNOW_BLOCK) : s(Blocks.GRASS_BLOCK);
        if (n.contains("old_growth") && n.contains("taiga")) grass = s(Blocks.PODZOL);
        return new Ground(grass, dirt, stone, n.contains("windswept") ? gravel : dirt, snow);
    }

    private static Trees treesOf(Holder<Biome> biome) {
        String n = name(biome);
        BlockState oak = s(Blocks.OAK_LEAVES), oakLog = s(Blocks.OAK_LOG);
        if (n.equals("dark_forest")) return new Trees(0.9f, s(Blocks.DARK_OAK_LEAVES), s(Blocks.DARK_OAK_LOG), 7, 10, 4);
        if (n.contains("birch")) return new Trees(0.65f, s(Blocks.BIRCH_LEAVES), s(Blocks.BIRCH_LOG), 7, 11, 4);
        if (n.equals("cherry_grove")) return new Trees(0.45f, s(Blocks.CHERRY_LEAVES), s(Blocks.CHERRY_LOG), 7, 9, 3);
        if (n.contains("jungle")) {
            float c = n.contains("sparse") ? 0.35f : n.contains("bamboo") ? 0.5f : 0.85f;
            return new Trees(c, s(Blocks.JUNGLE_LEAVES), s(Blocks.JUNGLE_LOG), 9, 22, 4);
        }
        if (n.contains("taiga"))
            return new Trees(n.contains("old_growth") ? 0.75f : n.contains("snowy") ? 0.35f : 0.6f,
                    s(Blocks.SPRUCE_LEAVES), s(Blocks.SPRUCE_LOG), 8, n.contains("old_growth") ? 24 : 13, 6);
        if (n.equals("grove")) return new Trees(0.4f, s(Blocks.SPRUCE_LEAVES), s(Blocks.SPRUCE_LOG), 8, 13, 6);
        if (n.equals("mangrove_swamp")) return new Trees(0.7f, s(Blocks.MANGROVE_LEAVES), s(Blocks.MANGROVE_LOG), 7, 12, 4);
        if (n.contains("swamp")) return new Trees(0.35f, oak, oakLog, 6, 9, 3);
        if (n.contains("savanna")) return new Trees(0.12f, s(Blocks.ACACIA_LEAVES), s(Blocks.ACACIA_LOG), 6, 9, 2);
        if (n.contains("forest")) return new Trees(n.contains("windswept") ? 0.4f : 0.7f, oak, oakLog, 6, 9, 3);
        if (n.equals("wooded_badlands")) return new Trees(0.15f, oak, oakLog, 5, 7, 2);
        if (n.equals("meadow") || n.equals("windswept_hills") || n.equals("plains") || n.equals("sunflower_plains"))
            return new Trees(n.equals("windswept_hills") ? 0.08f : 0.03f, oak, oakLog, 6, 8, 3);
        return Trees.NONE;
    }
}
