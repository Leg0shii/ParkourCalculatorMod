package de.legoshi.parkourcalc.core.fastsim;

import java.util.Locale;

final class ExactRivalPlace implements java.io.Serializable {

    private static final long serialVersionUID = 1L;
    private static final double SAME = 1.0e-9;

    final int tick;
    final double low;
    final double high;
    final double vy;
    final boolean ground;
    final int flags;
    final boolean either;
    final boolean goal;
    final double[] tile;

    ExactRivalPlace(ProofNode node, double low, double high, ProofTiles.Tile tile, boolean goal) {
        tick = node.tick;
        this.low = low;
        this.high = high;
        vy = node.vy;
        ground = node.ground;
        flags = flags(node);
        either = !node.ground && ProofRuleStep.strolled(node.gait);
        this.goal = goal;
        this.tile = new double[] {tile.x0, tile.x1, tile.z0, tile.z1};
    }

    static int flags(ProofNode node) {
        int own = node.gait & (ProofNode.FLAGS | ~ExactWorldsModes.GAIT);
        return node.ground || ProofRuleStep.strolled(node.gait) ? own & ~ProofNode.SLOW : own;
    }

    static boolean takes(ProofNode made, int flags, boolean either) {
        return ((flags(made) ^ flags) & (either ? ~ProofNode.SLOW : ~0)) == 0;
    }

    boolean meets(ProofTiles.Tile t) {
        return over(t.x0, t.x1, tile[0], tile[1]) && over(t.z0, t.z1, tile[2], tile[3]);
    }

    private static boolean over(double a0, double a1, double b0, double b1) {
        double wide = Math.min(a1, b1) - Math.max(a0, b0);
        return wide > SAME || wide > -SAME && Math.min(a1 - a0, b1 - b0) < SAME;
    }

    String key(int level) {
        if (level > 2) return (ground ? "g" : "a") + flags;
        String at = (ground ? "g" : "a") + flags + " " + tile[0] + " " + tile[1] + " " + tile[2] + " " + tile[3];
        return level == 2 ? at : level == 1 ? vy + at : low + " " + high + " " + vy + at;
    }

    @Override
    public String toString() {
        return String.format(Locale.ROOT, "%s%d y %.4f..%.4f vy %+.4f %s%d tile x %.3f..%.3f z %.3f..%.3f", goal ? "GOAL " : "", tick, low, high, vy, ground ? "g" : "a", flags, tile[0], tile[1], tile[2], tile[3]);
    }
}
