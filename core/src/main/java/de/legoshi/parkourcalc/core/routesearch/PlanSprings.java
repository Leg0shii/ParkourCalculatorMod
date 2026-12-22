package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

final class PlanSprings {

    private static final boolean DEEP = !"false".equals(System.getProperty("pkc.plan.deepSlime"));
    private static final int MOST = 24;
    private static final double LEAP = 1.25;
    private static final double GRAVITY = 0.08;
    private static final double DRAG = 0.98;

    private PlanSprings() {
    }

    static int deepest(FastWorld world, int[] low, int[] high, double back, double from) {
        for (int y = low[1] - MOST; DEEP && y < low[1]; y++) {
            if (y + 1.0 + rise(from + LEAP - y - 1.0) >= back && springs(world, low, high, y)) {
                return y;
            }
        }
        return low[1];
    }

    static double rise(double drop) {
        double motion = 0.0;
        for (double left = drop; left > 0.0; left -= motion) {
            motion = (motion + GRAVITY) * DRAG;
        }
        double out = 0.0;
        for (double up = (motion - GRAVITY) * DRAG; up > 0.0; up = (up - GRAVITY) * DRAG) {
            out += up;
        }
        return out;
    }

    private static boolean springs(FastWorld world, int[] low, int[] high, int y) {
        for (int x = low[0]; x <= high[0]; x++) {
            for (int z = low[2]; z <= high[2]; z++) {
                if (world.at(x, y, z).has(BlockKind.SLIME)) {
                    return true;
                }
            }
        }
        return false;
    }
}
