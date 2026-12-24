package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.List;

final class ConvexMix {

    private static final int STEPS = 400;
    private static final double TINY = 1.0e-9;

    private final int rows;
    final List<double[]> values = new ArrayList<double[]>();
    private final List<double[][]> pushes = new ArrayList<double[][]>();
    private double[] costs = new double[16];
    private double[] shares = new double[16];
    private final double[] sum;
    final List<double[]> yaws = new ArrayList<double[]>();
    final List<int[]> sets = new ArrayList<int[]>();
    final double[] prices;
    double worth;

    ConvexMix(int rows) {
        this.rows = rows;
        sum = new double[rows];
        prices = new double[rows];
    }

    void add(double cost, double[] value, double[][] push, double[] yaw, int[] set) {
        int j = values.size();
        if (j == costs.length) {
            costs = java.util.Arrays.copyOf(costs, 2 * j);
            shares = java.util.Arrays.copyOf(shares, 2 * j);
        }
        costs[j] = cost;
        shares[j] = j == 0 ? 1.0 : 0.0;
        values.add(value);
        pushes.add(push);
        yaws.add(yaw == null ? null : yaw.clone());
        sets.add(set == null ? null : set.clone());
    }

    int size() {
        return values.size();
    }

    double[][] push(int j) {
        return pushes.get(j);
    }

    ConvexMix only(java.util.function.IntPredicate stays) {
        ConvexMix out = new ConvexMix(rows);
        double all = 0.0;
        for (int j = 0; j < values.size(); j++) {
            if (stays.test(j)) {
                out.add(costs[j], values.get(j), pushes.get(j), yaws.get(j), sets.get(j));
                out.shares[out.size() - 1] = shares[j];
                all += shares[j];
            }
        }
        for (int j = 0; j < out.size(); j++) {
            out.shares[j] = all > 0.0 ? out.shares[j] / all : j == 0 ? 1.0 : 0.0;
        }
        return out;
    }

    int spread(double[][] heft, boolean[] fixed, double least) {
        double[][] middle = middle(heft[0].length);
        int at = -1;
        double most = least;
        for (int t = 0; t < heft[0].length; t++) {
            double sum = 0.0;
            for (int j = 0; j < values.size() && !fixed[t]; j++) {
                for (int i = 0; i < 2 && shares[j] > 0.0; i++) {
                    double off = pushes.get(j)[i][t] - middle[i][t];
                    sum += shares[j] * heft[i][t] * off * off;
                }
            }
            if (sum > most) {
                most = sum;
                at = t;
            }
        }
        return at;
    }

    int pick(double at) {
        double sum = 0.0;
        int last = 0;
        for (int j = 0; j < values.size(); j++) {
            if (shares[j] > 0.0) {
                last = j;
                sum += shares[j];
                if (sum >= at) {
                    return j;
                }
            }
        }
        return last;
    }

    void solve(double strain, double[] center) {
        int count = values.size();
        if (count == 0) {
            System.arraycopy(center, 0, prices, 0, rows);
            worth = Double.POSITIVE_INFINITY;
            return;
        }
        double[] slopes = new double[count];
        for (int step = 0; step < STEPS; step++) {
            total(count);
            for (int k = 0; k < rows; k++) {
                prices[k] = Math.max(0.0, center[k] + strain * sum[k]);
            }
            int low = 0;
            int high = -1;
            for (int j = 0; j < count; j++) {
                slopes[j] = costs[j] + pay(values.get(j));
                if (slopes[j] < slopes[low]) {
                    low = j;
                }
                if (shares[j] > 0.0 && (high < 0 || slopes[j] > slopes[high])) {
                    high = j;
                }
            }
            if (slopes[high] - slopes[low] < 1.0e-3) {
                break;
            }
            double moved = along(values.get(low), values.get(high), costs[low] - costs[high], strain, center, shares[high]);
            shares[low] += moved;
            shares[high] -= moved;
            if (shares[high] < TINY) {
                shares[low] += shares[high];
                shares[high] = 0.0;
            }
        }
        total(count);
        worth = 0.0;
        for (int j = 0; j < count; j++) {
            worth += shares[j] * costs[j];
        }
        for (int k = 0; k < rows; k++) {
            prices[k] = Math.max(0.0, center[k] + strain * sum[k]);
            worth += prices[k] * sum[k];
        }
    }

    private void total(int count) {
        java.util.Arrays.fill(sum, 0.0);
        for (int j = 0; j < count; j++) {
            if (shares[j] > 0.0) {
                double[] value = values.get(j);
                for (int k = 0; k < rows; k++) {
                    sum[k] += shares[j] * value[k];
                }
            }
        }
    }

    private double along(double[] to, double[] from, double gain, double strain, double[] center, double most) {
        double low = 0.0;
        double high = most;
        double at = most;
        for (int turn = 0; turn < 30; turn++) {
            double slope = gain;
            double bend = 0.0;
            for (int k = 0; k < rows; k++) {
                double d = to[k] - from[k];
                double v = sum[k] + center[k] / strain + at * d;
                if (v > 0.0) {
                    slope += strain * v * d;
                    bend += strain * d * d;
                }
            }
            if (Math.abs(slope) < 1.0e-5 || at == most && slope <= 0.0) {
                break;
            }
            if (slope > 0.0) {
                high = at;
            } else {
                low = at;
            }
            double next = bend > 0.0 ? at - slope / bend : Double.NaN;
            at = next > low && next < high ? next : 0.5 * (low + high);
        }
        return at;
    }

    double pay(double[] value) {
        double out = 0.0;
        for (int k = 0; k < rows; k++) {
            if (prices[k] > 0.0) {
                out += prices[k] * value[k];
            }
        }
        return out;
    }

    double share(int j) {
        return shares[j];
    }

    List<Integer> order() {
        List<Integer> out = new ArrayList<Integer>();
        for (int j = 0; j < values.size(); j++) {
            if (shares[j] > 0.0) {
                out.add(j);
            }
        }
        out.sort((a, b) -> Double.compare(shares[b], shares[a]));
        return out;
    }

    double[][] middle(int n) {
        double[][] out = new double[2][n];
        for (int j = 0; j < values.size(); j++) {
            for (int i = 0; i < 2; i++) {
                for (int t = 0; t < n; t++) {
                    out[i][t] += shares[j] * pushes.get(j)[i][t];
                }
            }
        }
        return out;
    }
}
