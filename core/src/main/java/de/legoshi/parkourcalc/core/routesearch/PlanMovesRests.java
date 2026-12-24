package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class PlanMovesRests {

    private static final boolean ON = !"false".equals(System.getProperty("pkc.plan.rests"));
    private static final double FIRST_REACH = 0.8;
    private static final double AIR_REACH = 0.4;

    final double height;
    final double motion;
    final double reach;
    final List<double[]> rects;

    private PlanMovesRests(double height, double motion, double reach, double... rect) {
        this.height = height;
        this.motion = motion;
        this.reach = reach;
        this.rects = Collections.singletonList(rect);
    }

    static List<PlanMovesRests> falls(FastWorld world, FastPlayer origin) {
        List<PlanMovesRests> out = new ArrayList<PlanMovesRests>();
        if (!ON || origin.onGround || origin.inWater) {
            return out;
        }
        if (!WindowScene.holds(origin)) {
            double far = Far.of(origin.motionX, origin.motionZ) + PlanReach.AIR_PUSH;
            out.add(new PlanMovesRests(origin.posY, origin.motionY, far, origin.posX, origin.posX, origin.posZ, origin.posZ));
            return out;
        }
        int x = WindowScene.floor(origin.posX);
        int z = WindowScene.floor(origin.posZ);
        for (double y = origin.posY; world.at(x, WindowScene.floor(y), z).has(BlockKind.LADDER); y += PlanReach.CLIMB) {
            out.add(new PlanMovesRests(y, PlanReach.CLIMB, FIRST_REACH, x, x + 1.0, z, z + 1.0));
        }
        return out;
    }

    void steps(double lowest, Step step) {
        double y = height;
        double far = reach;
        for (double vy = motion; vy > 0.0 || y >= lowest; vy = PlanReach.falling(vy)) {
            vy = PlanReach.settled(vy);
            if (vy < 0.0) {
                step.at(rects, far, y, y + vy);
            }
            y += vy;
            far += AIR_REACH;
        }
    }

    interface Step {
        void at(List<double[]> rects, double reach, double y, double nextY);
    }
}
