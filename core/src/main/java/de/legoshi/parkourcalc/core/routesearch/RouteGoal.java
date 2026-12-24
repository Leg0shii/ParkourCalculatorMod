package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.sim.AABB;

public interface RouteGoal {

    boolean reached(RouteProbe probe);

    default boolean needsGround() {
        return false;
    }

    default boolean mayReach(double x, double y, double z, boolean wall, Medium medium) {
        return true;
    }

    AABB region();
}
