package de.legoshi.parkourcalc.core.routesearch;

final class RouteChainPrior {

    static final boolean ON = "true".equals(System.getProperty("pkc.chain.prior"));
    private static final double TICKS_PER_SECOND = Double.parseDouble(System.getProperty("pkc.chain.priorWeight", "10"));
    private static final double MOST = Double.parseDouble(System.getProperty("pkc.chain.priorMost", "400"));
    private static final double[] LENGTHS = {4.0, 10.0, 15.0, 21.0, 28.0, 39.0, 55.0};
    private static final double[] STAND = {0.28, 0.41, 0.48, 0.73, 1.5, 5.9, 40.0};
    private static final double[] FALL = {0.16, 0.26, 0.35, 0.49, 0.5, 7.0, 40.0};
    private static final double[] LADDER = {0.4, 0.4, 1.2, 3.0, 2.5, 10.0, 10.0};
    private static final double[] SPRING = {3.0, 3.0, 3.0, 3.0, 3.0, 3.0, 12.0};
    private static final double[] GRAB = {0.9, 1.6, 2.0, 11.0, 30.0, 40.0, 40.0};
    private static final double[] SPRING_GRAB = {3.0, 3.0, 3.0, 3.0, 3.0, 10.0, 28.0};
    private static final double SWIM = Double.parseDouble(System.getProperty("pkc.chain.cheapestSwim", "20"));
    private static final double DEEP = 5.0;

    private RouteChainPrior() {
    }

    static final boolean CHEAPEST = "true".equals(System.getProperty("pkc.chain.cheapest"));
    static final int REST = Integer.getInteger("pkc.chain.cheapestRest", 4);
    static final double TICK = Double.parseDouble(System.getProperty("pkc.chain.cheapestTick", "0.004"));
    static final double LOOK = 0.05;
    private static final double DRY = Double.parseDouble(System.getProperty("pkc.chain.cheapestDry", "4"));
    private static final double FAILED = 3.0;
    private static final double REFUSED = 60.0;

    static double work(RouteChainMap.Hop hop) {
        return seconds(hop.from, hop.to, hop.ticks, hop.swims) + dry(hop) + (hop.refused ? REFUSED : 0.0);
    }

    static double dry(RouteChainMap.Hop hop) {
        return DRY * hop.dry + FAILED * hop.failures;
    }

    static double dry(double seconds, int failures) {
        return DRY * seconds + FAILED * failures;
    }

    static double ticks(RouteChainMap.Hop hop) {
        return Math.min(MOST, TICKS_PER_SECOND * seconds(hop.from, hop.to, hop.ticks, hop.swims));
    }

    static double seconds(RouteChainMap.Node from, RouteChainMap.Node to, double ticks, boolean swims) {
        if (swims) {
            return SWIM;
        }
        if (!from.stands() && !to.stands()) {
            return STAND[0];
        }
        boolean springs = from.bounce > 0.0;
        if (!to.stands()) {
            return at(springs ? SPRING_GRAB : GRAB, ticks);
        }
        return at(springs || to.bounce > 0.0 ? SPRING : from.ladder >= 0 && !from.stands() ? LADDER : from.height - to.height > DEEP ? FALL : STAND, ticks);
    }

    private static double at(double[] table, double ticks) {
        int i = 1;
        while (i < LENGTHS.length - 1 && ticks > LENGTHS[i]) {
            i++;
        }
        double share = Math.max(0.0, Math.min(1.0, (ticks - LENGTHS[i - 1]) / (LENGTHS[i] - LENGTHS[i - 1])));
        return table[i - 1] + share * (table[i] - table[i - 1]);
    }
}
