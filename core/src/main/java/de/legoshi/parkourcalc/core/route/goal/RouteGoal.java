package de.legoshi.parkourcalc.core.route.goal;

import de.legoshi.parkourcalc.core.sim.AABB;

public interface RouteGoal {

    boolean reached(RouteProbe probe);

    default boolean needsGround() {
        return false;
    }

    AABB region();
}
