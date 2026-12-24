package de.legoshi.parkourcalc.core.routesearch;

final class PlanMovesGrips {

    static boolean changes(PlanMap map, int from, int to) {
        PlanSurface a = map.surfaces[from];
        PlanSurface b = map.surfaces[to];
        return a.slipperiness != b.slipperiness && Math.abs(a.height - b.height) <= PlanReach.SAME;
    }

    private PlanMovesGrips() {
    }
}
