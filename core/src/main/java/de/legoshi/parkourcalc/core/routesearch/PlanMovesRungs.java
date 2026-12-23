package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastWorld;

final class PlanMovesRungs {

    private static final boolean ON = !"false".equals(System.getProperty("pkc.plan.rungs"));
    private static final boolean ANYWHERE = "true".equals(System.getProperty("pkc.plan.rungsAnywhere"));

    private static final boolean BESIDE = !"false".equals(System.getProperty("pkc.plan.rungsBeside"));

    private PlanMovesRungs() {
    }

    static boolean asks(PlanMap map, PlanReach.Leg leg, int tick, PlanLadder ladder, double height) {
        if (tick >= Long.SIZE || leg.climb != null || PlanMovesPlunges.plunges(leg)) {
            return false;
        }
        return leg.from < 0 ? map.held == null : listed(map) && (ANYWHERE || pinched(map.ground, ladder, WindowScene.floor(height)));
    }

    private static boolean listed(PlanMap map) {
        return ON && (!BESIDE || ANYWHERE || map.rare);
    }

    static boolean passes(PlanReach.Leg leg) {
        return BESIDE && leg.from >= 0 && leg.climb == null && leg.brushed != 0L;
    }

    static boolean brushed(PlanDraft draft) {
        for (int i = 0; i < draft.path.size(); i++) {
            if (draft.path.get(i).leg.brushed != 0L) {
                return true;
            }
        }
        return false;
    }

    static boolean repeats(PlanMap map, PlanReach.Leg leg, PlanLadder ladder) {
        return listed(map) && !ANYWHERE && leg.from >= 0 && leg.climb == null && leg.rung >= 0 && map.ladders[leg.rung].sameColumn(ladder);
    }

    private static boolean pinched(FastWorld world, PlanLadder ladder, int feet) {
        return shut(world, ladder.x - 1, feet, ladder.z) && shut(world, ladder.x + 1, feet, ladder.z)
                || shut(world, ladder.x, feet, ladder.z - 1) && shut(world, ladder.x, feet, ladder.z + 1);
    }

    private static boolean shut(FastWorld world, int x, int feet, int z) {
        return world.at(x, feet, z).boxCount > 0 || world.at(x, feet + 1, z).boxCount > 0;
    }
}
