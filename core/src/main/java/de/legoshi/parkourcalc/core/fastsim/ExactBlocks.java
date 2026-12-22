package de.legoshi.parkourcalc.core.fastsim;

import java.util.Arrays;
import java.util.TreeSet;

final class ExactBlocks {

    static final double WEB_FALL = 0.05000000074505806D;
    static final double WEB_WALK = 0.25D;
    private static final double HALF = ProofRuleLines.HALF;
    private static final double INSET = ProofRuleLines.INSET;
    private static final double PAD = 1.0e-13;

    private ExactBlocks() {
    }

    static ProofSet slowed(ProofSet moved) {
        if (moved instanceof ExactLandSet) return ((ExactLandSet) moved).slowed(slowed(ExactLandSet.inner(moved)));
        ProofSet set = moved;
        if (set instanceof ProofBox) {
            double x0 = -set.support(-1, 0, 0);
            double x1 = set.support(1, 0, 0);
            double z0 = -set.support(0, -1, 0);
            double z1 = set.support(0, 1, 0);
            double vx0 = -set.supportSpeed(-1, 0);
            double vx1 = set.supportSpeed(1, 0);
            double vz0 = -set.supportSpeed(0, -1);
            double vz1 = set.supportSpeed(0, 1);
            return ProofBox.hull(new double[] {x0, z0, x1, z0, x1, z1, x0, z1}, new double[] {vx0, vz0, vx1, vz0, vx1, vz1, vx0, vz1}, WEB_WALK);
        }
        ExactSetShape shape = set.shape;
        double[] bound = new double[shape.angles * shape.width];
        double size = Math.abs(set.support(1, 0, 0)) + Math.abs(set.support(0, 1, 0));
        double pad = PAD * (1.0 + size);
        for (int p = 0; p < shape.angles; p++) {
            int row = p * shape.width;
            for (int k = 0; k < shape.count; k++) bound[row + k] = set.at(p, WEB_WALK * shape.leads[k]) + pad;
            bound[row + shape.speed] = WEB_WALK * set.supportSpeed(shape.px[p], shape.pz[p]) + PAD;
        }
        ProofSet out = new ProofSet(shape, bound);
        return set.isPaired() ? out.paired() : out;
    }

    static double[] withWeb(double[] moves) {
        double[] out = Arrays.copyOf(moves, moves.length * 2);
        for (int i = 0; i < moves.length; i++) out[moves.length + i] = moves[i] * WEB_FALL;
        return out;
    }

    static boolean webNear(FastWorld world, double x0, double x1, double z0, double z1, double feet, double head) {
        return (world.near(floor(x0 - HALF), floor(feet), floor(z0 - HALF), floor(x1 + HALF), floor(head), floor(z1 + HALF)) & BlockKind.WEB) != 0;
    }

    static boolean sticks(FastWorld world, double x, double z, double feet, double head) {
        for (int bx = floor(x - HALF + INSET); bx <= floor(x + HALF - INSET); bx++) {
            for (int bz = floor(z - HALF + INSET); bz <= floor(z + HALF - INSET); bz++) {
                for (int y = floor(feet + INSET); y <= floor(head - INSET); y++) if (world.at(bx, y, bz).has(BlockKind.WEB)) return true;
            }
        }
        return false;
    }

    static double[] strips(double low, double high) {
        if (Double.isInfinite(low) || Double.isInfinite(high)) return new double[] {low, high};
        TreeSet<Double> cuts = new TreeSet<Double>();
        for (int face = floor(low - 1.0); face <= floor(high + 1.0); face++) {
            double enter = face - HALF + INSET;
            double leave = face + HALF - INSET;
            if (enter > low && enter < high) cuts.add(enter);
            if (leave > low && leave < high) cuts.add(leave);
        }
        cuts.add(low);
        cuts.add(high);
        double[] out = new double[cuts.size()];
        int n = 0;
        for (double cut : cuts) out[n++] = cut;
        return out;
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }
}
