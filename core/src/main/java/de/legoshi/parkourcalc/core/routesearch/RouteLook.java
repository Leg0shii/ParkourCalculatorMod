package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.HeadingBand;
import de.legoshi.parkourcalc.core.anglesolver.solver.WatchScore;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

final class RouteLook {

    static final double WORTH = Double.parseDouble(System.getProperty("pkc.route.lookWorth", "30"));
    private static final double HALF_TURN = 180.0;

    private final double[] middle;
    private final double[] free;

    private RouteLook(double[][] place) {
        int n = place[0].length - 1;
        HeadingBand band = HeadingBand.of(RouteTrend.path(place), new double[n]);
        middle = new double[n];
        free = new double[n];
        for (int t = 0; t < n; t++) {
            double lo = band.lo(t);
            double hi = band.hi(t);
            boolean bound = !Double.isInfinite(lo) && !Double.isInfinite(hi);
            middle[t] = bound ? 0.5 * (lo + hi) : 0.0;
            free[t] = bound ? 0.5 * (hi - lo) : HALF_TURN;
        }
    }

    static RouteLook along(FastPlayer[] trace) {
        double[][] place = new double[2][trace.length];
        for (int t = 0; t < trace.length; t++) {
            place[0][t] = trace[t].posX;
            place[1][t] = trace[t].posZ;
        }
        return new RouteLook(place);
    }

    double cost(double[] yaw) {
        double off = 0.0;
        for (int t = 0; t < middle.length; t++) {
            off += Math.max(0.0, Math.abs(PlanCalm.wrap(yaw[t] - middle[t])) - free[t]);
        }
        return WORTH * off / WatchScore.OFF_HEADING_PER_POINT_DEG;
    }

    double cost(float[] yaw) {
        double[] out = new double[yaw.length];
        for (int t = 0; t < out.length; t++) {
            out[t] = yaw[t];
        }
        return cost(out);
    }
}
