package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.DoubleSupplier;

public final class RouteBound {

    private static final int SIDE = 7;
    private static final double FASTEST = 0.5;
    private static final double RISING = 0.35;
    private static final double MOST_PER_TICK = 1.0;

    static int leastByWater(FastWorld world, FastPlayer origin, AABB goal) {
        AABB area = PlanArea.closed(goal, origin);
        int[] low = {edge(origin.posX, area.min.x, -1), edge(origin.posY, area.min.y, -1), edge(origin.posZ, area.min.z, -1)};
        int[] high = {edge(origin.posX, area.max.x, 1), edge(origin.posY, area.max.y, 1), edge(origin.posZ, area.max.z, 1)};
        return leastByWater(world, low, high, origin, goal);
    }

    private static int leastByWater(FastWorld world, int[] low, int[] high, FastPlayer origin, AABB goal) {
        double least = Integer.MAX_VALUE;
        double fastest = new PlanEffects(origin).fastest(FASTEST);
        for (int y = Math.max(low[1], world.minY()); y <= Math.min(high[1], world.maxY()); y++) {
            for (int z = Math.max(low[2], world.minZ()); z <= Math.min(high[2], world.maxZ()); z++) {
                for (int x = Math.max(low[0], world.minX()); x <= Math.min(high[0], world.maxX()); x++) {
                    if ((world.at(x, y, z).flags & BlockKind.WATER) != 0) {
                        double to = Far.of(gap(origin.posX, origin.posX, x), gap(origin.posZ, origin.posZ, z)) / fastest;
                        double on = Far.of(gap(goal.min.x, goal.max.x, x), gap(goal.min.z, goal.max.z, z)) / fastest;
                        least = Math.min(least, Math.max(to, falling(origin.posY - y - 1.0)) + Math.max(on, (goal.min.y - y - 1.0) / RISING));
                    }
                }
            }
        }
        return (int) least;
    }

    static boolean outOfReach(FastPlayer origin, AABB goal, int ticks) {
        double x = Math.max(0.0, Math.max(goal.min.x - origin.posX, origin.posX - goal.max.x));
        double z = Math.max(0.0, Math.max(goal.min.z - origin.posZ, origin.posZ - goal.max.z));
        return Math.max(Far.of(x, z), goal.min.y - origin.posY) > ticks * MOST_PER_TICK;
    }

    private static double gap(double from, double to, int block) {
        return Math.max(0.0, Math.max(block - to, from - block - 1.0));
    }

    private static int falling(double height) {
        int ticks = 0;
        double motion = 0.0;
        for (double left = height; left > 0.0 && ticks < 200; ticks++) {
            motion = (motion - 0.08) * 0.98;
            left += motion;
        }
        return ticks;
    }

    private static int edge(double at, double goal, int way) {
        double far = Double.isNaN(goal) || Double.isInfinite(goal) || (goal - at) * way < 0.0 ? at : goal;
        return WindowScene.floor(far) + way * SIDE;
    }
}
