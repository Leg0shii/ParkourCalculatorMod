package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;

final class ShapeFit {

    private static final int MOST = 40;
    private static final double CENTRE = 0.2;
    private static final double BACK = 0.995;
    private static final double GOOD = 1.0e-6;
    private static final int W = 9;
    private static final int X = 0;
    private static final int Y = 4;
    private static final int D = 5;
    private static final int U = 6;
    private static final int F = 7;
    private static final int ONE = 8;

    private final int n;
    final double[][] along;
    final double[][] thrust;
    final double[][] keeps;
    final double[][] swings;
    final double[][] placeShare;
    final double[][] speedShare;
    final boolean[] turns;
    final boolean[] flicks;
    final double[] square;
    final double[] pull;
    final double[] jerk;
    final double[] bend;
    final double[] lean;
    final double[] turned;
    final double[] flicked;
    int begin;
    int end;
    double stays;

    int count;
    int rounds;
    private int last;
    private int size = 256;
    private int[] stage = new int[size];
    private int[] next = new int[size];
    private int[] axis = new int[size];
    private double[] onPlace = new double[size];
    private double[] onSpeed = new double[size];
    private double[] onSwing = new double[size];
    private double[] onYaw = new double[size];
    private double[] onBefore = new double[size];
    private double[] onTurn = new double[size];
    private double[] bound = new double[size];
    private double[] price = new double[size];
    private double[] slack = new double[size];
    private double[] spare = new double[size];
    private double[] dual = new double[size];
    private double[] value = new double[size];
    private double[] turn = new double[size];
    private double[] drop = new double[size];
    private double[] rise = new double[size];
    private double[] stiff = new double[size];
    private double[] shift = new double[size];
    private double[] ahead = new double[size];
    private final int[] head;

    private final double[][] state;
    private final double[][] gainTurn;
    private final double[][] gainFlick;
    private final double[] newTurn;
    private final double[] newFlick;
    private final double[] p = new double[6 * 7];
    private final double[] m = new double[6 * W];
    private final double[] h = new double[8 * W];
    private final double[] a = new double[8];
    private final double[] tail = new double[10];

    ShapeFit(int n) {
        this.n = n;
        along = new double[2][n + 1];
        thrust = new double[2][n + 1];
        keeps = new double[2][n + 1];
        swings = new double[2][n + 1];
        placeShare = new double[2][n + 1];
        speedShare = new double[2][n + 1];
        turns = new boolean[n + 1];
        flicks = new boolean[n + 1];
        square = new double[n + 1];
        pull = new double[n + 1];
        jerk = new double[n + 1];
        bend = new double[n + 1];
        lean = new double[n + 1];
        turned = new double[n + 1];
        flicked = new double[n + 1];
        head = new int[n + 2];
        state = new double[n + 2][6];
        gainTurn = new double[n + 1][W];
        gainFlick = new double[n + 1][W];
        newTurn = new double[n + 1];
        newFlick = new double[n + 1];
    }

    void begin(int from, int until) {
        begin = from;
        end = until;
        count = 0;
        last = until;
        Arrays.fill(head, -1);
    }

    int row(int at, int side, double place, double speed, double swing, double yaw, double before, double now, double limit, double worth) {
        if (count == size) {
            grow();
        }
        int k = count++;
        stage[k] = at;
        next[k] = head[at];
        head[at] = k;
        axis[k] = side;
        onPlace[k] = place;
        onSpeed[k] = speed;
        onSwing[k] = swing;
        onYaw[k] = yaw;
        onBefore[k] = before;
        onTurn[k] = now;
        bound[k] = limit;
        price[k] = worth;
        last = Math.max(last, at);
        return k;
    }

