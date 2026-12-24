package de.legoshi.parkourcalc.core.routesearch;

final class PlanSlack {

    static final int TICKS = 2;
    private static final boolean ON = !"false".equals(System.getProperty("pkc.route.slackClimbs"));
    private static final double NEAR = Double.parseDouble(System.getProperty("pkc.route.slackNear", "0.005"));
    private static final boolean RUNS = !"false".equals(System.getProperty("pkc.route.slackRuns"));

    private PlanSlack() {
    }

    static boolean mayRun(PlanCandidate plan) {
        return RUNS && plan.miss < NEAR && plan.held != null && plan.held.slack > 0 && !plan.held.slips() && !plan.ladder.wet();
    }

    static void leave(PlanReach reach, PlanReach.Leg leg, PlanReach.Climb held, int face, PlanCells cells, int tick, double y, int limit) {
        PlanMap map = reach.map;
        double middle = y + PlanReach.CLIMB;
        double top = middle + PlanReach.falling(PlanReach.CLIMB);
        PlanLadder ladder = map.ladders[face];
        if (!ON || !ladder.spans(top) || !map.topBetween(top + PlanReach.falling(PlanReach.CLIMB), top + PlanReach.PEAK)) {
            return;
        }
        PlanCells first = pressed(reach, cells, y, middle, face);
        PlanCells later = pressed(reach, first, middle, top, face);
        reach.back(first);
        if (later != null) {
            reach.drop(leg.on(held.slackAt(tick)), later, tick + TICKS, top, limit);
            reach.freed(later);
        }
    }

    private static PlanCells pressed(PlanReach reach, PlanCells cells, double y, double nextY, int ladder) {
        return cells == null ? null : reach.kept(reach.crept(cells, y, nextY, PlanReach.AIR_PUSH, PlanReach.SLIDE), reach.map.strips[ladder]);
    }
}
