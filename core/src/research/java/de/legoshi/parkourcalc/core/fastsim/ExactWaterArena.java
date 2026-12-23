package de.legoshi.parkourcalc.core.fastsim;

import java.util.Random;

final class ExactWaterArena {

    private static final double[] CUBE = {0, 0, 0, 1, 1, 1};
    private static final BlockKind STONE = BlockKind.of("minecraft:stone", 0, 0.6F, CUBE);
    private static final BlockKind SLAB = BlockKind.of("minecraft:stone_slab", 0, 0.6F, new double[] {0, 0, 0, 1, 0.5, 1});
    private static final BlockKind SOUL = BlockKind.of("minecraft:soul_sand", 0, 0.6F, new double[] {0, 0, 0, 1, 0.875, 1});
    private static final BlockKind LADDER = BlockKind.of("minecraft:ladder", 5, 0.6F, new double[] {0, 0, 0, 0.125, 1, 1});

    private static final BlockKind SLIME = BlockKind.of("minecraft:slime", 0, 0.8F, CUBE);
    private static final BlockKind WEB = BlockKind.of("minecraft:web", 0, 0.6F, new double[0]);

    private ExactWaterArena() {
    }

    private static BlockKind liquid(Random random, boolean flows) {
        boolean lava = random.nextInt(6) == 0;
        int meta = flows && random.nextInt(2) == 0 ? random.nextInt(16) : 0;
        return BlockKind.of(lava ? "minecraft:lava" : "minecraft:water", meta, 0.6F, new double[0]);
    }

    static boolean builds(String kind) {
        return kind.equals("pools") || kind.equals("streams") || kind.equals("soaked") || kind.equals("springs");
    }

    static FastWorld build(Random random, int offsetX, int offsetZ, String kind) {
        boolean flows = !kind.equals("pools");
        boolean webs = kind.equals("soaked");
        boolean springs = kind.equals("springs");
        int size = 14;
        int floor = 60;
        FastWorld world = new FastWorld(offsetX - 2, floor - 4, offsetZ - 2, offsetX + size + 2, floor + 12, offsetZ + size + 2);
        int pools = random.nextInt(3);
        for (int x = 0; x < size; x++) {
            for (int z = 0; z < size; z++) {
                world.set(offsetX + x, floor - 2, offsetZ + z, STONE);
                boolean pool = random.nextInt(10) < 2 + 3 * pools;
                world.set(offsetX + x, floor - 1, offsetZ + z, pool ? liquid(random, flows) : springs && random.nextInt(3) > 0 ? SLIME : STONE);
                for (int y = floor; y < floor + 4; y++) {
                    int pick = random.nextInt(40);
                    if (springs && y == floor && random.nextInt(3) == 0) pick = 0;
                    if (springs && y > floor && random.nextInt(12) == 0) {
                        world.set(offsetX + x, y, offsetZ + z, SLIME);
                        continue;
                    }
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

    static void plunge(FastWorld world, Movement189 model, Random random, FastPlayer p) {
        for (int attempt = 0; attempt < 400; attempt++) {
            int x = world.minX() + 3 + random.nextInt(12);
            int y = 60 + random.nextInt(3);
            int z = world.minZ() + 3 + random.nextInt(12);
            BlockKind in = world.at(x, y, z);
            if (in.boxes.length > 0 || !in.has(BlockKind.WATER) && !in.has(BlockKind.LAVA) || !world.at(x, y - 1, z).has(BlockKind.SLIME)) continue;
            int sideX = random.nextInt(3) - 1;
            int sideZ = sideX == 0 ? random.nextInt(2) * 2 - 1 : 0;
            if (world.at(x + sideX, y, z + sideZ).boxes.length == 0 && world.at(x + sideX, y + 1, z + sideZ).boxes.length == 0) continue;
            double fall = 0.15 + 0.8 * random.nextDouble();
            double atX = x + 0.5 + sideX * 0.2 + (sideX == 0 ? 0.3 * (random.nextDouble() - 0.5) : 0.0);
            double atZ = z + 0.5 + sideZ * 0.2 + (sideZ == 0 ? 0.3 * (random.nextDouble() - 0.5) : 0.0);
            double atY = y + fall * random.nextDouble();
            if (!ProofWalks.free(world, atX, atY, atZ)) continue;
            model.setPosition(p, atX, atY, atZ);
            p.onGround = false;
            p.motionX = sideX * 0.1 * random.nextDouble();
            p.motionY = -fall;
            p.motionZ = sideZ * 0.1 * random.nextDouble();
            return;
        }
    }
}
