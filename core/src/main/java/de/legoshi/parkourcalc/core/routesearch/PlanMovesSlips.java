package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

final class PlanMovesSlips {

    private static final int LONGEST = Integer.getInteger("pkc.plan.slipTicks", 4);

    private static final boolean ROUND = PlanMovesRare.on("slipsRound");
    private static final double HAIR = 1.0e-7;
    private static final double SAME = 0.01;

    private PlanMovesSlips() {
    }

    static boolean flies(PlanReach.Climb held, int tick) {
        return ROUND && held.slips() && tick >= held.slack - 1 && tick < held.turn - 1;
    }

    static boolean rounds(WindowContact contact) {
        PlanLadder face = contact.grip;
        PlanLadder next = contact.beside;
        if (!ROUND || contact.slipTo < 0 || !contact.climbedTo || face == null || next == null || !face.narrow() || (face.normalX != 0) == (next.normalX != 0)) {
            return false;
        }
        double[] side = face.tangent();
        return Math.abs((next.normalX + next.normalZ < 0 ? side[1] : side[0]) - next.wall) < SAME;
    }

    static boolean round(WindowContact contact, int tick, FastPlayer p, double push, double[] way) {
        if (tick < contact.slipAt || tick >= contact.slipTo || !rounds(contact)) {
            return false;
        }
        PlanLadder next = contact.beside;
        boolean alongX = next.normalX != 0;
        int out = -(next.normalX + next.normalZ);
        double motion = alongX ? p.motionX : p.motionZ;
        double kept = Math.abs(motion) < WindowRollout.INERTIA ? 0.0 : motion;
        double need = (out * (next.wall - (alongX ? p.posX : p.posZ) - kept) + HAIR) / push;
        double most = 1.0 - WindowRollout.LEAST_PRESS;
        double along = Math.max(-most, Math.min(most, Math.max(need, out * (alongX ? way[0] : way[1]))));
        double across = Math.sqrt(1.0 - along * along);
        across = (alongX ? way[1] : way[0]) < 0.0 ? -across : across;
        way[0] = alongX ? out * along : across;
        way[1] = alongX ? across : out * along;
        return true;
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
            PlanCells last = cells;
            cells = reach.crept(last, y, y + motion, PlanReach.AIR_PUSH, PlanReach.SLIDE);
            if (last != left) {
                reach.back(last);
            }
            y += motion;
            motion = Math.max(-PlanReach.SLIDE, PlanReach.falling(motion));
            if (cells == null) {
                return slips;
            }
            PlanCells caught = map.ladders[onto].spans(y) && reach.nears(held, onto, tick + free) ? reach.on(cells, map.strips[onto]) : null;
            if (caught != null && (slips++ % PlanReach.TURN_STEP == 0 || map.ladders[face].narrow())) {
                reach.rise(leg, held.slipping(onto, tick + free, free), onto, caught, tick + free, y, limit);
            }
            reach.freed(caught);
            cells = reach.kept(cells, map.columns[face]);
            if (cells == null) {
                return slips;
            }
        }
        if (cells != left) {
            reach.back(cells);
        }
        return slips;
    }
}
