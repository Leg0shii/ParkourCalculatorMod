package de.legoshi.parkourcalc.core.routesearch;

import java.util.List;

final class PlanMovesRare {

    private static final String ASKED = System.getProperty("pkc.plan.rare");

    private PlanMovesRare() {
    }

    static boolean asked(boolean proves) {
        return ASKED == null ? proves : "true".equals(ASKED);
    }

    static boolean on(String move) {
        return !"false".equals(System.getProperty("pkc.plan." + move));
    }

    static int lowest(double wallFrom, boolean rare) {
        double feet = wallFrom - WindowScene.BODY;
        return rare ? WindowScene.floor(feet + PlanReach.SAME) : WindowScene.floor(feet) + 1;
    }

    static int plain(List<PlanLadder> ladders) {
        int plain = ladders.size();
        while (plain > 0 && ladders.get(plain - 1).narrow()) {
            plain--;
        }
        return plain;
    }

    static boolean uses(PlanMap map, List<PlanTree.Landing> path) {
        for (PlanTree.Landing landing : path) {
            if (uses(map, landing.leg)) {
                return true;
            }
        }
        return false;
    }

    static boolean uses(PlanMap map, PlanReach.Leg leg) {
        return PlanMovesPlunges.plunges(leg) || leg.sneaked != 0L || PlanMovesRungs.passes(leg) || PlanMovesHopLifts.hop(leg.floor) == PlanMovesDucks.PAST || leg.climb != null && leg.bumped() || uses(map, leg.climb) || uses(map, leg.grab);
    }

    static boolean uses(PlanMap map, PlanReach.Climb climb) {
        if (climb == null) {
            return false;
        }
        PlanLadder ladder = map.ladders[climb.ladder];
        if (ladder.wet()) {
            return false;
        }
        boolean turns = climb.beside >= 0 && (climb.beside >= map.plain || !climb.slips() && !map.ladders[climb.beside].inReach(map.origin, climb.turn));
        return turns || climb.ladder >= map.plain || PlanReach.height(climb.height, map) < ladder.usual;
    }
}
