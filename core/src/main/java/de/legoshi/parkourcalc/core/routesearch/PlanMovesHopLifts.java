package de.legoshi.parkourcalc.core.routesearch;

final class PlanMovesHopLifts {

    private static final boolean ON = !"false".equals(System.getProperty("pkc.plan.hopLifts"));
    private static final int FROM = -1_000_000;
    private static final int SPAN = 1024;

    private PlanMovesHopLifts() {
    }

    static boolean lifts(int floor) {
        return floor == PlanMap.NONE || ON && floor <= PlanHop.ROOF && floor > PlanHop.ROOF - SPAN && PlanVault.middle(floor) == PlanMap.NONE;
    }

    static double highest(double y, double same) {
        return ON ? y + same : y - same;
    }

    static int onto(int floor, int lower) {
        return floor == PlanMap.NONE ? lower : FROM - lower * SPAN - (PlanHop.ROOF - floor);
    }

    static int hop(int floor) {
        return floor <= FROM ? PlanHop.ROOF - (FROM - floor) % SPAN : floor;
    }

    static int lower(int floor) {
        return floor <= FROM ? (FROM - floor) / SPAN : floor;
    }
}
