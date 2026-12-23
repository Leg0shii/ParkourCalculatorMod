package de.legoshi.parkourcalc.core.fastsim;

import java.util.Arrays;
import java.util.Random;

final class ExactAttackSlip {

    private static final double FALL = -0.0784000015258789D;
    private static final int LONGEST = 26;

    private ExactAttackSlip() {
    }

    private static BlockKind low(Random random) {
        double[] tops = {0.4375, 0.5, 0.5, 0.5625};
        return BlockKind.of("minecraft:low", 0, 0.6F, new double[] {0.0, 0.0, 0.0, 1.0, tops[random.nextInt(tops.length)], 1.0});
    }

    static ExactAttackWitness next(Random random) {
        int floor = ProofWalks.FLOOR;
        int ox = 4800;
        int oz = 8450;
        FastWorld world = new FastWorld(ox - 6, floor - 14, oz - 6, ox + 12, floor + 8, oz + 12);
        world.set(ox, floor - 1, oz, ProofWalks.STONE);
        world.set(ox + 1, floor, oz, low(random));
        Movement189 model = new Movement189(world);
        FastPlayer p = new FastPlayer();
        for (int attempt = 0; attempt < 4000; attempt++) {
            model.reset(p, ox + 0.2 + 0.5 * random.nextDouble(), floor, oz + 0.7 + 0.59 * random.nextDouble(), 0.28 * random.nextDouble(), FALL, 0.28 * random.nextDouble(), 0.0F);
            if (!p.onGround) continue;
            p.sprinting = true;
            FastPlayer start = p.copy();
            int[] keys = new int[LONGEST];
            float[] yaws = new float[LONGEST];
            float ahead = -90.0F * random.nextFloat();
            for (int t = 0; t < LONGEST; t++) {
                keys[t] = FastMovement.W | FastMovement.SPRINT | (t == 0 ? FastMovement.JUMP : 0);
                yaws[t] = t == 0 || random.nextInt(3) != 0 ? ahead : ahead + (float) (20.0 * random.nextGaussian());
            }
            p.yaw = yaws[0];
            model.tick(p, keys[0]);
            if (p.posY != start.posY || p.onGround || Math.abs(p.motionY - FALL) > 1.0e-9 || p.posZ < oz + 1.3) continue;
            ExactAttackWitness made = drop(world, start, keys, yaws, floor - 2 - random.nextInt(9), random);
            if (made != null) return made;
        }
        return null;
    }

    private static ExactAttackWitness drop(FastWorld world, FastPlayer start, int[] keys, float[] yaws, int top, Random random) {
        Movement189 model = new Movement189(world);
        FastPlayer p = start.copy();
        FastPlayer before = p.copy();
        int n = 0;
        while (n < keys.length && p.posY > top) {
            before.copyFrom(p);
            p.yaw = yaws[n];
            model.tick(p, keys[n++]);
        }
        if (p.posY > top || n < 3) return null;
        int x = ProofWalks.floor(random.nextBoolean() ? before.maxX : before.posX);
        int z = ProofWalks.floor(before.maxZ);
        if (x < world.minX() + 1 || x > world.maxX() - 1 || z > world.maxZ() - 1) return null;
        FastWorld full = world.copy();
        full.set(x, top - 1, z, ProofWalks.STONE);
        ExactAttackWitness w = new ExactAttackWitness();
        w.label = "slips";
        w.times = new FastWorld[] {full};
        w.start = start;
        w.keys = Arrays.copyOf(keys, n);
        w.yaws = Arrays.copyOf(yaws, n);
        w.y = top;
        w.minX = x - 0.3;
        w.maxX = x + 1.3;
        w.minZ = z - 0.3;
        w.maxZ = z + 1.3;
        FastPlayer end = w.path().get(n);
        w.maxX = Math.max(w.maxX, end.posX);
        w.maxZ = Math.max(w.maxZ, end.posZ);
        return w.lands() ? w : null;
    }
}
