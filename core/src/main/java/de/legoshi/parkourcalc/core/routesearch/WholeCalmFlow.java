package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;

final class WholeCalmFlow extends WholeCalmBand {

    private static final int S = 8;
    private static final int WIDE = 10;
    private static final double[] LEAN = {1.0, -1.0};
    private static final double[] BEND = {1.0, -2.0, 1.0};
    private static final double LEAST = 1.0e-9;

    double turn = 5.0;
    double bend = 10.0;
    double full = 1.0;
    double loose = 1.0;
    final double[] pull;
    final double[] calm;
    final double[][] aim;

    private final double[] size;
    private final double[] top;
    private final double[] lim;
    private final double[][] flow;
    private final double[][] base;
    private final double[][] gain;
    private final double[][] step;
    private final double[][] kept;
    private final double[] h = new double[WIDE * WIDE];
    private final double[] g = new double[WIDE];
    private final double[] pm = new double[S * WIDE];
    private final double[] p = new double[S * S];
    private final double[] q = new double[S];

    WholeCalmFlow(PlanCalmModel model, PlanCalmModel.Path given) {
        super(model, KINDS);
        size = new double[n];
        top = new double[n];
        lim = new double[n];
        flow = new double[2][n];
        aim = new double[2][n];
        pull = new double[n];
        calm = new double[n];
        Arrays.fill(calm, 1.0);
        base = new double[2][n];
        gain = new double[2 * S][n];
        step = new double[2][n];
        kept = new double[2][n];
        double[] v = new double[2];
        boolean fast = model.sprintsAtStart;
        for (int t = 0; t < n; t++) {
            boolean goes = given.thrust[0][t] != 0.0 || given.thrust[1][t] != 0.0;
            model.thrust(t, 0.0, 0, fast, v);
            double plain = Math.sqrt(v[0] * v[0] + v[1] * v[1]);
            model.thrust(t, 0.0, 1, fast, v);
            fast = model.sprintsAfter(t, 1, fast);
            size[t] = goes ? Math.sqrt(v[0] * v[0] + v[1] * v[1]) : 0.0;
            top[t] = size[t] > 0.0 ? Math.max(1.0, plain / size[t]) : 1.0;
            lim[t] = top[t];
            for (int i = 0; i < 2; i++) {
                flow[i][t] = size[t] > 0.0 ? given.thrust[i][t] / size[t] : t > 0 ? flow[i][t - 1] : i;
            }
        }
        push(path);
    }

    void sizes(PlanCalmModel.Path keyed) {
        for (int t = 0; t < n; t++) {
            size[t] = Math.sqrt(keyed.thrust[0][t] * keyed.thrust[0][t] + keyed.thrust[1][t] * keyed.thrust[1][t]);
            double length = length(t);
            for (int i = 0; i < 2 && length > 0.0; i++) {
                flow[i][t] /= length;
            }
        }
        push(path);
    }

    void toward(PlanCalmModel.Path given, Pace pace) {
        for (int t = 0; t < n; t++) {
            for (int i = 0; i < 2 && size[t] > 0.0; i++) {
                aim[i][t] = given.thrust[i][t] / size[t];
                flow[i][t] = aim[i][t];
            }
        }
        push(path);
        solve(pace);
    }

    @Override
    boolean solve(Pace pace) {
        push(path);
        return super.solve(pace);
    }

    double need(int t) {
        return full * Math.max(0.0, length(t) - lim[t]) / Math.max(1.0e-6, length(t));
    }

    void press(boolean more) {
        for (int t = 0; t < n; t++) {
            lim[t] = more ? Math.max(top[t] - FLOOR, Math.min(top[t], lim[t] - 1.5 * (length(t) - top[t]))) : top[t];
        }
    }

    private void push(PlanCalmModel.Path out) {
        for (int t = 0; t < n; t++) {
            out.thrust[0][t] = size[t] * flow[0][t];
            out.thrust[1][t] = size[t] * flow[1][t];
        }
        model.drive(out);
    }

    boolean smooth(double firmest, double grows, Pace pace) {
        boolean lands = false;
        for (full = 1.0; full <= firmest; full *= grows) {
            lands = solve(pace);
        }
        return lands;
    }

    private static final double FLOOR = Double.parseDouble(System.getProperty("lc.floor", "0.4"));
    int over;

    double offSize() {
        double most = 0.0;
        for (int t = 0; t < n; t++) {
            if (size[t] > 0.0 && length(t) - top[t] > most) {
                most = length(t) - top[t];
                over = t;
            }
        }
        return most;
    }

