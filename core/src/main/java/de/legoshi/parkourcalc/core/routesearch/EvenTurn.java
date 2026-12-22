package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.WatchScore;

public final class EvenTurn {

    static final double WORTH = Double.parseDouble(System.getProperty("pkc.route.even", "0.3"));
    static final double SOFT = Double.parseDouble(System.getProperty("pkc.route.evenSoft", "2.0"));
    private static final int PAUSE = WatchScore.SHORT_HOLD_TICKS;

    private EvenTurn() {
    }

    static double cost(double[] turns, int n) {
        double out = 0.0;
        double before = 0.0;
        for (int t = 0; t < n; t++) {
            double change = turns[t] - before;
            out += Math.sqrt(change * change + SOFT * SOFT) - SOFT;
            before = turns[t];
        }
        return WORTH * out;
    }

    static void weigh(double[] turns, int n, double[] weight, double[] pull) {
        double before = 0.0;
        for (int t = 0; t < n; t++) {
            double change = turns[t] - before;
            weight[t] = WORTH / Math.sqrt(change * change + SOFT * SOFT);
            pull[t] = weight[t] * change;
            before = turns[t];
        }
        weight[n] = 0.0;
        weight[n + 1] = 0.0;
        pull[n] = 0.0;
        pull[n + 1] = 0.0;
    }

    public static double watch(double[] turns) {
        WatchScore score = WatchScore.ofDeltas(turns);
        return score.cost + WatchScore.W_WOBBLE * Math.max(0, stutters(turns) - score.wobbles);
    }

    static int stutters(double[] turns) {
        int out = 0;
        int from = -1;
        int last = -1;
        for (int t = 0; t <= turns.length; t++) {
            boolean turning = t < turns.length && Math.abs(turns[t]) > WatchScore.VISIBLE_DEG;
            boolean ends = t == turns.length || turning && from >= 0 && (turns[t] > 0.0 != turns[last] > 0.0 || t - last > PAUSE);
            if (ends && from >= 0) {
                out += WatchScore.dips(turns, from, last + 1);
                from = -1;
            }
            if (turning) {
                from = from < 0 ? t : from;
                last = t;
            }
        }
        return out;
    }
}