    private void grow() {
        size *= 2;
        stage = Arrays.copyOf(stage, size);
        next = Arrays.copyOf(next, size);
        axis = Arrays.copyOf(axis, size);
        onPlace = Arrays.copyOf(onPlace, size);
        onSpeed = Arrays.copyOf(onSpeed, size);
        onSwing = Arrays.copyOf(onSwing, size);
        onYaw = Arrays.copyOf(onYaw, size);
        onBefore = Arrays.copyOf(onBefore, size);
        onTurn = Arrays.copyOf(onTurn, size);
        bound = Arrays.copyOf(bound, size);
        price = Arrays.copyOf(price, size);
        slack = Arrays.copyOf(slack, size);
        spare = Arrays.copyOf(spare, size);
        dual = Arrays.copyOf(dual, size);
        value = Arrays.copyOf(value, size);
        turn = Arrays.copyOf(turn, size);
        drop = Arrays.copyOf(drop, size);
        rise = Arrays.copyOf(rise, size);
        stiff = Arrays.copyOf(stiff, size);
        shift = Arrays.copyOf(shift, size);
        ahead = Arrays.copyOf(ahead, size);
    }

    double pays(int k) {
        return dual[k];
    }

    boolean solve() {
        double gap = 0.0;
        for (int k = 0; k < count; k++) {
            double over = -bound[k];
            double room = Math.max(1.0e-2, 0.1 * Math.abs(over));
            value[k] = 0.0;
            slack[k] = Math.max(over, 0.0) + room;
            spare[k] = slack[k] - over;
            dual[k] = Math.min(0.5 * price[k], 0.1 / spare[k]);
            gap += spare[k] * dual[k] + slack[k] * (price[k] - dual[k]);
        }
        Arrays.fill(turned, begin, end, 0.0);
        Arrays.fill(flicked, begin, end, 0.0);
        double mean = count == 0 ? 0.0 : gap / (2 * count);
        double centre = CENTRE;
        double off = 1.0;
        for (rounds = 0; rounds < MOST; rounds++) {
            if (mean < GOOD && off < 1.0e-6) {
                return true;
            }
            double aim = centre * mean;
            for (int k = 0; k < count; k++) {
                double low = price[k] - dual[k];
                stiff[k] = 1.0 / (slack[k] / low + spare[k] / dual[k]);
                rise[k] = aim / low - slack[k] - aim / dual[k] + spare[k];
                shift[k] = dual[k] - stiff[k] * (rise[k] + value[k]);
            }
            if (!sweep()) {
                return false;
            }
            forth();
            double length = 1.0;
            for (int k = 0; k < count; k++) {
                turn[k] = stiff[k] * (ahead[k] - value[k] - rise[k]);
                double low = price[k] - dual[k];
                double less = (aim - spare[k] * dual[k] - spare[k] * turn[k]) / dual[k];
                double more = (aim - slack[k] * low + slack[k] * turn[k]) / low;
                drop[k] = less;
                rise[k] = more;
                length = reach(length, spare[k], less);
                length = reach(length, slack[k], more);
                length = reach(length, dual[k], turn[k]);
                length = reach(length, low, -turn[k]);
            }
            for (int t = begin; t < end; t++) {
                turned[t] += length * (newTurn[t] - turned[t]);
                flicked[t] += length * (newFlick[t] - flicked[t]);
            }
            gap = 0.0;
            for (int k = 0; k < count; k++) {
                value[k] += length * (ahead[k] - value[k]);
                spare[k] += length * drop[k];
                slack[k] += length * rise[k];
                dual[k] += length * turn[k];
                gap += spare[k] * dual[k] + slack[k] * (price[k] - dual[k]);
            }
            off *= 1.0 - length;
            mean = count == 0 ? 0.0 : gap / (2 * count);
            centre = length > 0.95 ? 0.03 : length > 0.7 ? 0.15 : 0.4;
        }
        return mean < 1.0e-4;
    }

    private double reach(double length, double at, double way) {
        return way < 0.0 && at + length * way < (1.0 - BACK) * at ? -BACK * at / way : length;
    }

