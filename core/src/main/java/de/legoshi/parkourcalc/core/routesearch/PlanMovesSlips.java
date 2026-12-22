package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

final class PlanMovesSlips {

    private static final int LONGEST = Integer.getInteger("pkc.plan.slipTicks", 4);

    private PlanMovesSlips() {
    }

    static boolean slipped(WindowContact contact, int tick) {
        return contact.slipTo >= 0 && tick >= contact.slipTo && contact.grip.narrow();
    }

    static boolean misses(WindowContact contact, int tick, FastPlayer p) {
        boolean corner = contact.climbedTo && contact.grip != null && (contact.grip.narrow() || contact.beside != null && contact.beside.narrow());
        boolean holds = corner && tick < contact.release && tick != contact.slack && (tick < contact.slipAt || tick >= contact.slipTo);
        return holds && !WindowScene.holds(p);
    }

    static int slip(PlanReach reach, PlanReach.Leg leg, PlanReach.Climb held, int face, int onto, PlanCells left, int tick, double height, int limit, int known) {
        PlanMap map = reach.map;
        int slips = known;
        PlanCells cells = left;
        double y = height;
        double motion = PlanReach.falling(PlanReach.CLIMB);
        for (int free = 1; free <= (map.ladders[face].narrow() || map.ladders[onto].narrow() ? LONGEST : 1) && tick + free < limit; free++) {
            cells = reach.crept(cells, y, y + motion, PlanReach.AIR_PUSH, PlanReach.SLIDE);
            y += motion;
            motion = Math.max(-PlanReach.SLIDE, PlanReach.falling(motion));
            if (cells == null) {
                return slips;
            }
            PlanCells caught = map.ladders[onto].spans(y) && reach.nears(held, onto, tick + free) ? reach.within(cells, map.strips[onto]) : null;
            if (caught != null && (slips++ % PlanReach.TURN_STEP == 0 || map.ladders[face].narrow())) {
                reach.rise(leg, held.slipping(onto, tick + free, free), onto, caught, tick + free, y, limit);
            }
            cells = reach.within(cells, map.columns[face]);
            if (cells == null) {
                return slips;
            }
        }
        return slips;
    }
}
