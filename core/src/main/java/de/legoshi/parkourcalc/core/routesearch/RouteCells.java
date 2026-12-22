package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.Arrays;

final class RouteCells {
    private static final double CELL = 360.0 / 65536.0;
    private static final int STEP = 3;
    private static final int PICKS = 16;
    private static final int MOST = 6;
    private static final int CHANGES = 24;
    private static final double NEAR = 3.0e-4;
    private static final double REACH = 3.0e-3;
    private static final double SURE = 3.0e-7;
    private static final double ROOM = 4.0e-6;

    private final PlanCalmModel model;
    private double[] fresh = new double[0];
    private double[] margin = new double[0];

    RouteCells(PlanCalmModel model) {
        this.model = model;
    }

    void remember() {
        fresh = Arrays.copyOf(model.limit, model.count);
        margin = new double[model.count];
        for (int k = 0; k < model.count; k++) {
            margin[k] = model.room(k);
        }
    }

    int fix(float[] yaws, FastPlayer[] played, PlanCalmModel.Path path, int[] moved) {
        int count = 0;
        int known = 0;
        if (played != null) {
            known = model.breaks(played);
            known = Math.min(known == 0 ? yaws.length + 1 : known, model.flips(played) + 1);
        }
        int[] rows = new int[model.count];
        double[] miss = new double[model.count];
        for (int k = 0; k < model.count; k++) {
            double real = real(k, path) + (model.end(k) < known ? model.drifts(k, played, path) : 0.0);
            if (real > REACH) {
                continue;
            }
            if (real > -NEAR) {
                rows[count] = k;
                miss[count++] = real;
            }
        }
        int n = yaws.length;
        double[][] slope = new double[count][n];
        double[] pull = new double[n];
        for (int r = 0; r < count; r++) {
            model.slope(rows[r], path, slope[r], pull);
        }
        double now = cost(miss, count, null, 0.0, 0);
        int changes = 0;
        while (now > 0.0 && changes < CHANGES) {
            double least = now;
            int tick = -1;
            int by = 0;
            double[] pulls = new double[n];
            for (int r = 0; r < count; r++) {
                double weight = miss[r] > 0.0 ? miss[r] + ROOM : miss[r] > -ROOM ? 0.05 * (miss[r] + ROOM) : 0.0;
                for (int t = 0; weight > 0.0 && t < n; t++) {
                    pulls[t] += weight * slope[r][t];
                }
            }
            for (int pick = 0; pick < PICKS; pick++) {
                int t = 0;
                for (int j = 1; j < n; j++) {
                    t = Math.abs(pulls[j]) > Math.abs(pulls[t]) ? j : t;
                }
                if (pulls[t] == 0.0) {
                    break;
                }
                int way = pulls[t] > 0.0 ? -1 : 1;
                pulls[t] = 0.0;
                for (int size = 1; size <= STEP; size++) {
                    int step = way * size;
                    if (Math.abs(moved[t] + step) > MOST) {
                        continue;
                    }
                    double cost = cost(miss, count, slope, step * CELL, t);
                    if (cost < least) {
                        least = cost;
                        tick = t;
                        by = step;
                    }
                }
            }
            if (tick < 0 || least > now * 0.98) {
                break;
            }
            for (int r = 0; r < count; r++) {
                miss[r] += slope[r][tick] * by * CELL;
            }
            moved[tick] += by;
            yaws[tick] += (float) (by * CELL);
            now = least;
            changes++;
        }
        return changes;
    }

    private static double cost(double[] miss, int count, double[][] slope, double by, int t) {
        double sum = 0.0;
        for (int r = 0; r < count; r++) {
            double at = miss[r] + (slope == null ? 0.0 : slope[r][t] * by);
            if (at > 0.0) {
                sum += (at + ROOM) * (at + ROOM);
            } else if (at > -ROOM) {
                sum += 0.05 * (at + ROOM) * (at + ROOM);
            }
        }
        return sum < 0.05 * ROOM * ROOM ? 0.0 : sum;
    }

    private double real(int k, PlanCalmModel.Path path) {
        boolean known = k < fresh.length;
        return path.miss[k] + SURE - (known ? model.limit[k] - fresh[k] + margin[k] : model.room(k));
    }
}
