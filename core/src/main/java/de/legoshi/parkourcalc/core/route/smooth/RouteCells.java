package de.legoshi.parkourcalc.core.route.smooth;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;

import java.util.Arrays;
import java.util.Random;

final class RouteCells {
    private static final double CELL = 360.0 / 65536.0;
    private static final int STEP = 3;
    private static final int PICKS = 16;
    private static final int MOST = 6;
    private static final int CHANGES = 24;
    private static final int STIRS = 20000;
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
        return fix(yaws, played, path, moved, null);
    }

    int fix(float[] yaws, FastPlayer[] played, PlanCalmModel.Path path, int[] moved, int[] leader) {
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
            for (int t = 0; leader != null && t < n; t++) {
                if (leader[t] != t) {
                    double by = slope[r][t];
                    slope[r][t] = 0.0;
                    if (leader[t] >= 0) {
                        slope[r][leader[t]] += by;
                    }
                }
            }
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
                    if (Math.abs(moved[t] + step) > MOST || leader != null && turnsBack(yaws, leader, t, step)) {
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
            for (int t = tick + 1; leader != null && t < n && leader[t] == tick; t++) {
                yaws[t] = yaws[tick];
            }
            now = least;
            changes++;
        }
        return leader == null || now <= 0.0 ? changes : changes + stir(yaws, moved, leader, slope, miss, count, now);
    }

    private static boolean turnsBack(float[] yaws, int[] leader, int t, int by) {
        double before = t == 0 ? 0.0 : RouteStyle.wrap(yaws[t] - yaws[t - 1]);
        int end = t + 1;
        while (end < yaws.length && leader[end] == t) {
            end++;
        }
        double after = end == yaws.length ? 0.0 : RouteStyle.wrap(yaws[end] - yaws[t]);
        double step = by * CELL;
        return before != 0.0 && (before + step) * before <= 0.0 || after != 0.0 && (after - step) * after <= 0.0;
    }

    private static int stir(float[] yaws, int[] moved, int[] leader, double[][] slope, double[] miss, int count, double now) {
        int[] free = new int[yaws.length];
        int size = 0;
        for (int t = 0; t < yaws.length; t++) {
            if (leader[t] == t) {
                free[size++] = t;
            }
        }
        if (size < 2) {
            return 0;
        }
        Random random = new Random(31L * size + count);
        double[] tried = new double[count];
        int[] by = new int[3];
        int[] at = new int[3];
        int changes = 0;
        for (int i = 0; i < STIRS && now > 0.0; i++) {
            int picks = 2 + (i & 1);
            boolean fits = true;
            for (int p = 0; p < picks; p++) {
                at[p] = free[random.nextInt(size)];
                by[p] = 1 + random.nextInt(STEP);
                by[p] = random.nextBoolean() ? by[p] : -by[p];
                fits &= Math.abs(moved[at[p]] + by[p]) <= MOST && !turnsBack(yaws, leader, at[p], by[p]) && (p == 0 || at[p] != at[p - 1]) && (p < 2 || at[p] != at[0]);
            }
            if (!fits) {
                continue;
            }
            double sum = 0.0;
            for (int r = 0; r < count && sum < now + 0.05 * ROOM * ROOM; r++) {
                double value = miss[r];
                for (int p = 0; p < picks; p++) {
                    value += slope[r][at[p]] * by[p] * CELL;
                }
                tried[r] = value;
                sum += value > 0.0 ? (value + ROOM) * (value + ROOM) : value > -ROOM ? 0.05 * (value + ROOM) * (value + ROOM) : 0.0;
            }
            sum = sum < 0.05 * ROOM * ROOM ? 0.0 : sum;
            if (sum >= now) {
                continue;
            }
            now = sum;
            System.arraycopy(tried, 0, miss, 0, count);
            for (int p = 0; p < picks; p++) {
                moved[at[p]] += by[p];
                yaws[at[p]] += (float) (by[p] * CELL);
                for (int t = at[p] + 1; t < yaws.length && leader[t] == at[p]; t++) {
                    yaws[t] = yaws[at[p]];
                }
            }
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
