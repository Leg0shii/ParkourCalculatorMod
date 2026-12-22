package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.List;

final class ExactLandWay {

    static final int OPEN = 0;
    static final int RESTS = 1;
    static final int RISES = 2;
    static final int FALLS = 3;

    final List<ProofNode> nodes = new ArrayList<ProofNode>();
    final List<ExactLandStep> steps = new ArrayList<ExactLandStep>();
    int[][] rests;
    int[][] slides;

    int ticks() {
        return steps.size();
    }

    void free() {
        rests = new int[2][ticks() + 1];
        slides = new int[2][ticks()];
    }

    static ProofRules rules(FastWorld world, FastPlayer a, FastPlayer b) {
        double[] region = new double[6];
        double[] from = {a.posX, a.posY, a.posZ};
        double[] to = {b.posX, b.posY, b.posZ};
        for (int i = 0; i < 3; i++) {
            region[i] = Math.min(from[i], to[i]) - 4.0;
            region[i + 3] = Math.max(from[i], to[i]) + 4.0;
        }
        return new ProofRules(null, world, region, a);
    }

    static ProofRules rules(RouteBenchSuite.Problem p, List<FastPlayer> path) {
        double[] region = {1.0e9, 1.0e9, 1.0e9, -1.0e9, -1.0e9, -1.0e9};
        for (FastPlayer q : path) {
            double[] at = {q.posX, q.posY, q.posZ};
            for (int i = 0; i < 3; i++) {
                region[i] = Math.min(region[i], at[i] - 4.0);
                region[i + 3] = Math.max(region[i + 3], at[i] + 4.0);
            }
        }
        return new ProofRules(p.timeline, p.world, region, path.get(0));
    }

    static ExactLandWay along(ProofRules rules, List<FastPlayer> path) {
        ExactLandWay way = new ExactLandWay();
        FastPlayer start = path.get(0);
        ProofNode at = new ProofNode(0, start.posY, start.motionY, start.onGround, rules.cellX(start), rules.cellZ(start), ProofNode.gait(start),
                ProofSet.point(start.posX, start.posZ, start.motionX, start.motionZ), null);
        way.nodes.add(at);
        for (int t = 1; t < path.size(); t++) {
            FastPlayer q = path.get(t);
            ProofNode[] best = new ProofNode[1];
            int[] score = {Integer.MAX_VALUE};
            int[] seen = new int[2];
            ProofNode from = wrapped(at);
            rules.step(from, next -> {
                if (next.y != q.posY || next.vy != q.motionY || next.ground != q.onGround || !next.carries(q)) return;
                seen[0]++;
                if (!next.set.contains(q.posX, q.posZ, q.motionX, q.motionZ, 1.0e-6) || !rules.inTile(next, q)) return;
                seen[1]++;
                ExactLandStep step = ExactLandSet.step(next.set);
                int wrong = step == null ? 8 : 0;
                if (step != null) {
                    if (step.free(0) == (q.motionX == 0.0)) wrong += 4;
                    if (step.free(1) == (q.motionZ == 0.0)) wrong += 4;
                    if (best[0] != null && ExactLandSet.step(best[0].set) != null && step.push < ExactLandSet.step(best[0].set).push) wrong++;
                }
                if (wrong >= score[0]) return;
                score[0] = wrong;
                best[0] = next;
            });
            if (best[0] == null) {
                System.out.println("WAY LOST at " + t + " same level " + seen[0] + " holding " + seen[1] + " " + q.describe());
                return null;
            }
            way.steps.add(step(best[0]));
            at = unwrapped(best[0]);
            way.nodes.add(at);
        }
        way.free();
        for (int t = 0; t < path.size(); t++) {
            FastPlayer q = path.get(t);
            if (q.motionX != 0.0 && Math.abs(q.motionX) < 0.005) way.rests[0][t] = RESTS;
            if (q.motionZ != 0.0 && Math.abs(q.motionZ) < 0.005) way.rests[1][t] = RESTS;
        }
        for (int t = 0; t < way.ticks(); t++) {
            ExactLandStep step = way.steps.get(t);
            if (step.clamp == ExactLandStep.FAR) continue;
            FastPlayer p = path.get(t);
            FastPlayer q = path.get(t + 1);
            for (int axis = 0; axis < 2; axis++) {
                double moved = axis == 0 ? q.posX - p.posX : q.posZ - p.posZ;
                double speed = axis == 0 ? p.motionX : p.motionZ;
                if (Math.abs(Math.abs(moved) - step.clamp) < 1.0e-9 || Math.abs(speed) > step.clamp + step.push) way.slides[axis][t] = speed > 0.0 ? 1 : -1;
            }
        }
        return way;
    }

    static ProofNode wrapped(ProofNode n) {
        return with(n, ExactLandSet.of(n.set));
    }

    static ProofNode unwrapped(ProofNode n) {
        return with(n, ExactLandSet.inner(n.set));
    }

    private static ProofNode with(ProofNode n, ProofSet set) {
        ProofNode out = new ProofNode(n.tick, n.y, n.vy, n.ground, n.cellX, n.cellZ, n.gait, set, n.tile);
        out.low = n.low;
        out.high = n.high;
        return out;
    }

    private static boolean plain(ProofRules rules, ProofNode from, ProofNode next) {
        double[] low = new double[2];
        double[] high = new double[2];
        for (int axis = 0; axis < 2; axis++) {
            low[axis] = -Math.max(from.set.support(axis - 1, -axis, 0.0), next.set.support(axis - 1, -axis, 0.0)) - 0.31;
            high[axis] = Math.max(from.set.support(1 - axis, axis, 0.0), next.set.support(1 - axis, axis, 0.0)) + 0.31;
        }
        FastWorld world = rules.worldAt(from.tick);
        for (int x = ProofRules.floor(low[0]); x <= ProofRules.floor(high[0]); x++) {
            for (int z = ProofRules.floor(low[1]); z <= ProofRules.floor(high[1]); z++) {
                for (int y = ProofRules.floor(Math.min(from.y, next.y)) - 1; y <= ProofRules.floor(Math.max(from.y, next.y) + 1.9); y++) {
                    BlockKind kind = world.at(x, y, z);
                    if (kind.has(BlockKind.SOUL_SAND) || kind.has(BlockKind.WEB) || kind.has(BlockKind.WATER) || kind.has(BlockKind.LAVA)) return false;
                }
            }
        }
        return true;
    }

    static ExactLandStep step(ProofRules rules, ProofNode from, ProofNode next) {
        if (from.set instanceof ExactLandSet && !(next.set instanceof ExactLandSet) && plain(rules, from, next)) {
            ExactLandStep out = ((ExactLandSet) from.set).sneaked(next.set);
            if (out != null) return out;
        }
        return step(next);
    }

    static ExactLandStep step(ProofNode next) {
        ExactLandStep step = ExactLandSet.step(next.set);
        if (step != null) return step;
        ExactLandStep loose = new ExactLandStep();
        loose.crept = true;
        loose.unknown = true;
        ExactLandStep.cut(loose.after, 0, -next.set.support(-1, 0, 0), next.set.support(1, 0, 0));
        ExactLandStep.cut(loose.after, 1, -next.set.support(0, -1, 0), next.set.support(0, 1, 0));
        return loose;
    }
}
