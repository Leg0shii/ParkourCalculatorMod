package de.legoshi.parkourcalc.core.routesearch;

final class PlanMovesRoofs {

    private static final boolean ON = "true".equals(System.getProperty("pkc.plan.roofs"));
    private static final int LONGEST = 8;

    private PlanMovesRoofs() {
    }

    static void wait(PlanReach reach, PlanReach.Leg leg, PlanReach.Climb held, int face, PlanCells cells, int tick, double y, int limit) {
        PlanMap map = reach.map;
        if (!ON || !map.rare || leg.bumped()) {
            return;
        }
        for (double feet : map.ceilingsBetween(y + 2.0 * PlanReach.SAME, y + PlanReach.CLIMB)) {
            if (!map.ladders[face].spans(feet)) {
                continue;
            }
            PlanCells below = reach.under(cells, y, feet);
            double from = y;
            for (int t = tick + 1; below != null && t < limit && t <= tick + LONGEST; t++) {
                PlanCells after = reach.kept(reach.crept(below, from, feet, PlanReach.AIR_PUSH, PlanReach.SLIDE), map.strips[face]);
                PlanCells past = reach.within(after, map.free(feet, feet + PlanReach.CLIMB + WindowScene.BODY));
                if (past != null) {
                    reach.rise(leg.under(feet), held, face, past, t, feet, limit);
                    reach.freed(past);
                }
                reach.back(below);
                below = reach.under(after, feet, feet);
                reach.back(after);
                from = feet;
            }
        }
    }
}
