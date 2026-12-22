package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

final class PlanMovesHovers {

    private static final boolean ON = !"false".equals(System.getProperty("pkc.plan.hovers"));
    private static final double INERTIA = 0.005;

    static boolean keeps(FastPlayer p, double before) {
        return ON && p.posY == before && !p.inWater && !p.inWeb;
    }

    static final double SOFT = -2.0;
    private static final double QUIET = -1.0;
    private static final boolean SNEAKS = !"false".equals(System.getProperty("pkc.plan.quiet"));

    static void land(PlanMap map, PlanReach.Landings landings, PlanReach.Leg leg, int surface, int tick, PlanCells cells, double bounce) {
        landings.land(leg, surface, tick, cells, bounce);
        if (SNEAKS && map.surfaces[surface].bouncy) {
            landings.land(leg, surface, tick, cells, bounce > PlanReach.BOUNCE ? QUIET : SOFT);
        }
    }

    static boolean leaves(double bounce, int waited) {
        return bounce >= 0.0 || bounce == SOFT || waited > 0;
    }

    static boolean sneaks(WindowPlan plan, int at, boolean ground, int left, boolean steps, FastPlayer p) {
        WindowContact contact = plan.contact(at);
        if (steps) {
            return plan.contact(at + 1).quiet;
        }
        return contact.quiet && (ground ? left > 1 : p.motionY < 0.0 && p.posY + p.motionY <= contact.height);
    }

    static boolean lifts(PlanMap map, int surface) {
        return ON && (map.surfaces[surface].bouncy || surface == map.start && map.origin.onGround && Math.abs(map.origin.motionY) < INERTIA);
    }

    private PlanMovesHovers() {
    }
}
