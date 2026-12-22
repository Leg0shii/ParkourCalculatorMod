package de.legoshi.parkourcalc.core.fastsim;

import java.util.Arrays;

final class ExactCheckRows {

    static final double NOTHING = Double.NEGATIVE_INFINITY;
    static final double NONE = 1.0e8;
    private static final double EPS = 1.0e-11;

    final double[] n;
    final double[] h;
    private final int[] unit = new int[8];
    final double[] at = new double[4];
    private final double[][] inverse = new double[4][4];
    private final int[] basis = new int[4];
    private final double[] weight = new double[4];

    ExactCheckRows(double[] directions, double[] values, double[]... boxes) {
        int own = 0;
        for (double v : values) if (v < NONE) own++;
        n = new double[4 * (own + 8 * boxes.length)];
        h = new double[own + 8 * boxes.length];
        int m = 0;
        for (int j = 0; j < values.length; j++) {
            if (values[j] >= NONE) continue;
            System.arraycopy(directions, 4 * j, n, 4 * m, 4);
            h[m++] = values[j];
        }
        for (double[] box : boxes) {
            for (int i = 0; i < 8; i++, m++) {
                n[4 * m + i / 2] = i % 2 == 0 ? -1.0 : 1.0;
                h[m] = i % 2 == 0 ? -box[i] : box[i];
            }
        }
        Arrays.fill(unit, -1);
        for (int j = 0; j < m; j++) {
            for (int i = 0; i < 8; i++) {
                double sign = i % 2 == 0 ? -1.0 : 1.0;
                boolean one = true;
                for (int d = 0; d < 4; d++) one &= n[4 * j + d] == (d == i / 2 ? sign : 0.0);
                if (one && (unit[i] < 0 || h[j] < h[unit[i]])) unit[i] = j;
            }
        }
        for (int u : unit) if (u < 0) throw new IllegalStateException("no row for an axis");
    }

    double high(int d) {
        return h[unit[2 * d + 1]];
    }

    double low(int d) {
        return -h[unit[2 * d]];
    }

    double most(double c0, double c1, double c2, double c3, double enough) {
        double[] c = {c0, c1, c2, c3};
        for (int i = 0; i < 4; i++) {
            Arrays.fill(inverse[i], 0.0);
            boolean up = c[i] >= 0.0;
            basis[i] = unit[2 * i + (up ? 1 : 0)];
            inverse[i][i] = up ? 1.0 : -1.0;
            weight[i] = Math.abs(c[i]);
        }
        for (int round = 0; round < 200; round++) {
            double value = 0.0;
            for (int i = 0; i < 4; i++) value += weight[i] * h[basis[i]];
            for (int d = 0; d < 4; d++) {
                double s = 0.0;
                for (int i = 0; i < 4; i++) s += inverse[d][i] * h[basis[i]];
                at[d] = s;
            }
            if (value <= enough) return value;
            int enter = -1;
            double worst = EPS;
            for (int j = 0; j < h.length; j++) {
                int o = 4 * j;
                double over = n[o] * at[0] + n[o + 1] * at[1] + n[o + 2] * at[2] + n[o + 3] * at[3] - h[j];
                if (over > worst) {
                    worst = over;
                    enter = j;
                }
            }
            if (enter < 0) return value;
            double[] share = new double[4];
            for (int i = 0; i < 4; i++) for (int d = 0; d < 4; d++) share[i] += n[4 * enter + d] * inverse[d][i];
            int leave = -1;
            double least = Double.POSITIVE_INFINITY;
            for (int i = 0; i < 4; i++) {
                if (share[i] <= 1.0e-9) continue;
                double ratio = weight[i] / share[i];
                if (ratio < least) {
                    least = ratio;
                    leave = i;
                }
            }
            if (leave < 0) return worst > 1.0e-7 ? NOTHING : value;
            for (int i = 0; i < 4; i++) weight[i] = i == leave ? least : Math.max(0.0, weight[i] - least * share[i]);
            basis[leave] = enter;
            for (int d = 0; d < 4; d++) {
                double pivot = inverse[d][leave] / share[leave];
                for (int i = 0; i < 4; i++) inverse[d][i] = i == leave ? pivot : inverse[d][i] - pivot * share[i];
            }
        }
        double value = 0.0;
        for (int i = 0; i < 4; i++) value += weight[i] * h[basis[i]];
        return value;
    }
}
