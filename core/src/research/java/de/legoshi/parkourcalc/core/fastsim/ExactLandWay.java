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

    int ticks() {
        return steps.size();
    }

    void free() {
        rests = new int[2][ticks() + 1];
    }

    static ExactLandWay along(ExactCase c, List<FastPlayer> path) {
        ProofRules rules = c.rules();
        rules.horizon = c.horizon;
        rules.liquids = c.liquids;
        ExactLandWay way = new ExactLandWay();
        FastPlayer start = path.get(0);
        ProofNode at = c.first(rules, false, false);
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

    static ExactLandStep step(ProofNode next) {
        ExactLandStep step = ExactLandSet.step(next.set);
        if (step != null) return step;
        ExactLandStep loose = new ExactLandStep();
        loose.crept = true;
        ExactLandStep.cut(loose.after, 0, -next.set.support(-1, 0, 0), next.set.support(1, 0, 0));
        ExactLandStep.cut(loose.after, 1, -next.set.support(0, -1, 0), next.set.support(0, 1, 0));
        return loose;
    }
}
