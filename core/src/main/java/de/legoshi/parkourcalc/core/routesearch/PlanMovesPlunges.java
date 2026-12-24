package de.legoshi.parkourcalc.core.routesearch;

import java.util.List;

final class PlanMovesPlunges {

    static final boolean ON = !"false".equals(System.getProperty("pkc.plan.plunges"));
    private static final int LONGEST = 12;
    private static final int FIRST = PlanMap.NONE - 1;

    private PlanMovesPlunges() {
    }

    static boolean may(PlanMap map) {
        return map != null && (ON ? map.pools.length > 0 : map.kicks());
    }

    static int rung(int pool) {
        return FIRST - pool;
    }

    static boolean plunges(PlanReach.Leg leg) {
        return leg != null && leg.brushed != 0L && leg.rung <= FIRST;
    }

    static boolean plunged(List<PlanTree.Landing> path) {
        return !path.isEmpty() && plunges(path.get(path.size() - 1).leg);
    }

    static double lowest(PlanMap map, PlanWants beyond, int tick) {
        double out = Double.MAX_VALUE;
        if (ON && beyond.lowest(tick) < Double.MAX_VALUE) {
            for (PlanPool pool : map.pools) {
                out = Math.min(out, pool.low);
            }
        }
        return out;
    }

    static boolean wet(WindowContact contact, int tick) {
        return contact.brushes(tick) && contact.wades;
    }

    static void apply(PlanReach.Leg leg, WindowContact contact, PlanMap map, WindowScene scene) {
        PlanPool pool = map.pools[FIRST - leg.rung];
        contact.brushed = leg.brushed;
        contact.wades = true;
        contact.strokes = leg.sneaked;
        contact.rung = pool.rect();
        contact.rungs = scene.filled(pool);
    }

    static void fall(PlanReach reach, PlanReach.Leg leg, int index, PlanCells from, int tick, double height, double motion, int limit) {
        if (!ON || leg.climb != null || leg.brushed != 0L || motion >= 0.0 || tick + LONGEST >= Long.SIZE) {
            return;
        }
        fall(reach, leg, index, from, tick, height, motion, limit, 0.0);
        fall(reach, leg, index, from, tick, height, motion, limit, PlanPool.LIFT);
    }

    private static void fall(PlanReach reach, PlanReach.Leg leg, int index, PlanCells from, int tick, double height, double motion, int limit, double lift) {
        PlanPool pool = reach.map.pools[index];
        PlanReach.Leg wet = leg;
        PlanCells cells = from;
        double y = height;
        double vy = motion;
        for (int n = 0; n < LONGEST && tick + n < limit; n++) {
            double move = PlanReach.settled(vy) + lift;
            if (move >= 0.0 || !pool.sinks(y, move)) {
                if (cells != from) {
                    reach.back(cells);
                }
                return;
            }
            wet = lift > 0.0 ? wet.sneaking(rung(index), tick + n) : wet.brushing(rung(index), tick + n);
            PlanCells last = cells;
            cells = reach.drifted(last, y, y + move);
            if (last != from) {
                reach.back(last);
            }
            y += move;
            vy = PlanPool.sinking(move);
            if (cells == null) {
                return;
            }
            if (!pool.spans(y)) {
                reach.landings.plunging(true);
                reach.fly(wet, cells, tick + n + 1, y, vy, 0.0, limit);
                reach.landings.plunging(false);
                reach.freed(cells);
                return;
            }
            cells = reach.kept(cells, pool.outer);
        }
        if (cells != from) {
            reach.back(cells);
        }
    }
}
