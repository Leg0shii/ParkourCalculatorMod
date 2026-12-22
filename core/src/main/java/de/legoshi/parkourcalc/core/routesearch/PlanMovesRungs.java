package de.legoshi.parkourcalc.core.routesearch;

final class PlanMovesRungs {

    private static final boolean ON = !"false".equals(System.getProperty("pkc.plan.rungs"));

    private PlanMovesRungs() {
    }

    static boolean asks(PlanMap map, PlanReach.Leg leg, int tick) {
        return tick < Long.SIZE && leg.climb == null && (leg.from >= 0 ? ON : map.held == null);
    }
}
