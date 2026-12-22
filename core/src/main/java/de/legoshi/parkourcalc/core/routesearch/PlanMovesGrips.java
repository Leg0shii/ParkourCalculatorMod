package de.legoshi.parkourcalc.core.routesearch;

final class PlanMovesGrips {

    private static final boolean ON = !"false".equals(System.getProperty("pkc.plan.grips"));

    static boolean changes(PlanMap map, int from, int to) {
        PlanSurface a = map.surfaces[from];
        PlanSurface b = map.surfaces[to];
        return ON && a.slipperiness != b.slipperiness && Math.abs(a.height - b.height) <= PlanReach.SAME;
    }

    private PlanMovesGrips() {
    }
}
