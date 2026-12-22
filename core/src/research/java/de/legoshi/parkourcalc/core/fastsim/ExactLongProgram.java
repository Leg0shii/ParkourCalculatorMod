package de.legoshi.parkourcalc.core.fastsim;

import java.util.Arrays;

final class ExactLongProgram {

    private static final double TINY = 1.0e-10;
    private static final double PIVOT = 1.0e-7;
    private static final double GIVE = 1.0e-10;
    private static final int PATIENCE = 2000;

    final int m;
    int n;
    double[][] column;
    double[] cost;
    private final double[][] body;
    private final double[][] inverse;
    private final double[] right;
    private final int[] base;
    private double[] red;
    private final double[] price;
    int turns;

    ExactLongProgram(int m, int room) {
        this.m = m;
        column = new double[room][];
        cost = new double[room];
        body = new double[m][room];
        inverse = new double[m][m];
        right = new double[m];
        base = new int[m];
        red = new double[room];
        price = new double[m];
    }

    ExactLongProgram copy() {
        ExactLongProgram o = new ExactLongProgram(m, n + 2 * m);
        o.n = n;
        System.arraycopy(column, 0, o.column, 0, n);
        System.arraycopy(cost, 0, o.cost, 0, n);
        for (int r = 0; r < m; r++) {
            System.arraycopy(body[r], 0, o.body[r], 0, n);
            System.arraycopy(inverse[r], 0, o.inverse[r], 0, m);
        }
        System.arraycopy(right, 0, o.right, 0, m);
        System.arraycopy(base, 0, o.base, 0, m);
        System.arraycopy(red, 0, o.red, 0, n);
        System.arraycopy(price, 0, o.price, 0, m);
        o.turns = turns;
        return o;
    }

    private void room() {
        if (n < cost.length) return;
        int more = 2 * n + 16;
        column = Arrays.copyOf(column, more);
        cost = Arrays.copyOf(cost, more);
        red = Arrays.copyOf(red, more);
        for (int r = 0; r < m; r++) body[r] = Arrays.copyOf(body[r], more);
    }

    void put(double[] own, double value) {
        room();
        column[n] = own;
        cost[n++] = value;
    }

    void add(double[] own, double value) {
        put(own, value);
        int c = n - 1;
        double left = value;
        for (int r = 0; r < m; r++) {
            left += price[r] * own[r];
            double sum = 0.0;
            for (int k = 0; k < m; k++) sum += inverse[r][k] * own[k];
            body[r][c] = sum;
        }
        red[c] = left;
    }

    boolean start(int one) {
        for (int r = 0; r < m; r++) {
            Arrays.fill(inverse[r], 0.0);
            inverse[r][r] = 1.0;
            right[r] = r == one ? 1.0 : 0.0;
            base[r] = -1 - r;
            for (int c = 0; c < n; c++) body[r][c] = column[c][r];
        }
        Arrays.fill(red, 0, n, 0.0);
        Arrays.fill(price, 0.0);
        for (int r = 0; r < m; r++) for (int c = 0; c < n; c++) red[c] -= body[r][c];
        if (!run()) return false;
        double missing = 0.0;
        for (int r = 0; r < m; r++) if (base[r] < 0) missing += Math.abs(right[r]);
        if (missing > 1.0e-6) return false;
        for (int r = 0; r < m; r++) {
            if (base[r] >= 0) continue;
            int best = -1;
            for (int c = 0; c < n; c++) if (Math.abs(body[r][c]) > PIVOT && (best < 0 || Math.abs(body[r][c]) > Math.abs(body[r][best]))) best = c;
            if (best >= 0) turn(r, best);
        }
        return again();
    }

    boolean again() {
        System.arraycopy(cost, 0, red, 0, n);
        Arrays.fill(price, 0.0);
        for (int r = 0; r < m; r++) {
            if (base[r] < 0) continue;
            double share = cost[base[r]];
            if (share == 0.0) continue;
            double[] own = body[r];
            for (int c = 0; c < n; c++) red[c] -= share * own[c];
            for (int k = 0; k < m; k++) price[k] -= share * inverse[r][k];
        }
        return run();
    }

    boolean run() {
        boolean[] shut = null;
        for (int step = 0; step < PATIENCE; step++) {
            int in = -1;
            boolean careful = step > PATIENCE / 2;
            for (int c = 0; c < n; c++) {
                if (red[c] >= -TINY || in >= 0 && red[c] >= red[in] || shut != null && shut[c]) continue;
                in = c;
                if (careful) break;
            }
            if (in < 0) return true;
            double least = Double.POSITIVE_INFINITY;
            for (int r = 0; r < m; r++) if (body[r][in] > PIVOT) least = Math.min(least, (Math.max(0.0, right[r]) + GIVE) / body[r][in]);
            int out = -1;
            for (int r = 0; r < m; r++) {
                if (body[r][in] <= PIVOT || Math.max(0.0, right[r]) / body[r][in] > least) continue;
                if (out < 0 || (careful ? base[r] < base[out] : body[r][in] > body[out][in])) out = r;
            }
            if (out < 0) {
                if (shut == null) shut = new boolean[n];
                shut[in] = true;
                continue;
            }
            turn(out, in);
        }
        return false;
    }

    private void turn(int out, int in) {
        turns++;
        double[] own = body[out];
        double[] back = inverse[out];
        double share = 1.0 / own[in];
        for (int c = 0; c < n; c++) own[c] *= share;
        for (int k = 0; k < m; k++) back[k] *= share;
        right[out] *= share;
        own[in] = 1.0;
        for (int r = 0; r < m; r++) {
            if (r == out) continue;
            double times = body[r][in];
            if (times == 0.0) continue;
            take(body[r], own, times, n);
            take(inverse[r], back, times, m);
            right[r] -= times * right[out];
            body[r][in] = 0.0;
        }
        double times = red[in];
        take(red, own, times, n);
        take(price, back, times, m);
        red[in] = 0.0;
        base[out] = in;
    }

    private static void take(double[] a, double[] b, double times, int n) {
        for (int c = 0; c < n; c++) a[c] -= times * b[c];
    }

    double[] shares() {
        double[] out = new double[n];
        for (int r = 0; r < m; r++) if (base[r] >= 0) out[base[r]] = Math.max(0.0, right[r]);
        return out;
    }

    double[] prices() {
        double[] out = new double[m];
        for (int r = 0; r < m; r++) out[r] = -price[r];
        return out;
    }
}
