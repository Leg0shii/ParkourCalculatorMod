package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class ExactLandWay {

    static final int OPEN = 0;
    static final int RESTS = 1;
    static final int RISES = 2;
    static final int FALLS = 3;

    private static final double STILL = 1.0e-6;
    private static final double PULL = 0.05;

    final List<ProofNode> nodes = new ArrayList<ProofNode>();
    final List<ExactLandStep> steps = new ArrayList<ExactLandStep>();
    int[][] rests;
    int[][] slides;
    double[][] back;
    boolean[][] still;
    double[] least;
    double[] most;
    double[] angle;
    int[] modes;
    double[][] spots;
    double[][] held;
    int reached;

    int ticks() {
        return steps.size();
    }

    void free() {
        rests = new int[2][ticks() + 1];
        slides = new int[2][ticks()];
        back = new double[2][ticks()];
        still = new boolean[2][ticks()];
        least = new double[ticks()];
        most = new double[ticks()];
        angle = new double[ticks()];
        Arrays.fill(most, Double.POSITIVE_INFINITY);
    }

    void strength(int t, double from, double to, double towards) {
        least[t] = from;
        most[t] = to;
        angle[t] = towards;
    }

    void hold(int t, int axis, double move, double wanted) {
        still[axis][t] = Math.abs(move) < STILL;
        back[axis][t] = still[axis][t] ? 0.0 : PULL * Math.rint((wanted - move) / PULL);
    }

    double limit(int t) {
        return steps.get(t).clamp;
    }

    FastWorld world(ProofRules rules, int tick) {
        return modes == null ? rules.worldAt(tick) : rules.modes.at(modes[tick], tick);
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
        out.backs = n.backs;
        out.past = n.past;
        return out;
    }

    static boolean plain(ProofRules rules, ProofNode from, ProofNode next) {
        return plain(rules, from, next, false, Math.min(from.y, next.y), Math.max(from.y, next.y));
    }

    static boolean plain(ProofRules rules, ProofNode from, ProofNode next, boolean webs, double bottom, double top) {
        double[] low = new double[2];
        double[] high = new double[2];
        for (int axis = 0; axis < 2; axis++) {
            low[axis] = -Math.max(from.set.support(axis - 1, -axis, 0.0), next.set.support(axis - 1, -axis, 0.0)) - 0.31;
            high[axis] = Math.max(from.set.support(1 - axis, axis, 0.0), next.set.support(1 - axis, axis, 0.0)) + 0.31;
        }
        FastWorld world = rules.worldAt(from.tick);
        for (int x = ProofRules.floor(low[0]); x <= ProofRules.floor(high[0]); x++) {
            for (int z = ProofRules.floor(low[1]); z <= ProofRules.floor(high[1]); z++) {
                for (int y = ProofRules.floor(bottom) - 1; y <= ProofRules.floor(top + 1.9); y++) {
                    BlockKind kind = world.at(x, y, z);
                    if (kind.has(BlockKind.SOUL_SAND) || !webs && kind.has(BlockKind.WEB) || kind.has(BlockKind.WATER) || kind.has(BlockKind.LAVA)) return false;
                }
            }
        }
        return true;
    }

    static ExactLandStep step(ProofRules rules, ProofNode from, ProofNode next) {
        if (from.set instanceof ExactLandSet && !(next.set instanceof ExactLandSet) && plain(rules, from, next)) {
            ExactLandStep out = ((ExactLandSet) from.set).sneaked(next.set);
            if (out != null) {
                out.backs = next.backs;
                if (next.past != null) System.arraycopy(next.past, 0, out.past, 0, 4);
                for (int axis = 0; axis < 2; axis++) if (!out.free(axis)) ExactLandStep.cut(out.next, axis, out.past[2 * axis], out.past[2 * axis + 1]);
                return out;
            }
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
