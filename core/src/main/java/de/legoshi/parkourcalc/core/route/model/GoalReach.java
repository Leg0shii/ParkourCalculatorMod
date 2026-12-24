package de.legoshi.parkourcalc.core.route.model;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.sim.AABB;

public interface GoalReach {

    double EDGE = 1.0e-6;
    double HEIGHT_SLACK = 0.01;

    boolean reached(FastPlayer p);

    static GoalReach of(final RouteGoal goal) {
        AABB r = goal.region();
        final double x0 = r.min.x - EDGE;
        final double x1 = r.max.x + EDGE;
        final double z0 = r.min.z - EDGE;
        final double z1 = r.max.z + EDGE;
        final double y0 = r.min.y - HEIGHT_SLACK;
        final double y1 = r.max.y + HEIGHT_SLACK;
        final boolean grounded = goal.needsGround();
        return new GoalReach() {
            @Override
            public boolean reached(FastPlayer p) {
                if (grounded && (!p.onGround || p.posX < x0 || p.posX > x1 || p.posZ < z0 || p.posZ > z1 || p.posY < y0
                        || p.posY > y1)) {
                    return false;
                }
                return goal.reached(GoalProbes.of(p));
            }
        };
    }
}
