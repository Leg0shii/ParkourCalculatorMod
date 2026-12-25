package de.legoshi.parkourcalc.core.route.far;

import java.util.Arrays;

final class RouteTailDesk {
    long work;
    double[] reach = new double[0];
    double[] reachZ = new double[0];
    double[] curve = new double[0];
    double[] slopes = new double[0];
    int[] at = new int[0];
    int[] axis = new int[0];
    int[] open = new int[0];
    double[] free = new double[0];
    double[] pull = new double[0];
    double[] here = new double[0];
    double[] had = new double[0];
    double[] slope = new double[0];
    double[] step = new double[0];
    double[] qx = new double[0];
    double[] qz = new double[0];
    double[] sizes = new double[0];
    private double[] left = new double[0];
    private double[] out = new double[0];
    private boolean[] rests = new boolean[0];
    private int[] places = new int[0];

    void ticks(int all) {
        int square = all * (all + 1);
        if (reach.length < square) {
            reach = new double[square];
            reachZ = new double[square];
        }
        if (qx.length < all) {
            qx = new double[all];
            qz = new double[all];
            sizes = new double[all];
        }
        bounds(2 * all);
    }

    void bounds(int most) {
        if (at.length >= most) {
            return;
        }
        at = new int[most];
        axis = new int[most];
        open = new int[most];
        free = new double[most];
        pull = new double[most];
        here = new double[most];
        had = new double[most];
        slope = new double[most];
        step = new double[most];
        out = new double[most];
        rests = new boolean[most];
        places = new int[most];
    }

    double[] curve(int size) {
        int square = size * size;
        if (curve.length < square) {
            curve = new double[square + square / 2];
        }
        Arrays.fill(curve, 0, square, 0.0);
        return curve;
    }

    double[] slopes(int size) {
        if (slopes.length < size) {
            slopes = new double[size + size / 2];
        }
        Arrays.fill(slopes, 0, size, 0.0);
        return slopes;
    }

    void aimed(int moving) {
        Arrays.fill(rests, 0, moving, false);
        Arrays.fill(step, 0, moving, 0.0);
        int square = moving * moving;
        if (left.length < square) {
            left = new double[square + square / 2];
        }
        boolean changes = true;
        for (int turn = 0; turn < moving && changes; turn++) {
            int loose = 0;
            for (int i = 0; i < moving; i++) {
                if (!rests[i]) {
                    places[loose++] = i;
                }
            }
            for (int i = 0; i < loose; i++) {
                picked(i, loose, moving);
            }
            solved(left, out, loose);
            changes = false;
            for (int i = 0; i < loose; i++) {
                int k = places[i];
                double was = had[open[k]];
                double next = was + out[i];
                step[k] = out[i];
                if (was != 0.0 && next * was < 0.0 || was == 0.0 && next * slope[k] < 0.0) {
                    rests[k] = true;
                    step[k] = -was;
                    changes = true;
                }
            }
        }
    }

    private void picked(int i, int loose, int moving) {
        int from = places[i];
        double want = slope[from];
        for (int k = 0; k <= i; k++) {
            left[i * loose + k] = curve[from * moving + places[k]];
        }
        for (int k = 0; k < moving; k++) {
            want += rests[k] ? had[open[k]] * curve[Math.max(from, k) * moving + Math.min(from, k)] : 0.0;
        }
        out[i] = want;
    }

    static void solved(double[] curve, double[] out, int size) {
        for (int i = 0; i < size; i++) {
            int row = i * size;
            for (int k = 0; k <= i; k++) {
                int other = k * size;
                double sum = curve[row + k];
                for (int m = 0; m < k; m++) {
                    sum -= curve[row + m] * curve[other + m];
                }
                curve[row + k] = i == k ? Math.sqrt(Math.max(1.0e-12, sum)) : sum / curve[other + k];
            }
        }
        for (int i = 0; i < size; i++) {
            int row = i * size;
            for (int m = 0; m < i; m++) {
                out[i] -= curve[row + m] * out[m];
            }
            out[i] /= curve[row + i];
        }
        for (int i = size - 1; i >= 0; i--) {
            for (int m = i + 1; m < size; m++) {
                out[i] -= curve[m * size + i] * out[m];
            }
            out[i] /= curve[i * size + i];
        }
    }
}
