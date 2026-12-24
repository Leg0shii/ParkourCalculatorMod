package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;

final class ThrustPrices {

    private static final int MOST = 160;
    private static final double GROWS = Double.parseDouble(System.getProperty("pkc.thrust.grows", "3"));
    private static final double SHRINKS = Double.parseDouble(System.getProperty("pkc.thrust.shrinks", "0.5"));
    private static final int ROUNDS = 400;

    private final int rows;
    private final double[][] over = new double[MOST][];
    private final double[] cost = new double[MOST];
    private final double[] share = new double[MOST];
    private final double[] center;
    private final double[] mix;
    private int count;
    private boolean begun;
    private double centerValue = Double.NEGATIVE_INFINITY;
    double reach;
    double hoped;
    final double[] price;

    ThrustPrices(int rows, double reach) {
        this.rows = rows;
        this.reach = reach;
        center = new double[rows];
        price = new double[rows];
        mix = new double[rows];
    }

    void begin(double[] at) {
        System.arraycopy(at, 0, price, 0, rows);
        System.arraycopy(at, 0, center, 0, rows);
    }

    int count() {
        return count;
    }

    double share(int k) {
        return share[k];
    }

    boolean add(double[] excess, double worth) {
        double value = worth;
        for (int r = 0; r < rows; r++) {
            value += price[r] * excess[r];
        }
        boolean better = !begun || value > centerValue + 0.1 * (hoped - centerValue);
        if (better) {
            boolean far = begun && value > centerValue + 0.5 * (hoped - centerValue);
            begun = true;
            centerValue = value;
            System.arraycopy(price, 0, center, 0, rows);
            reach *= far ? GROWS : 1.0;
        } else {
            reach *= SHRINKS;
        }
        if (count < MOST) {
            over[count] = excess.clone();
            cost[count] = worth;
            share[count] = count == 0 ? 1.0 : 0.0;
            count++;
        }
        solve();
        return better;
    }

    void again(int k, double[] excess) {
        System.arraycopy(excess, 0, over[k], 0, rows);
    }

    void settle() {
        double low = Double.POSITIVE_INFINITY;
        for (int k = 0; k < count; k++) {
            double value = cost[k];
            for (int r = 0; r < rows; r++) {
                value += center[r] * over[k][r];
            }
            low = Math.min(low, value);
        }
        centerValue = low - Math.abs(low);
        solve();
    }

    boolean column(double[] excess, double worth) {
        if (count == MOST) {
            return false;
        }
        over[count] = excess.clone();
        cost[count] = worth;
        share[count] = count == 0 ? 1.0 : 0.0;
        count++;
        return true;
    }

    double value() {
        return centerValue;
    }

    private void solve() {
        Arrays.fill(mix, 0.0);
        for (int k = 0; k < count; k++) {
            if (share[k] > 0.0) {
                for (int r = 0; r < rows; r++) {
                    mix[r] += share[k] * over[k][r];
                }
            }
        }
        double[] slope = new double[count];
        for (int round = 0; round < ROUNDS; round++) {
            for (int r = 0; r < rows; r++) {
                price[r] = Math.max(0.0, center[r] + reach * mix[r]);
            }
            int low = 0;
            int high = -1;
            for (int k = 0; k < count; k++) {
                double sum = cost[k];
                double[] excess = over[k];
                for (int r = 0; r < rows; r++) {
                    sum += price[r] * excess[r];
                }
                slope[k] = sum;
                low = sum < slope[low] ? k : low;
                high = share[k] > 0.0 && (high < 0 || sum > slope[high]) ? k : high;
            }
            hoped = slope[low];
            double gap = slope[high] - slope[low];
            if (gap < 1.0e-3 + 1.0e-4 * Math.abs(hoped)) {
                break;
            }
            double bend = 0.0;
            for (int r = 0; r < rows; r++) {
                double d = over[low][r] - over[high][r];
                bend += d * d;
            }
            double step = Math.min(share[high], gap / Math.max(1.0e-12, reach * bend));
            share[low] += step;
            share[high] -= step;
            for (int r = 0; r < rows; r++) {
                mix[r] += step * (over[low][r] - over[high][r]);
            }
        }
    }
}