    private double length(int t) {
        return Math.sqrt(flow[0][t] * flow[0][t] + flow[1][t] * flow[1][t]);
    }

    private double firm(double length, int t) {
        return length < lim[t] ? full * loose : full;
    }

    double x(int t) {
        return flow[0][t];
    }

    double z(int t) {
        return flow[1][t];
    }

    double size(int t) {
        return size[t];
    }

    @Override
    void measure() {
        for (int k = 0; k < rows; k++) {
            miss[k] = path.miss[id[k]];
        }
    }

    @Override
    boolean idle(int k) {
        return false;
    }

    @Override
    int slotOf(int k) {
        return slot(model.kind[k], model.axis[k]);
    }

    @Override
    int tickOf(int k) {
        return model.tick[k];
    }

    @Override
    double signOf(int k) {
        return model.sign[k];
    }

    @Override
    int extra() {
        return 0;
    }

    @Override
    double most() {
        return 0.5;
    }

    @Override
    void keep() {
        System.arraycopy(flow[0], 0, kept[0], 0, n);
        System.arraycopy(flow[1], 0, kept[1], 0, n);
    }

    @Override
    void step(double share) {
        for (int i = 0; i < 2; i++) {
            for (int t = 0; t < n; t++) {
                flow[i][t] = kept[i][t] + share * step[i][t];
            }
        }
        push(path);
    }

    @Override
    void turned() {
    }

    @Override
    double slope() {
        double sum = 0.0;
        for (int t = 0; t < n; t++) {
            double length = Math.max(1.0e-6, length(t));
            for (int i = 0; i < 2; i++) {
                double d = t < 1 ? 0.0 : flow[i][t] - flow[i][t - 1];
                double c = t < 2 ? 0.0 : d - flow[i][t - 1] + flow[i][t - 2];
                double dd = t < 1 ? 0.0 : step[i][t] - step[i][t - 1];
                double dc = t < 2 ? 0.0 : dd - step[i][t - 1] + step[i][t - 2];
                sum += calm[t] * (turn * d * dd + bend * c * dc) + (firm(length, t) * (length - lim[t]) * flow[i][t] / length + pull[t] * (flow[i][t] - aim[i][t])) * step[i][t];
            }
        }
        return sum;
    }

    @Override
    double cost() {
        double sum = 0.0;
        for (int t = 0; t < n; t++) {
            for (int i = 0; i < 2; i++) {
                double d = t < 1 ? 0.0 : flow[i][t] - flow[i][t - 1];
                double c = t < 2 ? 0.0 : d - flow[i][t - 1] + flow[i][t - 2];
                double away = flow[i][t] - aim[i][t];
                sum += calm[t] * (turn * d * d + bend * c * c) + pull[t] * away * away;
            }
            double off = length(t) - lim[t];
            sum += firm(off + lim[t], t) * off * off;
        }
        return 0.5 * sum;
    }

    @Override
    void backward() {
        Arrays.fill(p, 0.0);
        Arrays.fill(q, 0.0);
        for (int i = 0; i < 2; i++) {
            int f = slot(PlanCalmModel.PLACE, i);
            p[2 * i * S + 2 * i] = hes[f][n];
            q[2 * i] = gra[f][n];
        }
        for (int t = n - 1; t >= 0; t--) {
            gains(t);
            for (int r = 0; r < S; r++) {
                int o = r * S;
                int m = r * WIDE;
                for (int i = 0; i < 2; i++) {
                    double lift = onto[i] * p[o + 2 * i] + fast[i] * p[o + 2 * i + 1];
                    pm[m + 2 * i] = model.hit[i][t] != 0 ? 0.0 : p[o + 2 * i];
                    pm[m + 2 * i + 1] = path.keeps[i][t] ? lift : 0.0;
                    pm[m + 4 + i] = p[o + 6 + i];
                    pm[m + 6 + i] = 0.0;
                    pm[m + S + i] = size[t] * lift + p[o + 4 + i];
                }
            }
            for (int c = 0; c < WIDE; c++) {
                for (int i = 0; i < 2; i++) {
                    double lift = onto[i] * pm[2 * i * WIDE + c] + fast[i] * pm[(2 * i + 1) * WIDE + c];
                    h[2 * i * WIDE + c] = model.hit[i][t] != 0 ? 0.0 : pm[2 * i * WIDE + c];
                    h[(2 * i + 1) * WIDE + c] = path.keeps[i][t] ? lift : 0.0;
                    h[(4 + i) * WIDE + c] = pm[(6 + i) * WIDE + c];
                    h[(6 + i) * WIDE + c] = 0.0;
                    h[(S + i) * WIDE + c] = size[t] * lift + pm[(4 + i) * WIDE + c];
                }
            }
            for (int i = 0; i < 2; i++) {
                double lift = onto[i] * q[2 * i] + fast[i] * q[2 * i + 1];
                g[2 * i] = model.hit[i][t] != 0 ? 0.0 : q[2 * i];
                g[2 * i + 1] = path.keeps[i][t] ? lift : 0.0;
                g[4 + i] = q[6 + i];
                g[6 + i] = 0.0;
                g[S + i] = size[t] * lift + q[4 + i];
            }
            for (int i = 0; i < 2; i++) {
                onRows(t, i, h, g, WIDE, S + i, size[t]);
                smooths(t, i);
            }
            sized(t);
            reduce(t);
        }
    }

