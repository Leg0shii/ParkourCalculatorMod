package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

final class ExactLandSneakCheck {

    private ExactLandSneakCheck() {
    }

    public static void main(String[] args) {
        int rounds = Integer.parseInt(args[0]);
        long sneaks = 0;
        long held = 0;
        long exact = 0;
        long unknown = 0;
        long wrong = 0;
        long whole = 0;
        long lost = 0;
        for (int round = 0; round < rounds; round++) {
            Random random = new Random(round);
            FastWorld world = round % 3 == 0 ? ProofWalks.ladderArena(random, 0, 0) : round % 3 == 1 ? ProofWalks.thinArena(random, 0, 0) : ProofWalks.arena(random, 0, 0);
            Movement189 model = new Movement189(world);
            for (int i = 0; i < 12; i++) {
                FastPlayer p = ProofWalks.randomState(world, model, random);
                if (p == null) continue;
                ProofWalks.Driver driver = new ProofWalks.Driver(random);
                List<FastPlayer> path = new ArrayList<FastPlayer>();
                for (int t = 0; t < 40; t++) {
                    path.add(p.copy());
                    int keys = driver.keys(world, p) | (random.nextInt(3) > 0 ? FastMovement.SNEAK : 0);
                    p.yaw = driver.yaw();
                    boolean ground = p.onGround;
                    FastPlayer a = p.copy();
                    model.tick(p, keys);
                    if (!ground || !p.sneaking) continue;
                    final FastPlayer flat = a.copy();
                    Movement189 plain = new Movement189(FLAT);
                    plain.setPosition(flat, 0.5, 61.0, 0.5);
                    flat.yaw = p.yaw;
                    plain.tick(flat, keys);
                    double wx = p.motionX / 0.546;
                    boolean back = Math.abs(p.posX - a.posX - wx) > 1.0e-6 || Math.abs(p.posZ - a.posZ - p.motionZ / 0.546) > 1.0e-6;
                    sneaks++;
                    if (!back) continue;
                    held++;
                    final FastPlayer q = p;
                    ProofRules rules = ExactLandTrace.rules(world, a, p);
                    final double spread = random.nextInt(2) == 0 ? 0.0 : 0.02;
                    ProofSet set = ProofSet.point(a.posX, a.posZ, a.motionX, a.motionZ);
                    if (spread > 0.0) {
                        FastPlayer other = a.copy();
                        set.join(ProofSet.point(a.posX + spread * random.nextDouble(), a.posZ, a.motionX * 0.9, a.motionZ));
                    }
                    final ProofNode from = new ProofNode(0, a.posY, a.motionY, a.onGround, rules.cellX(a), rules.cellZ(a), ProofNode.gait(a), ExactLandSet.of(set), null);
                    final int[] seen = new int[4];
                    final String[] last = {""};
                    rules.step(from, next -> {
                        if (next.set == null || Math.abs(next.y - q.posY) > 1.0e-9 || Math.abs(next.vy - q.motionY) > 1.0e-9 || next.ground != q.onGround || !next.carries(q)) return;
                        if (!next.set.contains(q.posX, q.posZ, q.motionX, q.motionZ, 1.0e-6)) return;
                        if (next.set instanceof ExactLandSet) {
                            seen[3]++;
                            return;
                        }
                        ExactLandStep step = ExactLandWay.step(rules, from, next);
                        if (step.unknown) {
                            seen[1]++;
                            return;
                        }
                        String fault = fault(step, a, q, flat);
                        seen[fault == null ? 0 : 2]++;
                        if (fault != null) last[0] = fault;
                    });
                    if (seen[0] > 0) exact++;
                    else if (seen[1] > 0) unknown++;
                    else if (seen[3] > 0) whole++;
                    else if (seen[2] > 0) {
                        wrong++;
                        if (wrong < 8) System.out.println("FAULT " + round + " " + last[0] + " from " + a.describe() + " to " + q.describe());
                    } else {
                        lost++;
                        if (lost < 4) System.out.println("LOST " + round + " from " + a.describe() + " to " + q.describe());
                    }
                }
            }
        }
        System.out.println("SNEAKS " + sneaks + " held back " + held + " with rows " + exact + " unknown " + unknown + " wrong " + wrong + " as whole step " + whole + " lost " + lost + " sides " + java.util.Arrays.toString(count) + " stops " + stops);
    }

    private static final int[] count = new int[4];
    private static final FastWorld FLAT = flat();
    private static long stops;

    private static FastWorld flat() {
        FastWorld out = new FastWorld(-8, 58, -8, 8, 70, 8);
        for (int x = -8; x <= 8; x++) for (int z = -8; z <= 8; z++) out.set(x, 60, z, ProofWalks.STONE);
        return out;
    }

    private static String fault(ExactLandStep step, FastPlayer a, FastPlayer b, FastPlayer flat) {
        double push = 0.0;
        for (int axis = 0; axis < 2; axis++) {
            double from = axis == 0 ? a.posX : a.posZ;
            double to = axis == 0 ? b.posX : b.posZ;
            double v = axis == 0 ? a.motionX : a.motionZ;
            double after = axis == 0 ? b.motionX : b.motionZ;
            if (Math.abs(v) < step.slow) v = 0.0;
            if (!step.free(axis)) {
                if (Math.abs(to - step.stop[axis]) > 1.0e-6 || after != 0.0) return "stop " + axis + " " + step.stop[axis];
                double wish = from + (axis == 0 ? flat.motionX : flat.motionZ) / 0.546;
                if (wish < step.next[2 * axis] - 1.0e-6 || wish > step.next[2 * axis + 1] + 1.0e-6) return "wall " + axis + " wish " + wish + " stop " + step.stop[axis];
                stops++;
                continue;
            }
            double w = after / step.keep[axis];
            push = Math.hypot(push, w - v);
            double c = to - from;
            if (c < Math.min(0.0, w) - 1.0e-7 || c > Math.max(0.0, w) + 1.0e-7) return "move " + axis + " " + c + " of " + w;
            double back = w - c;
            if (Math.abs(c) > 1.0e-7 && Math.abs(back - 0.05 * Math.rint(back / 0.05)) > 1.0e-7) return "pull " + axis + " " + back + " left " + c;
            int sides = step.backs >> 2 * axis & 3;
            count[sides]++;
            if ((sides & 1) == 0 && back < -1.0e-6 || (sides & 2) == 0 && back > 1.0e-6) return "side " + axis + " " + sides + " " + back;
            if (from + w < step.past[2 * axis] - 1.0e-6 || from + w > step.past[2 * axis + 1] + 1.0e-6) return "line " + axis;
            if (to < step.after[2 * axis] - 1.0e-6 || to > step.after[2 * axis + 1] + 1.0e-6) return "box " + axis;
        }
        double off = 1.0;
        for (double one : step.strengths()) off = Math.min(off, Math.abs(one - push) / Math.max(one, 0.01));
        if (step.free(0) && step.free(1) && off > 2.0e-4) return "strength " + push + " of " + step.push;
        return push > step.push + 1.0e-7 ? "push " + push + " of " + step.push : null;
    }
}
