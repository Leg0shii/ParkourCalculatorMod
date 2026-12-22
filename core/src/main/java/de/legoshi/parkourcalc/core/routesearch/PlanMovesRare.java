package de.legoshi.parkourcalc.core.routesearch;

final class PlanMovesRare {

    static final boolean ON = "true".equals(System.getProperty("pkc.plan.rare"));

    private PlanMovesRare() {
    }

    static boolean on(String move) {
        String own = System.getProperty("pkc.plan." + move);
        return own == null ? ON : "true".equals(own);
    }

    static int lowest(double wallFrom) {
        double feet = wallFrom - WindowScene.BODY;
        return ON ? WindowScene.floor(feet + PlanReach.SAME) : WindowScene.floor(feet) + 1;
    }
}