    private void smooths(int t, int i) {
        double d = t < 1 ? 0.0 : flow[i][t] - flow[i][t - 1];
        double c = t < 2 ? 0.0 : d - flow[i][t - 1] + flow[i][t - 2];
        if (t >= 1) {
            band(i, LEAN, calm[t] * turn, calm[t] * turn * d);
        }
        if (t >= 2) {
            band(i, BEND, calm[t] * bend, calm[t] * bend * c);
        }
    }

    private void band(int i, double[] stencil, double d, double r) {
        for (int x = 0; x < stencil.length; x++) {
            int at = x == 0 ? S + i : 2 + 2 * x + i;
            g[at] += r * stencil[x];
            for (int y = 0; y < stencil.length; y++) {
                h[at * WIDE + (y == 0 ? S + i : 2 + 2 * y + i)] += d * stencil[x] * stencil[y];
            }
        }
    }

    private void sized(int t) {
        double length = Math.max(1.0e-6, length(t));
        double x = flow[0][t] / length;
        double z = flow[1][t] / length;
        double off = length - lim[t];
        double full = firm(length, t);
        g[S] += full * off * x + pull[t] * (flow[0][t] - aim[0][t]);
        g[S + 1] += full * off * z + pull[t] * (flow[1][t] - aim[1][t]);
        double side = off > 0.0 ? full * off / length : 0.0;
        h[S * WIDE + S] += full * x * x + side * z * z + LEAST + damping + pull[t];
        h[S * WIDE + S + 1] += (full - side) * x * z;
        h[(S + 1) * WIDE + S] += (full - side) * x * z;
        h[(S + 1) * WIDE + S + 1] += full * z * z + side * x * x + LEAST + damping + pull[t];
    }

    private void reduce(int t) {
        double a = h[S * WIDE + S];
        double b = h[S * WIDE + S + 1];
        double d = h[(S + 1) * WIDE + S + 1];
        double det = a * d - b * b;
        double xx = -d / det;
        double xz = b / det;
        double zz = -a / det;
        base[0][t] = xx * g[S] + xz * g[S + 1];
        base[1][t] = xz * g[S] + zz * g[S + 1];
        for (int c = 0; c < S; c++) {
            double u = h[S * WIDE + c];
            double v = h[(S + 1) * WIDE + c];
            gain[c][t] = xx * u + xz * v;
            gain[S + c][t] = xz * u + zz * v;
        }
        for (int r = 0; r < S; r++) {
            double u = h[r * WIDE + S];
            double v = h[r * WIDE + S + 1];
            q[r] = g[r] + u * base[0][t] + v * base[1][t];
            for (int c = 0; c <= r; c++) {
                double value = h[r * WIDE + c] + u * gain[c][t] + v * gain[S + c][t];
                p[r * S + c] = value;
                p[c * S + r] = value;
            }
        }
    }

    @Override
    double forward() {
        double[] state = new double[S];
        double most = 0.0;
        for (int t = 0; t < n; t++) {
            double u = base[0][t];
            double v = base[1][t];
            for (int c = 0; c < S; c++) {
                u += gain[c][t] * state[c];
                v += gain[S + c][t] * state[c];
            }
            step[0][t] = u;
            step[1][t] = v;
            most = Math.max(most, Math.max(Math.abs(u), Math.abs(v)));
            follow(t, 0, state, size[t] * u);
            follow(t, 1, state, size[t] * v);
            state[6] = state[4];
            state[7] = state[5];
            state[4] = u;
            state[5] = v;
        }
        act[0][n] = state[0];
        act[1][n] = state[2];
        return most;
    }
}
