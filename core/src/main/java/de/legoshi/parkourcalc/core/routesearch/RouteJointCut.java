package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;

final class RouteJointCut {

    static final double OUT = -1.0e30;

    final int[][] legs;
    final double[][][] value;
    final double[] later;
    int shapes;
    boolean guess;
    RouteJointCut own;
    double[][] prices;

    RouteJointCut(int[][] legs, double[][][] value) {
        this.legs = legs;
        this.value = value;
        later = new double[legs.length];
        for (int s = legs.length - 2; s >= 0; s--) {
            double most = OUT;
            for (double[] own : value[s + 1]) {
                for (double v : own) {
                    most = Math.max(most, v);
                }
            }
            later[s] = later[s + 1] + most;
        }
    }

    RouteJointCut(int[] row, int[] least, int[] most) {
        this(slots(row), boxes(row.length, least, most));
    }

    private static int[][] slots(int[] row) {
        int[][] out = new int[row.length][];
        for (int i = 0; i < out.length; i++) {
            out[i] = new int[]{row[i]};
        }
        return out;
    }

    private static double[][][] boxes(int slots, int[] least, int[] most) {
        double[][][] out = new double[slots][1][];
        out[0][0] = new double[]{1.5 - slots};
        for (int i = 1; i < slots; i++) {
            out[i][0] = new double[most[i - 1]];
            Arrays.fill(out[i][0], OUT);
            Arrays.fill(out[i][0], least[i - 1] - 1, most[i - 1], 1.0);
        }
        return out;
    }

    int at(int slot, int leg) {
        int[] ids = legs[slot];
        for (int i = 0; i < ids.length; i++) {
            if (ids[i] == leg) {
                return i;
            }
        }
        return -1;
    }

    double value(int slot, int k, int count) {
        double[] own = value[slot][k];
        int at = slot == 0 ? 0 : count - 1;
        return at < own.length ? own[at] : OUT;
    }

    boolean forbids(RouteJointPool.Leg[] row, int[] counts, int last) {
        int from = last - legs.length + 1;
        if (from < 0) {
            return false;
        }
        double sum = 0.0;
        for (int i = 0; i < legs.length; i++) {
            int k = at(i, row[from + i].id);
            sum += k < 0 ? OUT : value(i, k, i == 0 ? 0 : counts[from + i - 1]);
            if (sum + later[i] <= 0.0) {
                return false;
            }
        }
        return true;
    }

    boolean forbids(RouteJointPool.Row row) {
        for (int i = legs.length - 1; i < row.legs.length; i++) {
            if (forbids(row.legs, row.counts, i)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public String toString() {
        return " legs " + Arrays.deepToString(legs) + " value " + Arrays.deepToString(value);
    }
}
