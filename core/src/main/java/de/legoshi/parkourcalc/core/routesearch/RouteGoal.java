package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.sim.AABB;

public interface RouteGoal {

    boolean reached(RouteProbe probe);

    AABB region();
}
