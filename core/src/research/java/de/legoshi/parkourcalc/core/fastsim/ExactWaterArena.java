package de.legoshi.parkourcalc.core.fastsim;

import java.util.Random;

final class ExactWaterArena {

    private static final double[] CUBE = {0, 0, 0, 1, 1, 1};
    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, CUBE);
    private static final BlockKind SLAB = BlockKind.of("minecraft:stone_slab", 0, 0.6F, new double[] {0, 0, 0, 1, 0.5, 1});
    private static final BlockKind SOUL = BlockKind.of("minecraft:soul_sand", 0, 0.6F, new double[] {0, 0, 0, 1, 0.875, 1});
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 5, 0.6F, new double[] {0, 0, 0, 0.125, 1, 1});

    private static final BlockKind WEB = BlockKind.of("minecraft:web", 0, 0.6F, new double[0]);

    private ExactWaterArena() {
    }

    private static BlockKind liquid(Random random, boolean flows) {
        boolean lava = random.nextInt(6) == 0;
        int meta = flows && random.nextInt(2) == 0 ? random.nextInt(16) : 0;
        return BlockKind.of(lava ? "minecraft:lava" : "minecraft:water", meta, 0.6F, new double[0]);
    }

    static boolean builds(String kind) {
        return kind.equals("pools") || kind.equals("streams") || kind.equals("soaked");
    }

    static FastWorld build(Random random, int offsetX, int offsetZ, String kind) {
        boolean flows = !kind.equals("pools");
        boolean webs = kind.equals("soaked");
        int size = 14;
        int floor = 60;
        FastWorld world = new FastWorld(offsetX - 2, floor - 4, offsetZ - 2, offsetX + size + 2, floor + 12, offsetZ + size + 2);
        int pools = random.nextInt(3);
        for (int x = 0; x < size; x++) {
            for (int z = 0; z < size; z++) {
                world.set(offsetX + x, floor - 2, offsetZ + z, STONE);
                boolean pool = random.nextInt(10) < 2 + 3 * pools;
                world.set(offsetX + x, floor - 1, offsetZ + z, pool ? liquid(random, flows) : STONE);
                for (int y = floor; y < floor + 4; y++) {
                    int pick = random.nextInt(40);
                    if (pick < 4) world.set(offsetX + x, y, offsetZ + z, liquid(random, flows));
                    else if (pick < 8) world.set(offsetX + x, y, offsetZ + z, STONE);
                    else if (pick == 8) world.set(offsetX + x, y, offsetZ + z, SLAB);
                    else if (pick == 9) world.set(offsetX + x, y, offsetZ + z, SOUL);
                    else if (pick == 10) world.set(offsetX + x, y, offsetZ + z, LADDER);
                    else if (pick < 13 && webs) world.set(offsetX + x, y, offsetZ + z, WEB);
                }
            }
        }
        return world;
    }
}
