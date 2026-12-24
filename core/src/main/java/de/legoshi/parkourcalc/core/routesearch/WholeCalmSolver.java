package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;

final class WholeCalmSolver extends WholeCalmBand {

    static final int STILL = 2;
    private static final int S = 7;
    private static final int U = 7;
    private static final int WIDE = 8;
    private static final double LEAST = 1.0e-9;
    private static final double STEP = 25.0;
    private static final double[] LEAN = {1.0, -1.0};
    private static final double[] BEND = {1.0, -2.0, 1.0};
    private static final double[] JOLT = {1.0, -3.0, 3.0, -1.0};

    static final class Weights {
        double travel = 1.0 / 400.0;
        double square = 0.0004;
        double heavy = 0.03;
        double heavyFrom = 30.0;
        double most = 0.33;
        double mostFrom = 60.0;
        double change = 0.03;
        double changeSquare = 0.0008;
        double jolt = 0.01;
        double away = 0.02;
        double awayFrom = 50.0;
        double eps = 0.5;
    }

    final double from;
    final double came;
    Weights weights = new Weights();
    double[] yaw;
    int[] set;
    int[] way;
    int[] rise;
    double[] least;

    private final double[] headed;
    private final double[][] gain;
    private final double[] base;
    private final double[] step;
    private final double[] kept;
    private final double[] h = new double[WIDE * WIDE];
    private final double[] g = new double[WIDE];
    private final double[] pm = new double[S * WIDE];
    private final double[] p = new double[S * S];
    private final double[] q = new double[S];

    WholeCalmSolver(PlanCalmModel model, double from, double came) {
        super(model, KINDS + 2);
        this.from = from;
        this.came = came;
        headed = new double[n];
        gain = new double[S][n];
        base = new double[n];
        step = new double[n];
        kept = new double[n];
        way = new int[n];
        rise = new int[n];
        least = new double[n];
    }

    boolean solve(double[] yaw, int[] set, Pace pace) {
        this.yaw = yaw;
        this.set = set;
        model.run(yaw, set, path);
        return solve(pace);
    }

    private double turn(int t) {
        return t < 0 ? came : yaw[t] - (t == 0 ? from : yaw[t - 1]);
    }

    @Override
    int extra() {
        return 2 * n;
    }

    @Override
    void measure() {
        System.arraycopy(path.miss, 0, miss, 0, model.count);
        for (int t = 0; t < n; t++) {
            double d = turn(t);
            int k = model.count + 2 * t;
            miss[k] = way[t] == 1 || way[t] == -1 ? least[t] - way[t] * d : -1.0;
            miss[k + 1] = rise[t] != 0 ? -rise[t] * (d - turn(t - 1)) : -1.0;
        }
    }

    @Override
    boolean idle(int k) {
        int at = k - model.count;
        return at >= 0 && ((at & 1) == 0 ? way[at / 2] == 0 || way[at / 2] == STILL : rise[at / 2] == 0);
    }

    @Override
    int slotOf(int k) {
        return k < model.count ? slot(model.kind[k], model.axis[k]) : ((k - model.count) & 1) == 0 ? TURN : CHANGE;
    }

    @Override
    int tickOf(int k) {
        return k < model.count ? model.tick[k] : (k - model.count) / 2;
    }

    @Override
    double signOf(int k) {
        int at = k - model.count;
        return at < 0 ? model.sign[k] : (at & 1) == 0 ? -way[at / 2] : -rise[at / 2];
    }

    @Override
    double most() {
        return STEP;
    }

    @Override
    void keep() {
        System.arraycopy(yaw, 0, kept, 0, n);
    }

    @Override
    void step(double share) {
        for (int t = 0; t < n; t++) {
            yaw[t] = kept[t] + share * step[t];
        }
        model.run(yaw, set, path);
    }

    @Override
    void turned() {
        for (int t = 0; t < n; t++) {
            headed[t] = RouteStyle.heading(path.place, t);
        }
    }

