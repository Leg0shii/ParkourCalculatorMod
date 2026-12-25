package de.legoshi.parkourcalc.core.route.smooth;

import de.legoshi.parkourcalc.core.anglesolver.solver.WatchScore;

import java.util.Arrays;

final class RouteWobble {

    private static final double WATCHED = 0.3;
    private static final double UNSEEN = 0.5;
    private static final double FAINT = 0.05;
    private static final double SMALL = 4.0;
    private static final double PRICE = 1.5;
    private static final int PAUSE = 6;

    private RouteWobble() {
    }

    static double price(double[] turns) {
        double[] seen = turns.clone();
        for (int t = 0; t < seen.length; t++) {
            seen[t] = Math.abs(seen[t]) < FAINT ? 0.0 : seen[t];
        }
        return PRICE * lobes(seen, 0.0, PAUSE, false) + WATCHED * watch(turns);
    }

    private static double watch(double[] given) {
        double[] turns = given.clone();
        int from = 0;
        for (int t = 1; t <= turns.length; t++) {
            if (t < turns.length && Math.signum(turns[t]) == Math.signum(turns[from])) {
                continue;
            }
            if (mass(turns, from, t) < UNSEEN) {
                Arrays.fill(turns, from, t, 0.0);
            }
            from = t;
        }
        WatchScore score = WatchScore.ofDeltas(turns);
        return score.cost + WatchScore.W_WOBBLE * Math.max(0.0, lobes(turns, WatchScore.VISIBLE_DEG, WatchScore.SHORT_HOLD_TICKS, true) - score.wobbles);
    }

    private static double lobes(double[] turns, double visible, int pause, boolean stutters) {
        double out = 0.0;
        int from = -1;
        int last = -1;
        for (int t = 0; t <= turns.length; t++) {
            boolean turning = t < turns.length && Math.abs(turns[t]) > visible;
            if (from >= 0 && (t == turns.length || turning && (turns[t] > 0.0 != turns[last] > 0.0 || t - last > pause))) {
                double mass = mass(turns, from, last + 1);
                out += stutters ? WatchScore.dips(turns, from, last + 1) : (mass < SMALL ? Math.min(1.0, 0.3 + mass) : 0.0) + dips(turns, from, last + 1);
                from = -1;
            }
            if (turning) {
                from = from < 0 ? t : from;
                last = t;
            }
        }
        return out;
    }

    private static double mass(double[] turns, int from, int to) {
        double out = 0.0;
        for (int t = from; t < to; t++) {
            out += Math.abs(turns[t]);
        }
        return out;
    }

    private static double dips(double[] turns, int from, int to) {
        double sum = 0.0;
        double high = Math.abs(turns[from]);
        double low = high;
        for (int t = from + 1; t < to; t++) {
            double rate = Math.abs(turns[t]);
            if (rate < low) {
                low = rate;
            } else if (rate > low) {
                double depth = Math.min(high, rate) - low;
                sum += depth > 0.1 ? 0.5 * depth / (depth + 1.0) : 0.0;
                high = Math.max(high, rate);
                low = rate;
            }
        }
        return sum;
    }
}
