package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class ExactLearnHull {
    private static final double[] SCALE = {1.0, 1.0, 5.0, 5.0};
    private static final double FAR = Double.POSITIVE_INFINITY;
    private static final double NEAR = 1.0e-6;
    private static final double EMPTY = 1.0e-7;
    private static final double ROUND = 1.0e-10;
    private static final double ENOUGH = 0.7;
    private static final int MOST_POINTS = 16;
    private static final int MOST_TURNS = 40;
    private static final int SIZE = 4;

    static final class Body {
        final double[] low = new double[SIZE];
        final double[] high = new double[SIZE];
        final double[][] rows;
        final double[] top = new double[SIZE];
        private final double[][] basis = new double[SIZE][SIZE];
        private final double[] limit = new double[SIZE];
        private final double[] weight = new double[SIZE];
        private final double[][] inverse = new double[SIZE][SIZE];

        Body(double[] box, double[] place, List<double[]> cuts, double pad) {
            for (int i = 0; i < SIZE; i++) {
                low[i] = (i < 2 ? Math.max(box[2 * i], place[2 * i]) : box[2 * i]) - pad;
                high[i] = (i < 2 ? Math.min(box[2 * i + 1], place[2 * i + 1]) : box[2 * i + 1]) + pad;
            }
            rows = cuts.toArray(new double[0][]);
        }

        double furthest(double[] aim) {
            for (int i = 0; i < SIZE; i++) {
                if (low[i] > high[i] + EMPTY) return -FAR;
                boolean up = aim[i] >= 0.0;
                Arrays.fill(basis[i], 0.0);
                basis[i][i] = up ? 1.0 : -1.0;
                limit[i] = up ? high[i] : -low[i];
                weight[i] = Math.abs(aim[i]);
            }
            for (int turn = 0; ; turn++) {
                if (!invert()) break;
                for (int i = 0; i < SIZE; i++) {
                    top[i] = 0.0;
                    for (int k = 0; k < SIZE; k++) top[i] += inverse[i][k] * limit[k];
                }
                if (turn == MOST_TURNS) break;
                double most = EMPTY;
                double[] row = null;
                double end = 0.0;
                for (double[] r : rows) {
                    double over = r[0] * top[0] + r[1] * top[1] + r[2] * top[2] + r[3] * top[3] + r[4];
                    if (over <= most) continue;
                    most = over;
                    row = Arrays.copyOf(r, SIZE);
                    end = -r[4];
                }
                for (int i = 0; i < SIZE; i++) {
                    boolean over = top[i] - high[i] > low[i] - top[i];
                    double by = over ? top[i] - high[i] : low[i] - top[i];
                    if (by <= most) continue;
                    most = by;
                    row = new double[SIZE];
                    row[i] = over ? 1.0 : -1.0;
                    end = over ? high[i] : -low[i];
                }
                if (row == null) break;
                double[] share = new double[SIZE];
                int out = -1;
                double least = FAR;
                for (int k = 0; k < SIZE; k++) {
                    for (int i = 0; i < SIZE; i++) share[k] += row[i] * inverse[i][k];
                    if (share[k] <= 1.0e-9 || weight[k] / share[k] >= least) continue;
                    least = weight[k] / share[k];
                    out = k;
                }
                if (out < 0) {
                    if (empty(row, end, share)) return -FAR;
                    break;
                }
                for (int k = 0; k < SIZE; k++) weight[k] = Math.max(0.0, weight[k] - least * share[k]);
                basis[out] = row;
                limit[out] = end;
                weight[out] = least;
            }
            return bound(aim);
        }

        private boolean empty(double[] row, double end, double[] share) {
            double sum = end;
            double[] left = row.clone();
            for (int k = 0; k < SIZE; k++) {
                double by = Math.max(0.0, -share[k]);
                sum += by * limit[k];
                for (int i = 0; i < SIZE; i++) left[i] += by * basis[k][i];
            }
            for (int i = 0; i < SIZE; i++) sum += Math.max(-left[i] * low[i], -left[i] * high[i]);
            return sum < -EMPTY;
        }

        private double bound(double[] aim) {
            double sum = 0.0;
            double[] left = aim.clone();
            for (int k = 0; k < SIZE; k++) {
                sum += weight[k] * limit[k];
                for (int i = 0; i < SIZE; i++) left[i] -= weight[k] * basis[k][i];
            }
            for (int i = 0; i < SIZE; i++) sum += Math.max(left[i] * low[i], left[i] * high[i]);
            return sum;
        }

        private boolean invert() {
            double[][] a = new double[SIZE][2 * SIZE];
            for (int i = 0; i < SIZE; i++) {
                System.arraycopy(basis[i], 0, a[i], 0, SIZE);
                a[i][SIZE + i] = 1.0;
            }
            if (!eliminate(a, SIZE)) return false;
            for (int i = 0; i < SIZE; i++) System.arraycopy(a[i], SIZE, inverse[i], 0, SIZE);
            return true;
        }
    }

    private ExactLearnHull() {
    }

    static double[] against(List<Body> bodies, double[] s) {
        List<double[]> points = new ArrayList<double[]>();
        double[] share = new double[SIZE + 2];
        double[] now = null;
        double[] best = null;
        double deepest = NEAR;
        double[] aim = new double[SIZE];
        for (int i = 0; i < SIZE; i++) aim[i] = i == 0 ? 1.0 : 0.0;
        for (int round = 0; round < MOST_POINTS; round++) {
            if (now != null) for (int i = 0; i < SIZE; i++) aim[i] = -now[i];
            double size = Math.sqrt(dot(aim, aim));
            if (size < NEAR) return best;
            double[] plain = new double[SIZE];
            for (int i = 0; i < SIZE; i++) plain[i] = aim[i] * SCALE[i];
            double far = -FAR;
            double[] at = null;
            for (Body b : bodies) {
                double reach = b.furthest(plain);
                if (reach <= far) continue;
                far = reach;
                at = b.top.clone();
            }
            if (at == null) return new double[] {0.0, 0.0, 0.0, 0.0, 1.0};
            double here = dot(plain, s);
            double deep = (here - far) / size;
            if (deep > deepest) {
                deepest = deep;
                best = new double[] {plain[0] / size, plain[1] / size, plain[2] / size, plain[3] / size, -far / size - ROUND};
            }
            if (now != null && deep >= ENOUGH * size) return best;
            double[] point = new double[SIZE];
            for (int i = 0; i < SIZE; i++) point[i] = SCALE[i] * (at[i] - s[i]);
            if (now != null && dot(now, point) >= dot(now, now) - 1.0e-12) return best;
            points.add(point);
            share[points.size() - 1] = points.size() == 1 ? 1.0 : 0.0;
            now = nearest(points, share);
            if (now == null) return best;
        }
        return best;
    }

    private static double[] nearest(List<double[]> points, double[] share) {
        while (true) {
            int n = points.size();
            double[][] a = new double[n + 1][n + 2];
            for (int i = 0; i < n; i++) {
                for (int k = 0; k < n; k++) a[i][k] = dot(points.get(i), points.get(k));
                a[i][i] += 1.0e-13;
                a[i][n] = 1.0;
                a[n][i] = 1.0;
            }
            a[n][n + 1] = 1.0;
            if (!eliminate(a, n + 1)) return null;
            int out = -1;
            double go = 1.0;
            for (int i = 0; i < n; i++) {
                double to = a[i][n + 1];
                if (to > 1.0e-12) continue;
                double way = share[i] <= to ? 0.0 : share[i] / (share[i] - to);
                if (out >= 0 && way >= go) continue;
                go = Math.min(1.0, way);
                out = i;
            }
            for (int i = 0; i < n; i++) share[i] += go * (a[i][n + 1] - share[i]);
            if (out < 0) {
                double[] sum = new double[SIZE];
                for (int k = 0; k < n; k++) for (int i = 0; i < SIZE; i++) sum[i] += share[k] * points.get(k)[i];
                return sum;
            }
            points.remove(out);
            for (int i = out; i < n - 1; i++) share[i] = share[i + 1];
            if (points.isEmpty()) return null;
        }
    }

    private static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3];
    }

    private static boolean eliminate(double[][] a, int n) {
        int width = a[0].length;
        for (int c = 0; c < n; c++) {
            int lead = c;
            for (int i = c + 1; i < n; i++) if (Math.abs(a[i][c]) > Math.abs(a[lead][c])) lead = i;
            if (Math.abs(a[lead][c]) < 1.0e-14) return false;
            double[] swap = a[c];
            a[c] = a[lead];
            a[lead] = swap;
            double by = 1.0 / a[c][c];
            for (int k = c; k < width; k++) a[c][k] *= by;
            for (int i = 0; i < n; i++) {
                double f = a[i][c];
                if (i == c || f == 0.0) continue;
                for (int k = c; k < width; k++) a[i][k] -= f * a[c][k];
            }
        }
        return true;
    }
}
