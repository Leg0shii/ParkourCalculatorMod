package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

final class PlanMovesHovers {

    private static final boolean ON = !"false".equals(System.getProperty("pkc.plan.hovers"));
    private static final double INERTIA = 0.005;

    static boolean keeps(FastPlayer p, double before) {
        return ON && p.posY == before && !p.inWater && !p.inWeb;
    }

    static boolean lifts(PlanMap map, int surface) {
        return ON && (map.surfaces[surface].bouncy || surface == map.start && map.origin.onGround && Math.abs(map.origin.motionY) < INERTIA);
    }

    private PlanMovesHovers() {
    }
}
