package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;

final class ShapeQuad {

    private static final int MOST = 40;
    private static final double CENTRE = 0.2;
    private static final double BACK = 0.995;
    private static final double GOOD = Double.parseDouble(System.getProperty("pkc.shapes.good", "1e-6"));
    private static final double TINY = 1.0e-12;

    private final int wide;
    final double[][] hess;
    final double[] pull;
    final double[] x;
    private final double[][] work;
    private final double[] right;
    private final double[] step;
    private int vars;
    int count;
    int turned;
    private double[][] rows = new double[64][];
    private int[] first = new int[64];
    private int[] last = new int[64];
    private double[] bound = new double[64];
    private double[] price = new double[64];
    private double[] slack = new double[64];
    private double[] spare = new double[64];
    double[] dual = new double[64];
    private double[] scale = new double[64];
    private double[] turn = new double[64];
    private double[] drop = new double[64];
    private double[] stiff = new double[64];
    private double[] lean = new double[64];

    ShapeQuad(int wide) {
        this.wide = wide;
        hess = new double[wide][wide];
        pull = new double[wide];
        x = new double[wide];
        work = new double[wide][wide];
        right = new double[wide];
        step = new double[wide];
    }

    void begin(int vars) {
        this.vars = vars;
        count = 0;
        for (int i = 0; i < vars; i++) {
            Arrays.fill(hess[i], 0, vars, 0.0);
            pull[i] = 0.0;
            x[i] = 0.0;
        }
    }

    double[] row(double limit, double worth) {
        if (count == rows.length) {
            int more = 2 * count;
            rows = Arrays.copyOf(rows, more);
            first = Arrays.copyOf(first, more);
            last = Arrays.copyOf(last, more);
            bound = Arrays.copyOf(bound, more);
            price = Arrays.copyOf(price, more);
            slack = Arrays.copyOf(slack, more);
            spare = Arrays.copyOf(spare, more);
            dual = Arrays.copyOf(dual, more);
            turn = Arrays.copyOf(turn, more);
            scale = Arrays.copyOf(scale, more);
            drop = Arrays.copyOf(drop, more);
            stiff = Arrays.copyOf(stiff, more);
            lean = Arrays.copyOf(lean, more);
        }
        if (rows[count] == null) {
            rows[count] = new double[wide];
        } else {
            Arrays.fill(rows[count], 0, vars, 0.0);
        }
        bound[count] = limit;
        price[count] = worth;
        return rows[count++];
    }

    private double along(int k, double[] v) {
        double[] a = rows[k];
        double out = 0.0;
        for (int i = first[k]; i < last[k]; i++) {
            out += a[i] * v[i];
        }
        return out;
    }

    private void prepare() {
        int kept = 0;
        for (int k = 0; k < count; k++) {
            double[] a = rows[k];
            int from = 0;
            while (from < vars && a[from] == 0.0) {
                from++;
            }
            int to = vars;
            while (to > from && a[to - 1] == 0.0) {
                to--;
            }
            double size = 0.0;
            for (int i = from; i < to; i++) {
                size = Math.max(size, Math.abs(a[i]));
            }
            first[k] = from;
            last[k] = to;
            if (size < TINY) {
                last[k] = from;
                size = 1.0;
            }
            for (int i = from; i < to; i++) {
                a[i] /= size;
            }
            scale[k] = size;
            bound[k] /= size;
            price[k] *= size;
            kept++;
        }
        count = kept;
    }

