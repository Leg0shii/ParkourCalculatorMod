package de.legoshi.parkourcalc.core.route.near;

import java.util.List;

public final class PlanVault {

    public static final int LEG = -2;
    static final int TICKS = 2;
    private static final int TWICE = -1000;

    private PlanVault() {
    }

    static boolean fits(PlanMap map, int from, int onto) {
        double up = map.surfaces[onto].height - map.surfaces[from].height;
        return !map.surfaces[onto].perch && !map.surfaces[from].bouncy && up > map.effects.jump && up <= PlanReach.STEP;
    }

    private static boolean fits(PlanMap map, int from, PlanLift next) {
        return !map.surfaces[next.onto].perch && fits(map, from, next.floor) && map.surfaces[next.onto].height <= map.surfaces[next.floor].height + PlanReach.STEP;
    }

    static int middle(int floor) {
        return floor <= TWICE ? TWICE - floor : PlanMap.NONE;
    }

    static PlanCells forward(PlanReach reach, int from, int onto, PlanCells cells) {
        double high = reach.map.surfaces[onto].height;
        PlanCells on = lifted(reach, from, onto, cells);
        if (on == null) {
            return null;
        }
        double second = on.speed + PlanReach.AIR_PUSH;
        return reach.kept(reach.movedOn(on, second, second * PlanReach.DRAG, high), reach.map.free(high, high + WindowScene.BODY));
    }

    private static PlanCells lifted(PlanReach reach, int from, int onto, PlanCells cells) {
        PlanMap map = reach.map;
        double first = cells.speed + push(map, from);
        PlanCells below = reach.within(cells, map.free(map.surfaces[from].height, map.surfaces[onto].height + WindowScene.BODY));
        return standing(reach, onto, below, first, first * PlanReach.DRAG * map.surfaces[from].slipperiness);
    }

    static void twice(PlanReach reach, PlanReach.Landings landings, PlanReach.Leg leg, PlanCells cells, int limit) {
        int tick = leg.leave + TICKS;
        for (PlanLift next : tick <= limit ? reach.map.lifts : new PlanLift[0]) {
            if (!fits(reach.map, leg.from, next) || !landings.wants(next.onto, tick)) {
                continue;
            }
            PlanCells on = lifted(reach, leg.from, next.floor, cells);
            double second = on == null ? 0.0 : on.speed + PlanReach.AIR_PUSH;
            PlanCells out = on == null ? null : PlanLift.forward(reach, next, on, reach.map.surfaces[next.floor].height, second, second * PlanReach.DRAG);
            if (out != null) {
                landings.land(leg.over(TWICE - next.floor), next.onto, tick, out, 0.0);
            }
        }
    }

    private static PlanCells standing(PlanReach reach, int onto, PlanCells cells, double distance, double speed) {
        PlanMap map = reach.map;
        double high = map.surfaces[onto].height;
        return cells == null ? null : reach.within(reach.on(reach.moved(cells, distance, speed, high), map.support[onto]), map.free(high, high + WindowScene.BODY));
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

    static PlanCells twiceBackward(PlanReach reach, int from, List<PlanCells[]> layers, double speed) {
        PlanMap map = reach.map;
        double first = speed + push(map, from);
        PlanCells out = null;
        for (PlanLift next : layers.size() >= TICKS ? map.lifts : new PlanLift[0]) {
            PlanCells later = fits(map, from, next) ? layers.get(layers.size() - TICKS)[next.onto] : null;
            PlanCells on = later == null ? null : PlanLift.backward(reach, next, later, map.surfaces[next.floor].height, first * PlanReach.DRAG * map.surfaces[from].slipperiness + PlanReach.AIR_PUSH);
            PlanCells below = on == null ? null : reach.moved(on, first, 0.0, 0.0);
            if (out == null) {
                out = below;
            } else if (below != null) {
                out.add(below);
            }
        }
        return out;
    }

    private static double push(PlanMap map, int from) {
        return map.effects.push(map.surfaces[from].slipperiness) + PlanReach.SPRINT_JUMP;
    }

    static void apply(WindowContact from, double height) {
        from.bumpHeight = height;
        from.bumpMotion = PlanReach.RESTING;
    }
}
