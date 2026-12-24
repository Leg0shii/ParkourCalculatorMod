package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.WatchScore;

import java.util.Arrays;

public final class EvenTurn {

    static final double WORTH = Double.parseDouble(System.getProperty("pkc.route.even", "0.3"));
    static final double SOFT = Double.parseDouble(System.getProperty("pkc.route.evenSoft", "2.0"));
    static final double UNSEEN = Double.parseDouble(System.getProperty("pkc.route.unseenTurn", "0.5"));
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

    static double[] seen(double[] turns) {
        return clear(turns.clone());
    }

    private static double[] clear(double[] out) {
        int from = 0;
        for (int t = 1; t <= out.length; t++) {
            if (t < out.length && Math.signum(out[t]) == Math.signum(out[from])) {
                continue;
            }
            double mass = 0.0;
            for (int i = from; i < t; i++) {
                mass += Math.abs(out[i]);
            }
            if (mass < UNSEEN) {
                Arrays.fill(out, from, t, 0.0);
            }
            from = t;
        }
        return out;
    }

    public static double watch(double[] given) {
        return watchOnce(given.clone());
    }

    public static double watchOnce(double[] own) {
        double[] turns = clear(own);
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