    private boolean sweep() {
        Arrays.fill(tail, 0.0);
        for (int t = last; t >= end; t--) {
            for (int i = 0; i < 2; i++) {
                back(t, i);
            }
            for (int k = head[t]; k >= 0; k = next[k]) {
                late(k);
            }
        }
        Arrays.fill(p, 0.0);
        for (int i = 0; i < 2; i++) {
            int o = 5 * i;
            int r = 2 * i;
            p[r * 7 + r] = tail[o];
            p[r * 7 + r + 1] = tail[o + 1];
            p[(r + 1) * 7 + r] = tail[o + 1];
            p[(r + 1) * 7 + r + 1] = tail[o + 2];
            p[r * 7 + 6] = tail[o + 3];
            p[(r + 1) * 7 + 6] = tail[o + 4];
        }
        if (end < n) {
            p[Y * 7 + Y] += stays;
            p[D * 7 + D] += 2.0 * jerk[end];
            p[D * 7 + 6] -= 2.0 * jerk[end] * lean[end];
        }
        for (int t = end - 1; t >= begin; t--) {
            join(t);
            for (int k = head[t]; k >= 0; k = next[k]) {
                early(k);
            }
            if (!settle(t)) {
                return false;
            }
        }
        return true;
    }

    private void back(int t, int i) {
        if (t >= n) {
            return;
        }
        int o = 5 * i;
        double go = along[i][t];
        double by = thrust[i][t];
        double keep = keeps[i][t];
        double pp = tail[o];
        double pv = tail[o + 1];
        double vv = tail[o + 2];
        double lp = tail[o + 3];
        double lv = tail[o + 4];
        tail[o] = pp * go;
        tail[o + 1] = go * (pp * by + pv * keep);
        tail[o + 2] = by * (pp * by + pv * keep) + keep * (pv * by + vv * keep);
        tail[o + 3] = go * lp;
        tail[o + 4] = by * lp + keep * lv;
    }

    private void late(int k) {
        int o = 5 * axis[k];
        double w = stiff[k];
        double a = onPlace[k];
        double b = onSpeed[k];
        tail[o] += w * a * a;
        tail[o + 1] += w * a * b;
        tail[o + 2] += w * b * b;
        tail[o + 3] += shift[k] * a;
        tail[o + 4] += shift[k] * b;
    }

    private void join(int t) {
        double ax = along[0][t];
        double bx = thrust[0][t];
        double ex = keeps[0][t];
        double cx = swings[0][t] * placeShare[0][t];
        double gx = swings[0][t] * speedShare[0][t];
        double az = along[1][t];
        double bz = thrust[1][t];
        double ez = keeps[1][t];
        double cz = swings[1][t] * placeShare[1][t];
        double gz = swings[1][t] * speedShare[1][t];
        for (int r = 0; r < 6; r++) {
            int q = r * 7;
            double px = p[q];
            double pv = p[q + 1];
            double pz = p[q + 2];
            double pw = p[q + 3];
            double s = px * cx + pv * gx + pz * cz + pw * gz;
            double y = s + p[q + 4];
            int o = r * W;
            m[o] = px * ax;
            m[o + 1] = px * bx + pv * ex;
            m[o + 2] = pz * az;
            m[o + 3] = pz * bz + pw * ez;
            m[o + 4] = y;
            m[o + 5] = 0.0;
            m[o + 6] = y + p[q + 5];
            m[o + 7] = s;
            m[o + 8] = p[q + 6];
        }
        for (int c = 0; c < W; c++) {
            double mx = m[c];
            double mv = m[W + c];
            double mz = m[2 * W + c];
            double mw = m[3 * W + c];
            double s = mx * cx + mv * gx + mz * cz + mw * gz;
            double y = s + m[4 * W + c];
            h[c] = mx * ax;
            h[W + c] = mx * bx + mv * ex;
            h[2 * W + c] = mz * az;
            h[3 * W + c] = mz * bz + mw * ez;
            h[4 * W + c] = y;
            h[5 * W + c] = 0.0;
            h[6 * W + c] = y + m[5 * W + c];
            h[7 * W + c] = s;
        }
        double j = 2.0 * jerk[t];
        h[D * W + D] += j;
        h[D * W + ONE] -= j * lean[t];
        h[U * W + U] += 2.0 * square[t] + j;
        h[U * W + D] -= j;
        h[D * W + U] -= j;
        h[U * W + ONE] += pull[t] + j * lean[t];
        h[F * W + F] += 2.0 * BEND;
        h[F * W + ONE] += 2.0 * BEND * bend[t];
    }

