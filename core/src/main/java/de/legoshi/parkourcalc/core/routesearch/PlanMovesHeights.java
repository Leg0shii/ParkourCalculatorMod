package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;

final class PlanMovesHeights {

    private static final double SLOW_FALL = 1.2;
    private static final double JUMP_ROOM = 1.3;
    private static final double FASTEST_FALL = 4.0;

    static final double STEP_FROM_EDGE = PlanReach.STEP;

    static final double HELD = -PlanReach.falling(0.0);

    private PlanMovesHeights() {
    }

    static double highest(PlanSurface[] surfaces) {
        return Arrays.stream(surfaces).mapToDouble(s -> s.height).max().orElse(0.0);
    }

    static double lift(double highest, double floor) {
        double fallen = 0.0;
        double motion = 0.0;
        while (fallen < highest + JUMP_ROOM - floor && motion > -FASTEST_FALL) {
            motion = PlanReach.falling(motion);
            fallen -= motion;
        }
        return Math.max(SLOW_FALL, PlanReach.STEP - motion);
    }
}