    @Override
    double slope() {
        Weights w = weights;
        double sum = 0.0;
        for (int t = 0; t < n; t++) {
            double d = turn(t);
            double before = turn(t - 1);
            double older = t == 0 ? came : turn(t - 2);
            double c = d - before;
            double j = c - before + older;
            double size = Math.abs(d);
            double d0 = act[TURN][t];
            double d1 = act[CHANGE][t];
            double d2 = d1 - (t < 1 ? 0.0 : act[TURN][t - 1]) + (t < 2 ? 0.0 : act[TURN][t - 2]);
            double q0 = 2.0 * w.square + w.travel / soft(d, w.eps) + (size > w.heavyFrom ? w.heavy / size : 0.0) + (size > w.mostFrom ? w.most / size : 0.0);
            sum += q0 * d * d0;
            sum += t > 0 || came != 0.0 ? (2.0 * w.changeSquare + w.change / soft(c, w.eps)) * c * d1 : 0.0;
            sum += t > 1 ? w.jolt / soft(j, w.eps) * j * d2 : 0.0;
            double off = PlanCalm.wrap(yaw[t] - headed[t]);
            sum += Math.abs(off) > w.awayFrom ? w.away * Math.signum(off) * step[t] : 0.0;
        }
        return sum;
    }

    private static double soft(double a, double eps) {
        return Math.sqrt(a * a + eps * eps);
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
            double leanX = -RAD * path.thrust[1][t];
            double leanZ = RAD * path.thrust[0][t];
            gains(t);
            for (int r = 0; r < S; r++) {
                int o = r * S;
                int m = r * WIDE;
                double sum = p[o + 4];
                for (int i = 0; i < 2; i++) {
                    double lift = onto[i] * p[o + 2 * i] + fast[i] * p[o + 2 * i + 1];
                    pm[m + 2 * i] = model.hit[i][t] != 0 ? 0.0 : p[o + 2 * i];
                    pm[m + 2 * i + 1] = path.keeps[i][t] ? lift : 0.0;
                    sum += (i == 0 ? leanX : leanZ) * lift;
                }
                pm[m + 4] = p[o + 5];
                pm[m + 5] = p[o + 6];
                pm[m + 6] = 0.0;
                pm[m + U] = sum;
            }
            for (int c = 0; c < WIDE; c++) {
                double sum = pm[4 * WIDE + c];
                for (int i = 0; i < 2; i++) {
                    double lift = onto[i] * pm[2 * i * WIDE + c] + fast[i] * pm[(2 * i + 1) * WIDE + c];
                    h[2 * i * WIDE + c] = model.hit[i][t] != 0 ? 0.0 : pm[2 * i * WIDE + c];
                    h[(2 * i + 1) * WIDE + c] = path.keeps[i][t] ? lift : 0.0;
                    sum += (i == 0 ? leanX : leanZ) * lift;
                }
                h[4 * WIDE + c] = pm[5 * WIDE + c];
                h[5 * WIDE + c] = pm[6 * WIDE + c];
                h[6 * WIDE + c] = 0.0;
                h[U * WIDE + c] = sum;
            }
            double sum = q[4];
            for (int i = 0; i < 2; i++) {
                double lift = onto[i] * q[2 * i] + fast[i] * q[2 * i + 1];
                g[2 * i] = model.hit[i][t] != 0 ? 0.0 : q[2 * i];
                g[2 * i + 1] = path.keeps[i][t] ? lift : 0.0;
                sum += (i == 0 ? leanX : leanZ) * lift;
            }
            g[4] = q[5];
            g[5] = q[6];
            g[6] = 0.0;
            g[U] = sum;
            onRows(t, 0, h, g, WIDE, U, leanX);
            onRows(t, 1, h, g, WIDE, U, leanZ);
            costs(t);
            double curve = -RAD * RAD * (costate[0][t] * path.thrust[0][t] + costate[1][t] * path.thrust[1][t]);
            h[U * WIDE + U] += Math.max(0.0, curve) + LEAST + damping;
            if (way[t] == STILL) {
                pin(t, -turn(t));
            } else {
                reduce(t);
            }
        }
    }

    private void costs(int t) {
        Weights w = weights;
        double d = turn(t);
        double before = turn(t - 1);
        double older = t == 0 ? came : turn(t - 2);
        double size = Math.abs(d);
        double q0 = 2.0 * w.square + w.travel / soft(d, w.eps);
        q0 += size > w.heavyFrom ? w.heavy / size : 0.0;
        q0 += size > w.mostFrom ? w.most / size : 0.0;
        band(LEAN, q0 + hes[TURN][t], q0 * d + gra[TURN][t]);
        double c = d - before;
        double q1 = t > 0 || came != 0.0 ? 2.0 * w.changeSquare + w.change / soft(c, w.eps) : 0.0;
        band(BEND, q1 + hes[CHANGE][t], q1 * c + gra[CHANGE][t]);
        double j = c - before + older;
        double q2 = t > 1 ? w.jolt / soft(j, w.eps) : 0.0;
        band(JOLT, q2, q2 * j);
        double off = PlanCalm.wrap(yaw[t] - headed[t]);
        if (Math.abs(off) > w.awayFrom) {
            double q3 = w.away / soft(off, w.eps);
            h[U * WIDE + U] += q3;
            g[U] += q3 * off;
        }
    }

    private void band(double[] stencil, double d, double r) {
        for (int x = 0; x < stencil.length; x++) {
            int at = x == 0 ? U : 3 + x;
            g[at] += r * stencil[x];
            for (int y = 0; y < stencil.length; y++) {
                h[at * WIDE + (y == 0 ? U : 3 + y)] += d * stencil[x] * stencil[y];
            }
        }
    }

    private void reduce(int t) {
        double inv = 1.0 / h[U * WIDE + U];
        base[t] = -inv * g[U];
        for (int c = 0; c < S; c++) {
            gain[c][t] = -inv * h[U * WIDE + c];
        }
        for (int r = 0; r < S; r++) {
            double by = h[r * WIDE + U];
            q[r] = g[r] + by * base[t];
            for (int c = 0; c <= r; c++) {
                double value = h[r * WIDE + c] + by * gain[c][t];
                p[r * S + c] = value;
                p[c * S + r] = value;
            }
        }
    }

    private void pin(int t, double by) {
        base[t] = by;
        for (int c = 0; c < S; c++) {
            gain[c][t] = c == 4 ? 1.0 : 0.0;
        }
        double both = h[U * WIDE + U];
        for (int r = 0; r < S; r++) {
            double left = h[r * WIDE + U];
            q[r] = g[r] + left * by + (r == 4 ? g[U] + both * by : 0.0);
            for (int c = 0; c < S; c++) {
                p[r * S + c] = h[r * WIDE + c] + (c == 4 ? left : 0.0) + (r == 4 ? h[c * WIDE + U] : 0.0) + (r == 4 && c == 4 ? both : 0.0);
            }
        }
    }

    @Override
    double forward() {
        double[] state = new double[S];
        double most = 0.0;
        for (int t = 0; t < n; t++) {
            double u = base[t];
            for (int c = 0; c < S; c++) {
                u += gain[c][t] * state[c];
            }
            step[t] = u;
            most = Math.max(most, Math.abs(u));
            follow(t, 0, state, -RAD * path.thrust[1][t] * u);
            follow(t, 1, state, RAD * path.thrust[0][t] * u);
            act[TURN][t] = u - state[4];
            act[CHANGE][t] = u - 2.0 * state[4] + state[5];
            state[6] = state[5];
            state[5] = state[4];
            state[4] = u;
        }
        act[0][n] = state[0];
        act[1][n] = state[2];
        return most;
    }

    @Override
    double cost() {
        Weights w = weights;
        double sum = 0.0;
        for (int t = 0; t < n; t++) {
            double d = turn(t);
            double before = turn(t - 1);
            double older = t == 0 ? came : turn(t - 2);
            double size = Math.abs(d);
            sum += w.square * d * d + w.travel * soft(d, w.eps) + w.heavy * Math.max(0.0, size - w.heavyFrom) + w.most * Math.max(0.0, size - w.mostFrom);
            double c = d - before;
            sum += t > 0 || came != 0.0 ? w.changeSquare * c * c + w.change * soft(c, w.eps) : 0.0;
            sum += t > 1 ? w.jolt * soft(c - before + older, w.eps) : 0.0;
            double off = PlanCalm.wrap(yaw[t] - headed[t]);
            sum += Double.isNaN(off) ? 0.0 : w.away * Math.max(0.0, Math.abs(off) - w.awayFrom);
        }
        return sum;
    }
}
