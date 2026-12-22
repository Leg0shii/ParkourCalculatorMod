package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.sim.AABB;

public final class PlanWhole {

    private static final double WIDE = 1.0e6;

    private PlanWhole() {
    }

    static double[] rect(RouteGoal goal, FastPlayer origin) {
        AABB r = goal.region();
        return new double[]{finite(r.min.x, origin.posX - WIDE), finite(r.max.x, origin.posX + WIDE), finite(r.min.z, origin.posZ - WIDE), finite(r.max.z, origin.posZ + WIDE)};
    }

    private static double finite(double v, double other) {
        return Double.isNaN(v) || Double.isInfinite(v) ? other : v;
    }
}
