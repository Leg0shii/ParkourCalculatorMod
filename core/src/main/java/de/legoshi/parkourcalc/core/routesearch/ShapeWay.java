package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;

final class ShapeWay {

    private static final int MOST = 30;
    private static final double GOOD = 1.0e-5;
    private static final double BACK = 0.99;

    private final int n;
    final double[] along;
    final double[] thrust;
    final double[] keeps;
    final double[] placeShare;
    final double[] speedShare;
    final double[] target;
    final double[] push;
    private final double[] next;
    private final double[][] gain;
    private final int[] head;
    private int count;
    private int last;
    private int size = 128;
    private int[] stage = new int[size];
    private int[] link = new int[size];
    private double[] onPlace = new double[size];
    private double[] onSpeed = new double[size];
    private double[] onPush = new double[size];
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

    ShapeWay(int n) {
        this.n = n;
        along = new double[n + 1];
        thrust = new double[n + 1];
        keeps = new double[n + 1];
        placeShare = new double[n + 1];
        speedShare = new double[n + 1];
        target = new double[n + 1];
        push = new double[n + 1];
        next = new double[n + 1];
        gain = new double[n + 1][3];
        head = new int[n + 2];
    }

    void begin() {
        count = 0;
        last = 0;
        Arrays.fill(head, -1);
    }

    void row(int at, double place, double speed, double own, double limit, double worth) {
        if (count == size) {
            grow();
        }
        int k = count++;
        stage[k] = at;
        link[k] = head[at];
        head[at] = k;
        onPlace[k] = place;
        onSpeed[k] = speed;
        onPush[k] = own;
        bound[k] = limit;
        price[k] = worth;
        last = Math.max(last, at);
    }

    private void grow() {
        size *= 2;
        stage = Arrays.copyOf(stage, size);
        link = Arrays.copyOf(link, size);
        onPlace = Arrays.copyOf(onPlace, size);
        onSpeed = Arrays.copyOf(onSpeed, size);
        onPush = Arrays.copyOf(onPush, size);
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

    boolean solve() {
        System.arraycopy(target, 0, push, 0, n);
        follow(push, value);
        double gap = 0.0;
        for (int k = 0; k < count; k++) {
            double over = value[k] - bound[k];
            double room = Math.max(1.0e-2, 0.1 * Math.abs(over));
            slack[k] = Math.max(over, 0.0) + room;
            spare[k] = slack[k] - over;
            dual[k] = Math.min(0.5 * price[k], 0.1 / spare[k]);
            gap += spare[k] * dual[k] + slack[k] * (price[k] - dual[k]);
        }
        double mean = count == 0 ? 0.0 : gap / (2 * count);
        double centre = 0.2;
        double off = 1.0;
        for (int round = 0; round < MOST; round++) {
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
            sweep();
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
            for (int t = 0; t < n; t++) {
                push[t] += length * (next[t] - push[t]);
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
        return mean < 1.0e-2;
    }

    private static double reach(double length, double at, double way) {
        return way < 0.0 && at + length * way < (1.0 - BACK) * at ? -BACK * at / way : length;
    }

    private void sweep() {
        double pp = 0.0;
        double pv = 0.0;
        double vv = 0.0;
        double lp = 0.0;
        double lv = 0.0;
        for (int t = Math.max(last, n - 1); t >= 0; t--) {
            double go = t < n ? along[t] : 1.0;
            double by = t < n ? thrust[t] : 0.0;
            double keep = t < n ? keeps[t] : 0.0;
            double c = t < n ? placeShare[t] : 0.0;
            double g = t < n ? speedShare[t] : 0.0;
            double cp = pp * c + pv * g;
            double cv = pv * c + vv * g;
            double hww = 1.0 + c * cp + g * cv;
            double hwp = go * cp;
            double hwv = by * cp + keep * cv;
            double hw = c * lp + g * lv - (t < n ? target[t] : 0.0);
            double npp = pp * go * go;
            double npv = go * (pp * by + pv * keep);
            double nvv = by * (pp * by + pv * keep) + keep * (pv * by + vv * keep);
            double nlp = go * lp;
            double nlv = by * lp + keep * lv;
            for (int k = head[t]; k >= 0; k = link[k]) {
                double w = stiff[k];
                double a = onPlace[k];
                double b = onSpeed[k];
                double o = onPush[k];
                npp += w * a * a;
                npv += w * a * b;
                nvv += w * b * b;
                nlp += shift[k] * a;
                nlv += shift[k] * b;
                hww += w * o * o;
                hwp += w * o * a;
                hwv += w * o * b;
                hw += shift[k] * o;
            }
            if (t < n) {
                double[] back = gain[t];
                back[0] = -hwp / hww;
                back[1] = -hwv / hww;
                back[2] = -hw / hww;
                npp += hwp * back[0];
                npv += hwp * back[1];
                nvv += hwv * back[1];
                nlp += hwp * back[2];
                nlv += hwv * back[2];
            }
            pp = npp;
            pv = npv;
            vv = nvv;
            lp = nlp;
            lv = nlv;
        }
    }

    private void forth() {
        double p = 0.0;
        double v = 0.0;
        for (int t = 0; t <= Math.max(last, n - 1); t++) {
            double w = t < n ? gain[t][0] * p + gain[t][1] * v + gain[t][2] : 0.0;
            for (int k = head[t]; k >= 0; k = link[k]) {
                ahead[k] = onPlace[k] * p + onSpeed[k] * v + onPush[k] * w;
            }
            if (t < n) {
                next[t] = w;
                double to = along[t] * p + thrust[t] * v + placeShare[t] * w;
                v = keeps[t] * v + speedShare[t] * w;
                p = to;
            }
        }
    }

    private void follow(double[] pushes, double[] out) {
        double p = 0.0;
        double v = 0.0;
        for (int t = 0; t <= Math.max(last, n - 1); t++) {
            double w = t < n ? pushes[t] : 0.0;
            for (int k = head[t]; k >= 0; k = link[k]) {
                out[k] = onPlace[k] * p + onSpeed[k] * v + onPush[k] * w;
            }
            if (t < n) {
                double to = along[t] * p + thrust[t] * v + placeShare[t] * w;
                v = keeps[t] * v + speedShare[t] * w;
                p = to;
            }
        }
    }
}
