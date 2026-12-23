package de.legoshi.parkourcalc.core.fastsim;

import java.util.List;
import java.util.Locale;
import java.util.Random;

final class ExactAttackEdges {

    private static final double TOLERANCE = 2.0e-7;
    private static final double SPEED = 1.0e-9;

    private ExactAttackEdges() {
    }

    static String wrong(ExactCase c, List<FastPlayer> path, Random random, long[] seen) {
        ProofRules rules = c.rules();
        rules.horizon = c.horizon;
        rules.liquids = c.liquids;
        for (int t = 0; t + 1 < path.size(); t++) {
            FastPlayer q = path.get(t);
            FastPlayer after = path.get(t + 1);
            for (int size = 0; size < 3; size++) {
                ProofSet set = ProofSet.point(q.posX, q.posZ, q.motionX, q.motionZ);
                double place = size == 0 ? 0.0 : size == 1 ? 0.01 : 0.3;
                double speed = size == 0 ? 0.0 : size == 1 ? 0.004 : 0.1;
                for (int i = 0; i < 6 * size; i++) {
                    set.join(ProofSet.point(q.posX + place * (random.nextDouble() * 2 - 1), q.posZ + place * (random.nextDouble() * 2 - 1),
                            q.motionX + speed * (random.nextDouble() * 2 - 1), q.motionZ + speed * (random.nextDouble() * 2 - 1)));
                }
                ProofNode node = new ProofNode(t, q.posY, q.motionY, q.onGround, rules.cellX(q), rules.cellZ(q), ProofNode.gait(q), ExactLandSet.of(set), null);
                rules.unsupported = false;
                String[] best = {"no child holds the state"};
                int[] rank = {0};
                rules.step(node, next -> {
                    if (rank[0] < 0 || Math.abs(next.y - after.posY) > 1.0e-9 || Math.abs(next.vy - after.motionY) > 1.0e-9 || next.ground != after.onGround || !ExactGaitMatch.matches(next.gait, after)) return;
                    if (!next.set.contains(after.posX, after.posZ, after.motionX, after.motionZ, TOLERANCE)) return;
                    ExactLandStep step = ExactLandSet.step(next.set);
                    if (step == null) {
                        seen[1]++;
                        rank[0] = -1;
                        return;
                    }
                    String broken = broken(step, q, after);
                    if (broken == null) {
                        seen[0]++;
                        rank[0] = -1;
                    } else if (rank[0] == 0) {
                        rank[0] = 1;
                        best[0] = broken;
                    }
                });
                if (rules.unsupported) continue;
                if (rank[0] >= 0) return "EDGE ROWS LOSE A TICK " + (rank[0] == 0 ? "" : best[0].split("=")[0].trim()) + ": tick " + t + " size " + size + " " + best[0] + " from " + q.describe() + " to " + after.describe();
            }
        }
        return null;
    }

    private static String broken(ExactLandStep s, FastPlayer q, FastPlayer after) {
        double[] p = {q.posX, q.posZ};
        double[] v = {q.motionX, q.motionZ};
        double[] to = {after.posX, after.posZ};
        double[] fast = {after.motionX, after.motionZ};
        double[] left = new double[2];
        for (int axis = 0; axis < 2; axis++) {
            String name = axis == 0 ? "x" : "z";
            if (outside(s.place, axis, p[axis], p[axis])) return name + " place = " + p[axis];
            if (outside(s.after, axis, to[axis], to[axis])) return name + " after = " + to[axis];
            double rest = Math.abs(v[axis]) < s.slow ? 0.0 : v[axis];
            if (s.free(axis)) {
                double w = to[axis] - p[axis];
                if (Math.abs(fast[axis] - s.keep[axis] * w) > 1.0e-7) return name + " keep = " + s.keep[axis] + " move " + w + " speed " + fast[axis];
                if (outside(s.next, axis, to[axis], to[axis])) return name + " next = " + to[axis];
                if (Math.abs(w) > s.clamp + 1.0e-7) return name + " clamp = " + w;
                if (Math.abs(w) < s.clamp - 1.0e-6) left[axis] = Math.abs(w - rest);
            } else {
                if (Math.abs(to[axis] - s.stop[axis]) > 1.0e-7) return name + " stop = " + s.stop[axis] + " place " + to[axis];
                if (fast[axis] != 0.0) return name + " stop speed = " + fast[axis];
                double low = p[axis] + Math.max(-s.clamp, rest - s.push);
                double high = p[axis] + Math.min(s.clamp, rest + s.push);
                if (outside(s.next, axis, low, high)) return name + " stop next = " + low + " " + high;
            }
        }
        double size = Math.sqrt(left[0] * left[0] + left[1] * left[1]);
        if (size > s.push + 1.0e-7) return String.format(Locale.ROOT, "push = %.9f over %.9f", size, s.push);
        return null;
    }

    private static boolean outside(double[] rows, int axis, double low, double high) {
        return high < rows[2 * axis] - TOLERANCE - SPEED || low > rows[2 * axis + 1] + TOLERANCE + SPEED;
    }
}
