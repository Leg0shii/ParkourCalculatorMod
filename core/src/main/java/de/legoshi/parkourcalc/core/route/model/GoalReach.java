package de.legoshi.parkourcalc.core.route.model;

import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.goal.RouteProbe;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

public interface GoalReach {

    double EDGE = 1.0e-6;
    double HEIGHT_SLACK = 0.01;

    boolean reached(FastPlayer p);

    static GoalReach of(RouteGoal goal) {
        AABB r = goal.region();
        double x0 = r.min.x - EDGE;
        double x1 = r.max.x + EDGE;
        double z0 = r.min.z - EDGE;
        double z1 = r.max.z + EDGE;
        double y0 = r.min.y - HEIGHT_SLACK;
        double y1 = r.max.y + HEIGHT_SLACK;
        boolean grounded = goal.needsGround();
        return p -> {
            if (grounded && (!p.onGround || p.posX < x0 || p.posX > x1 || p.posZ < z0 || p.posZ > z1 || p.posY < y0 || p.posY > y1)) {
                return false;
            }
            return goal.reached(probe(p));
        };
    }

    static RouteProbe probe(FastPlayer p) {
        int m = p.medium;
        Medium medium = m == 0 ? Medium.NONE : Medium.fromFlags((m & Movement189.MEDIUM_WEB) != 0, (m & Movement189.MEDIUM_WATER) != 0,
                (m & Movement189.MEDIUM_LAVA) != 0, (m & Movement189.MEDIUM_LADDER) != 0, (m & Movement189.MEDIUM_SOUL_SAND) != 0);
        return new RouteProbe(new Vec3dCore(p.posX, p.posY, p.posZ), new Vec3dCore(p.motionX, p.motionY, p.motionZ),
                p.onGround, p.sprinting, p.sneaking, p.collidedHorizontally, medium, p.yaw);
    }
}
