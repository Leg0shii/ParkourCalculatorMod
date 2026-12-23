package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

final class ExactLandStrengthCheck {

    private static final double SLOW = 0.005;

    private ExactLandStrengthCheck() {
    }

    private static FastWorld world(int kind, Random random) {
        switch (kind) {
            case 0: return ProofWalks.ladderArena(random, 0, 0);
            case 1: return ProofWalks.bounceArena(random, 0, 0);
            case 2: return ProofWalks.waterArena(random, 0, 0);
            case 3: return ProofWalks.postArena(random, 0, 0);
            default: return ProofWalks.arena(random, 0, 0);
        }
    }

    public static void main(String[] args) {
        int rounds = Integer.parseInt(args[0]);
        int first = Integer.parseInt(args[1]);
        long[][] seen = new long[5][6];
        int told = 0;
        for (int round = first; round < first + rounds; round++) {
            Random random = new Random(round);
            int kind = round % 5;
            FastWorld world = world(kind, random);
            Movement189 model = new Movement189(world);
            for (int i = 0; i < 12; i++) {
                FastPlayer p = ProofWalks.randomState(world, model, random);
                if (p == null) continue;
                ProofWalks.Driver driver = new ProofWalks.Driver(random);
                int sneaks = random.nextInt(4);
                for (int t = 0; t < 40; t++) {
                    int keys = driver.keys(world, p) | (random.nextInt(4) < sneaks ? FastMovement.SNEAK : 0);
                    if (random.nextInt(3) == 0) keys &= ~(FastMovement.A | FastMovement.D);
                    p.yaw = driver.yaw();
                    FastPlayer a = p.copy();
                    model.tick(p, keys);
                    look(world, a, p, seen[kind], told);
                    if (seen[kind][3] > 0 && told < 12) told++;
                }
            }
        }
        String[] names = {"ladders", "slime", "water", "posts", "plain"};
        for (int k = 0; k < 5; k++) System.out.println("PUSHES " + names[k] + " on the list " + seen[k][0] + " of these one sneaking key " + seen[k][4] + " whole sneaking " + seen[k][5] + " unknown " + seen[k][1] + " at a wall or a limit " + seen[k][2] + " not on the list " + seen[k][3]);
    }

    private static void look(FastWorld world, FastPlayer a, FastPlayer q, long[] seen, int told) {
        ProofRules rules = ExactLandTrace.rules(world, a, q);
        ProofNode from = new ProofNode(0, a.posY, a.motionY, a.onGround, rules.cellX(a), rules.cellZ(a), ProofNode.gait(a), ExactLandSet.of(ProofSet.point(a.posX, a.posZ, a.motionX, a.motionZ)), null);
        List<ExactLandStep> steps = new ArrayList<ExactLandStep>();
        rules.step(from, next -> {
            if (next.set == null || Math.abs(next.y - q.posY) > 1.0e-9 || Math.abs(next.vy - q.motionY) > 1.0e-9 || next.ground != q.onGround || !next.carries(q)) return;
            if (next.set.contains(q.posX, q.posZ, q.motionX, q.motionZ, 1.0e-6)) steps.add(ExactLandWay.step(rules, from, next));
        });
        boolean unknown = steps.isEmpty();
        boolean wall = false;
        String fault = "";
        for (ExactLandStep step : steps) {
            unknown |= step.unknown;
            if (step.unknown) continue;
            if (!step.free(0) || !step.free(1) || step.clamp != ExactLandStep.FAR) {
                wall = true;
                continue;
            }
            double x = q.motionX / step.keep[0] - (Math.abs(a.motionX) < SLOW ? 0.0 : a.motionX);
            double z = q.motionZ / step.keep[1] - (Math.abs(a.motionZ) < SLOW ? 0.0 : a.motionZ);
            double size = Math.hypot(x, z);
            double off = 1.0;
            for (double one : step.strengths()) off = Math.min(off, Math.abs(size - one) / Math.max(one, 0.005));
            if (off <= 2.0e-4 && size <= step.push * 1.0001) {
                seen[0]++;
                if (step.pace == ExactLandStep.SNEAKS) seen[5]++;
                if (step.pace == ExactLandStep.SNEAKS && Math.abs(size - step.push * Math.sqrt(0.5)) < 1.0e-5) seen[4]++;
                return;
            }
            fault += " " + size + " of " + step.push + " crept " + step.crept + " pace " + step.pace;
        }
        if (unknown) seen[1]++;
        else if (wall) seen[2]++;
        else {
            seen[3]++;
            if (told < 12) System.out.println("FAULT" + fault + " from " + a.describe() + " to " + q.describe());
        }
    }
}
