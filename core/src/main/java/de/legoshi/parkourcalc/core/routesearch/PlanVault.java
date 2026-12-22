package de.legoshi.parkourcalc.core.routesearch;

final class PlanVault {

    static final int LEG = -2;
    static final int TICKS = 2;

    private PlanVault() {
    }

    static boolean fits(PlanMap map, int from, int onto) {
        double up = map.surfaces[onto].height - map.surfaces[from].height;
        return !map.surfaces[onto].perch && !map.surfaces[from].bouncy && up > map.effects.jump && up <= PlanReach.STEP;
    }

    static PlanCells forward(PlanReach reach, int from, int onto, PlanCells cells) {
        PlanMap map = reach.map;
        double high = map.surfaces[onto].height;
        double first = cells.speed + push(map, from);
        double kept = first * PlanReach.DRAG * map.surfaces[from].slipperiness;
        PlanCells on = standing(reach, onto, reach.within(cells, map.free(map.surfaces[from].height, high + WindowScene.BODY)), first, kept);
        double second = kept + PlanReach.AIR_PUSH;
        return on == null ? null : reach.within(reach.moved(on, second, second * PlanReach.DRAG, high), map.free(high, high + WindowScene.BODY));
    }

    private static PlanCells standing(PlanReach reach, int onto, PlanCells cells, double distance, double speed) {
        PlanMap map = reach.map;
        double high = map.surfaces[onto].height;
        return cells == null ? null : reach.within(reach.within(reach.moved(cells, distance, speed, high), map.support[onto]), map.free(high, high + WindowScene.BODY));
    }

    static PlanCells backward(PlanReach reach, int from, int onto, PlanCells later, double speed) {
        if (later == null) {
            return null;
        }
        PlanMap map = reach.map;
        double first = speed + push(map, from);
        PlanCells on = standing(reach, onto, later, first * PlanReach.DRAG * map.surfaces[from].slipperiness + PlanReach.AIR_PUSH, 0.0);
        return on == null ? null : reach.moved(on, first, 0.0, 0.0);
    }

    private static double push(PlanMap map, int from) {
        return map.effects.push(map.surfaces[from].slipperiness) + PlanReach.SPRINT_JUMP;
    }

    static void apply(WindowContact from, double height) {
        from.bumpHeight = height;
        from.bumpMotion = PlanReach.RESTING;
    }
}
