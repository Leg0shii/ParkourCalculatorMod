package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;

final class PlanMovesHeights {

    private static final boolean ON = !"false".equals(System.getProperty("pkc.plan.heights"));
    private static final double OFF_THE_EDGE = 0.52;
    private static final double SLOW_FALL = 1.2;
    private static final double JUMP_ROOM = 1.3;
    private static final double FASTEST_FALL = 4.0;

    static final double STEP_FROM_EDGE = ON ? PlanReach.STEP : OFF_THE_EDGE;

    static final double HELD = "false".equals(System.getProperty("pkc.plan.held")) ? PlanReach.SAME : -PlanReach.falling(0.0);

    private PlanMovesHeights() {
    }

    static double highest(PlanSurface[] surfaces) {
        return Arrays.stream(surfaces).mapToDouble(s -> s.height).max().orElse(0.0);
    }

    static double lift(double highest, double floor) {
        double fallen = 0.0;
        double motion = 0.0;
        while (ON && fallen < highest + JUMP_ROOM - floor && motion > -FASTEST_FALL) {
            motion = PlanReach.falling(motion);
            fallen -= motion;
        }
        return Math.max(SLOW_FALL, PlanReach.STEP - motion);
    }
}