    static final double BEND = 0.01;
    private void early(int k) {
        double w = stiff[k];
        double c = shift[k];
        Arrays.fill(a, 0.0);
        int o = 2 * axis[k];
        a[X + o] = onPlace[k];
        a[X + o + 1] = onSpeed[k];
        a[Y] = onSwing[k] + onYaw[k];
        a[D] = onBefore[k];
        a[U] = onSwing[k] + onYaw[k] + onTurn[k];
        a[F] = onSwing[k];
        for (int r = 0; r < 8; r++) {
            double v = a[r];
            if (v == 0.0) {
                continue;
            }
            double g = w * v;
            int q = r * W;
            for (int j = 0; j < 8; j++) {
                h[q + j] += g * a[j];
            }
            h[q + ONE] += c * v;
        }
    }

    private boolean settle(int t) {
        if (flicks[t] && !fold(F, gainFlick[t])) {
            return false;
        }
        if (turns[t] && !fold(U, gainTurn[t])) {
            return false;
        }
        for (int r = 0; r < 6; r++) {
            int q = r * 7;
            int o = r * W;
            for (int c = 0; c < 6; c++) {
                p[q + c] = h[o + c];
            }
            p[q + 6] = h[o + ONE];
        }
        return true;
    }

    private boolean fold(int v, double[] gain) {
        double pivot = h[v * W + v];
        if (!(pivot > 0.0)) {
            return false;
        }
        int o = v * W;
        for (int c = 0; c < W; c++) {
            gain[c] = -h[o + c] / pivot;
        }
        gain[v] = 0.0;
        for (int r = 0; r < v; r++) {
            double g = h[r * W + v];
            if (g == 0.0) {
                continue;
            }
            int q = r * W;
            for (int c = 0; c < W; c++) {
                h[q + c] += g * gain[c];
            }
        }
        return true;
    }

    private void forth() {
        double[] s = state[begin];
        Arrays.fill(s, 0.0);
        for (int t = begin; t <= last; t++) {
            s = state[t];
            double u = 0.0;
            double f = 0.0;
            boolean in = t < end;
            if (in && turns[t]) {
                double[] g = gainTurn[t];
                u = g[0] * s[0] + g[1] * s[1] + g[2] * s[2] + g[3] * s[3] + g[4] * s[4] + g[5] * s[5] + g[ONE];
            }
            if (in && flicks[t]) {
                double[] g = gainFlick[t];
                f = g[0] * s[0] + g[1] * s[1] + g[2] * s[2] + g[3] * s[3] + g[4] * s[4] + g[5] * s[5] + g[U] * u + g[ONE];
            }
            double yaw = in ? s[Y] + u : 0.0;
            double swing = yaw + f;
            if (in) {
                newTurn[t] = u;
                newFlick[t] = f;
            }
            for (int k = head[t]; k >= 0; k = next[k]) {
                int o = 2 * axis[k];
                ahead[k] = onPlace[k] * s[o] + onSpeed[k] * s[o + 1] + onSwing[k] * swing + onYaw[k] * yaw + onBefore[k] * s[D] + onTurn[k] * u;
            }
            if (t >= n) {
                break;
            }
            double[] to = state[t + 1];
            for (int i = 0; i < 2; i++) {
                double push = swings[i][t] * swing;
                to[2 * i] = along[i][t] * s[2 * i] + thrust[i][t] * s[2 * i + 1] + placeShare[i][t] * push;
                to[2 * i + 1] = keeps[i][t] * s[2 * i + 1] + speedShare[i][t] * push;
            }
            to[Y] = yaw;
            to[D] = u;
        }
    }
}
