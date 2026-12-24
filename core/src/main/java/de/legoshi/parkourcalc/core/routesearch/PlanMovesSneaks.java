package de.legoshi.parkourcalc.core.routesearch;

final class PlanMovesSneaks {

    private static final boolean ON = !"false".equals(System.getProperty("pkc.plan.ladderSneaks"));
    static final int LONGEST = Integer.getInteger("pkc.plan.longestSneak", 6);
    private static final double SNEAKING = 0.416 * PlanReach.AIR_PUSH;
    private static final double NEAR = Double.parseDouble(System.getProperty("pkc.plan.sneaksOver", "1.3"));

    private PlanMovesSneaks() {
    }

    static boolean over(PlanReach reach, PlanReach.Leg leg, int tick, double y) {
        PlanMap map = reach.map;
        return ON && (map.rare || reach.sneaksOver) && map.sneaks > 0 && tick + LONGEST < Long.SIZE && leg.climb == null && !PlanMovesPlunges.plunges(leg) && map.topBetween(y - NEAR, y - PlanReach.SAME);
    }

    static void leave(PlanReach reach, PlanReach.Leg leg, PlanReach.Climb held, int face, PlanCells cells, int tick, double y, int limit) {
        double middle = y + PlanReach.CLIMB;
        double top = middle + PlanReach.falling(PlanReach.CLIMB);
        PlanMap map = reach.map;
        if (!ON || !map.rare && !reach.sneaksOver || map.sneaks == 0 || tick + LONGEST + 2 >= Long.SIZE || held.slips() || map.ladders[face].wet() || !map.ladders[face].spans(top) || !map.topBetween(top - NEAR, top - PlanReach.SAME)) {
            return;
        }
        PlanCells off = inside(reach, reach.crept(cells, y, middle, PlanReach.AIR_PUSH, PlanReach.SLIDE), face);
        PlanCells high = off == null ? null : inside(reach, reach.crept(off, middle, top, PlanReach.AIR_PUSH, PlanReach.SLIDE), face);
        reach.back(off);
        hold(reach, leg.on(held.until(tick)), face, high, tick + 2, top, limit);
        reach.back(high);
    }

    static void hold(PlanReach reach, PlanReach.Leg leg, int face, PlanCells inside, int tick, double y, int limit) {
        PlanReach.Leg sneaked = leg;
        PlanCells cells = inside;
        for (int n = 0; n < reach.map.sneaks - Long.bitCount(leg.sneaked) && cells != null && tick + n + 1 < limit; n++) {
            sneaked = sneaked.sneaking(face, tick + n);
            PlanCells last = cells;
            cells = reach.crept(last, y, y, SNEAKING, PlanReach.SLIDE);
            if (last != inside) {
                reach.back(last);
            }
            if (cells != null) {
                PlanCells own = reach.copied(cells);
                reach.drop(sneaked, own, tick + n + 1, y, PlanReach.RESTING, limit);
                reach.freed(own);
                cells = inside(reach, cells, face);
            }
        }
        if (cells != inside) {
            reach.back(cells);
        }
    }

    private static PlanCells inside(PlanReach reach, PlanCells cells, int face) {
        return cells == null ? null : reach.kept(cells, reach.map.columns[face]);
    }
}
