package de.legoshi.parkourcalc.core.fastsim;

import java.util.Random;

public final class ExactBlocksArena {

    private static final BlockKind WEB = BlockKind.of("minecraft:web", 0, 0.6F, new double[0]);

    private ExactBlocksArena() {
    }

    static void potions(Random random, FastPlayer levels) {
        int kinds = 1 + random.nextInt(7);
        if ((kinds & 1) != 0) levels.speed = 1 + random.nextInt(random.nextInt(4) == 0 ? 15 : 3);
        if ((kinds & 2) != 0) levels.slowness = 1 + random.nextInt(random.nextInt(4) == 0 ? 7 : 3);
        if ((kinds & 4) != 0) levels.jumpBoost = 1 + random.nextInt(random.nextInt(4) == 0 ? 8 : 3);
    }

    static FastWorld webs(Random random, int offsetX, int offsetZ) {
        int pick = random.nextInt(3);
        FastWorld world = pick == 0 ? ProofWalks.arena(random, offsetX, offsetZ) : pick == 1 ? ProofWalks.ladderArena(random, offsetX, offsetZ)
                : ProofWalks.thinArena(random, offsetX, offsetZ);
        for (int x = 0; x < ProofWalks.SIZE; x++) {
            for (int z = 0; z < ProofWalks.SIZE; z++) {
                if (random.nextInt(4) != 0) continue;
                int from = random.nextInt(4) - 1;
                int many = 1 + random.nextInt(3);
                for (int y = from; y < from + many; y++) {
                    if (world.at(offsetX + x, ProofWalks.FLOOR + y, offsetZ + z).has(BlockKind.AIR) || random.nextInt(4) == 0) {
                        world.set(offsetX + x, ProofWalks.FLOOR + y, offsetZ + z, WEB);
                    }
                }
            }
        }
        return world;
    }

    public static void main(String[] args) {
        Random random = new Random(1);
        long ticks = 0;
        long stuck = 0;
        long rising = 0;
        for (int round = 0; round < 200; round++) {
            FastWorld world = webs(random, 0, 0);
            Movement189 model = new Movement189(world);
            for (int i = 0; i < 20; i++) {
                FastPlayer p = ProofWalks.randomState(world, model, random);
                if (p == null) continue;
                ProofWalks.Driver driver = new ProofWalks.Driver(random);
                for (int t = 0; t < 30; t++) {
                    int keys = driver.keys(world, p);
                    p.yaw = driver.yaw();
                    boolean web = p.inWeb;
                    double y = p.posY;
                    model.tick(p, keys);
                    ticks++;
                    if (web) stuck++;
                    if (web && p.posY > y) rising++;
                }
            }
        }
        System.out.println("TICKS " + ticks + " in a web " + stuck + " of them rising " + rising);
    }
}
