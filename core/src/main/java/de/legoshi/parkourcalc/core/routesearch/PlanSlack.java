package de.legoshi.parkourcalc.core.routesearch;

final class PlanSlack {

    static final int TICKS = 2;
    private static final boolean ON = !"false".equals(System.getProperty("pkc.route.slackClimbs"));

    private PlanSlack() {
    }

    static void leave(PlanReach reach, PlanReach.Leg leg, PlanReach.Climb held, PlanCells cells, int tick, double y, int limit) {
        PlanMap map = reach.map;
        double middle = y + PlanReach.CLIMB;
        double top = middle + PlanReach.falling(PlanReach.CLIMB);
        PlanLadder ladder = map.ladders[held.ladder];
        if (!ON || !ladder.spans(top) || !map.topBetween(top + PlanReach.falling(PlanReach.CLIMB), top + PlanReach.PEAK)) {
            return;
        }
        PlanCells later = pressed(reach, pressed(reach, cells, y, middle, held.ladder), middle, top, held.ladder);
        if (later != null) {
            reach.fly(leg.on(held.slackAt(tick)), later, tick + TICKS, top, PlanReach.CLIMB, 0.0, limit);
        }
    }

    private static PlanCells pressed(PlanReach reach, PlanCells cells, double y, double nextY, int ladder) {
        return cells == null ? null : reach.within(reach.crept(cells, y, nextY, PlanReach.AIR_PUSH, PlanReach.SLIDE), reach.map.strips[ladder]);
    }
}
