package de.legoshi.parkourcalc.core.route.model;

import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

public final class GoalArea {

    private GoalArea() {
    }

    public static AABB closed(AABB goal, FastPlayer origin) {
        double x = origin.posX;
        double y = origin.posY;
        double z = origin.posZ;
        return new AABB(new Vec3dCore(low(goal.min.x, goal.max.x, x), low(goal.min.y, goal.max.y, y), low(goal.min.z, goal.max.z, z)),
                new Vec3dCore(high(goal.min.x, goal.max.x, x), high(goal.min.y, goal.max.y, y), high(goal.min.z, goal.max.z, z)));
    }

    private static double low(double from, double to, double here) {
        return open(from) ? open(to) ? here : Math.min(here, to) : from;
    }

    private static double high(double from, double to, double here) {
        return open(to) ? open(from) ? here : Math.max(here, from) : to;
    }

    private static boolean open(double v) {
        return Double.isNaN(v) || Double.isInfinite(v);
    }
}