    boolean solve() {
        prepare();
        double gap = 0.0;
        for (int k = 0; k < count; k++) {
            double over = along(k, x) - bound[k];
            double room = Math.max(1.0e-2, 0.1 * Math.abs(over));
            slack[k] = Math.max(over, 0.0) + room;
            spare[k] = slack[k] - over;
            dual[k] = Math.min(0.5 * price[k], 0.1 / spare[k]);
            gap += spare[k] * dual[k] + slack[k] * (price[k] - dual[k]);
        }
        double mean = count == 0 ? 0.0 : gap / (2 * count);
        double centre = CENTRE;
        for (int turns = 0; turns < MOST; turns++) {
            turned = turns;
            double aim = centre * mean;
            double off = gradient();
            if (mean < GOOD && off < 100.0 * GOOD) {
                return true;
            }
            for (int i = 0; i < vars; i++) {
                System.arraycopy(hess[i], 0, work[i], 0, i + 1);
            }
            for (int k = 0; k < count; k++) {
                double low = price[k] - dual[k];
                stiff[k] = 1.0 / (slack[k] / low + spare[k] / dual[k]);
                lean[k] = aim / low - slack[k] - aim / dual[k] + spare[k];
                add(rows[k], first[k], last[k], stiff[k], stiff[k] * lean[k]);
            }
            if (!factor()) {
                return false;
            }
            double length = 1.0;
            for (int k = 0; k < count; k++) {
                turn[k] = stiff[k] * (along(k, step) - lean[k]);
                double low = price[k] - dual[k];
                double less = (aim - spare[k] * dual[k] - spare[k] * turn[k]) / dual[k];
                double more = (aim - slack[k] * low + slack[k] * turn[k]) / low;
                drop[k] = less;
                lean[k] = more;
                length = reach(length, spare[k], less);
                length = reach(length, slack[k], more);
                length = reach(length, dual[k], turn[k]);
                length = reach(length, low, -turn[k]);
            }
            for (int i = 0; i < vars; i++) {
                x[i] += length * step[i];
            }
            gap = 0.0;
            for (int k = 0; k < count; k++) {
                spare[k] += length * drop[k];
                slack[k] += length * lean[k];
                dual[k] += length * turn[k];
                gap += spare[k] * dual[k] + slack[k] * (price[k] - dual[k]);
            }
            mean = count == 0 ? 0.0 : gap / (2 * count);
            centre = length > 0.95 ? 0.03 : length > 0.7 ? 0.15 : 0.4;
        }
        return mean < 1.0e-4;
    }

    private double reach(double length, double at, double way) {
        return way < 0.0 && at + length * way < (1.0 - BACK) * at ? -BACK * at / way : length;
    }

    private double gradient() {
        for (int i = 0; i < vars; i++) {
            double sum = pull[i];
            double[] h = hess[i];
            for (int j = 0; j < vars; j++) {
                sum += (j <= i ? h[j] : hess[j][i]) * x[j];
            }
            right[i] = -sum;
        }
        for (int k = 0; k < count; k++) {
            double[] a = rows[k];
            double w = dual[k];
            for (int i = first[k]; i < last[k]; i++) {
                right[i] -= w * a[i];
            }
        }
        double off = 0.0;
        for (int i = 0; i < vars; i++) {
            off = Math.max(off, Math.abs(right[i]));
        }
        return off;
    }

    private void add(double[] a, int from, int to, double weight, double shift) {
        for (int i = from; i < to; i++) {
            double w = weight * a[i];
            right[i] += shift * a[i];
            if (w == 0.0) {
                continue;
            }
            double[] m = work[i];
            for (int j = from; j <= i; j++) {
                m[j] += w * a[j];
            }
        }
    }

    private boolean factor() {
        for (int i = 0; i < vars; i++) {
            double[] a = work[i];
            for (int j = 0; j <= i; j++) {
                double[] b = work[j];
                double sum = a[j];
                for (int k = 0; k < j; k++) {
                    sum -= a[k] * b[k];
                }
                if (i == j) {
                    if (!(sum > 0.0)) {
                        return false;
                    }
                    a[i] = Math.sqrt(sum);
                } else {
                    a[j] = sum / b[j];
                }
            }
        }
        for (int i = 0; i < vars; i++) {
            double sum = right[i];
            double[] a = work[i];
            for (int k = 0; k < i; k++) {
                sum -= a[k] * step[k];
            }
            step[i] = sum / a[i];
        }
        for (int i = vars - 1; i >= 0; i--) {
            step[i] /= work[i][i];
            double s = step[i];
            double[] a = work[i];
            for (int k = 0; k < i; k++) {
                step[k] -= a[k] * s;
            }
        }
        return true;
    }

    double pays(int k) {
        return last[k] == first[k] ? 0.0 : dual[k] / scale[k];
    }
}
