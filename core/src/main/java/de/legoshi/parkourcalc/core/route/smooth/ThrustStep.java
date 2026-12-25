package de.legoshi.parkourcalc.core.route.smooth;

import java.util.Arrays;

final class ThrustStep {

    static final double ASTRAY = 2.0;
    private static final double RAD = Math.PI / 180.0;
    private static final int ROWS = 90;
    private static final int ROUNDS = 60;
    private static final double NEAR = 0.12;
    private static final double HELD = 1.0e6;
    private static final double GIVE = 1.0e-9;
    private static final double STRICT = 4.0e4;
    private static final double FAR = 25.0;
    private static final double SIGNED = 0.04;
    private static final double SURE = 1.0e-6;
    private static final double CLOSE = 0.03;
    private static final double STRAY = 5.0;
    private static final double SOFT = 0.3;

    private final PlanCalmModel model;
    private final int n;
    private final double start;
    private final double lead;
    private final double[] d;
    private final double[] diagonal;
    private final double[] first;
    private final double[] second;
    private final double[] slope;
    private double[] faced;
    private final double[] plain;
    private final double[] move;
    private final double[] next;
    private double[] curved;
    private final double[] keepWay;
    private final boolean[] flick;
    private final boolean[] bends;
    private final int most;
    private final double[][] line;
    private final double[][] solved;
    private final double[][] cross;
    private final double[] over;
    private final double[] price;
    private final int[] row;
    private final int[] chosen;
    private final double[] wanted;
    private final double[][] half;
    private double[] known;
    private final PlanCalmModel.Path path;
    private final PlanCalmModel.Path other;
    private ThrustFlow flow;
    private final boolean[][] guard;
    double pin;
    private double give = GIVE;
    private int from;
    private int to;
    RouteSmoother.Task looks;

    ThrustStep(PlanCalmModel model, double start, double turnRate) {
        this.model = model;
        this.start = start;
        n = model.n;
        lead = Math.abs(turnRate) > SOFT ? turnRate : 0.0;
        to = n;
        most = Math.max(ROWS, n);
        line = new double[most][];
        solved = new double[most][];
        cross = new double[most][most];
        over = new double[most];
        price = new double[most];
        row = new int[most];
        chosen = new int[most];
        wanted = new double[most];
        half = new double[most][most];
        d = new double[n];
        diagonal = new double[n];
        first = new double[n];
        second = new double[n];
        slope = new double[n];
        plain = new double[n];
        move = new double[n];
        next = new double[n];
        keepWay = new double[n];
        flick = new boolean[n + 1];
        bends = new boolean[n];
        known = new double[model.count + 3 * n];
        guard = new boolean[2][n];
        path = model.new Path();
        other = model.new Path();
        for (int k = 0; k < most; k++) {
            line[k] = new double[n];
            solved[k] = new double[n];
        }
    }

    void window(int from, int to) {
        this.from = from;
        this.to = to;
    }

    void shape(double[] yaw, int[] set) {
        turns(yaw);
        Arrays.fill(flick, false);
        for (int t = 0; t + 1 < n; t++) {
            if (model.jumps[t] && d[t] * d[t + 1] < 0.0 && Math.min(Math.abs(d[t]), Math.abs(d[t + 1])) >= 30.0 && Math.abs(d[t] + d[t + 1]) <= 14.0) {
                flick[t] = true;
                flick[t + 1] = true;
            }
        }
        for (int t = 0; t < n; t++) {
            keepWay[t] = flick[t] ? Math.signum(d[t]) : Math.abs(d[t]) < 0.1 ? 0.0 : Math.signum(d[t]);
        }
        known = new double[model.count + 3 * n];
    }

    private void turns(double[] yaw) {
        double before = start;
        for (int t = 0; t < n; t++) {
            d[t] = RouteStyle.wrap(yaw[t] - before);
            before = yaw[t];
        }
        faced = yaw;
    }

    private double cost(double[] yaw) {
        turns(yaw);
        double out = 0.0;
        for (int t = 0; t < n; t++) {
            double size = Math.abs(d[t]);
            out += looks == null ? 0.0 : ASTRAY * square(looks.astray(t, yaw[t]));
            if (flick[t]) {
                double off = d[t] - 45.0 * keepWay[t];
                out += 0.01 * off * off;
                continue;
            }
            if (keepWay[t] == 0.0) {
                out += pin * size * size;
            }
            out += RouteStyle.SQUARE * size * size + bent(t) * (Math.sqrt(size * size + SOFT * SOFT) - SOFT) + RouteStyle.HEAVY_WORTH * Math.max(0.0, size - RouteStyle.HEAVY);
            if (keepWay[t] * d[t] < 0.0) {
                out += SIGNED * size * size;
            }
            if (t > 0 && flick[t - 1]) {
                continue;
            }
            double change = d[t] - (t > 0 ? d[t - 1] : lead);
            if (t > 0 || lead != 0.0) {
                out += RouteStyle.JERK * change * change + RouteStyle.CHANGE * (Math.sqrt(change * change + SOFT * SOFT) - SOFT);
            }
        }
        return out;
    }

    static double square(double v) {
        return v * v;
    }

    private double bent(int t) {
        return keepWay[t] == 0.0 ? 0.03 : RouteStyle.TRAVEL;
    }

    private void bend(double damping) {
        for (int t = 0; t < n; t++) {
            double lost = looks == null ? 0.0 : looks.astray(t, faced[t]);
            diagonal[t] = (t < from || t >= to ? HELD : damping) + (lost == 0.0 ? 0.0 : 2.0 * ASTRAY);
            first[t] = 0.0;
            second[t] = 0.0;
            slope[t] = 2.0 * ASTRAY * lost;
        }
        for (int t = 0; t < n; t++) {
            double size = Math.abs(d[t]);
            double weight;
            double pull;
            if (flick[t]) {
                weight = 0.02;
                pull = weight * (d[t] - 45.0 * keepWay[t]);
            } else {
                weight = 2.0 * RouteStyle.SQUARE + bent(t) / Math.sqrt(size * size + SOFT * SOFT) + (size > RouteStyle.HEAVY ? RouteStyle.HEAVY_WORTH / size : 0.0)
                        + (keepWay[t] * d[t] < 0.0 ? 2.0 * SIGNED : 0.0) + (keepWay[t] == 0.0 ? 2.0 * pin : 0.0);
                pull = weight * d[t];
            }
            diagonal[t] += weight;
            slope[t] += pull;
            if (t > 0) {
                diagonal[t - 1] += weight;
                first[t] -= weight;
                slope[t - 1] -= pull;
            }
            if (flick[t] || t > 0 && flick[t - 1] || t == 0 && lead == 0.0) {
                continue;
            }
            double change = d[t] - (t > 0 ? d[t - 1] : lead);
            weight = 2.0 * RouteStyle.JERK + RouteStyle.CHANGE / Math.sqrt(change * change + SOFT * SOFT);
            pull = weight * change;
            diagonal[t] += weight;
            slope[t] += pull;
            if (t > 0) {
                diagonal[t - 1] += 4.0 * weight;
                first[t] -= 2.0 * weight;
                slope[t - 1] -= 2.0 * pull;
            }
            if (t > 1) {
                diagonal[t - 2] += weight;
                second[t] += weight;
                first[t - 1] -= 2.0 * weight;
                slope[t - 2] += pull;
            }
        }
    }

    private void factor() {
        for (int t = 0; t < n; t++) {
            double b = t > 1 ? second[t] / diagonal[t - 2] : 0.0;
            double a = t > 0 ? (first[t] - (t > 1 ? b * diagonal[t - 2] * first[t - 1] : 0.0)) / diagonal[t - 1] : 0.0;
            diagonal[t] -= (t > 0 ? a * a * diagonal[t - 1] : 0.0) + (t > 1 ? b * b * diagonal[t - 2] : 0.0);
            first[t] = a;
            second[t] = b;
        }
    }

    private void solve(double[] of, double[] out) {
        for (int t = from; t < to; t++) {
            out[t] = of[t] - (t > from ? first[t] * out[t - 1] : 0.0) - (t > from + 1 ? second[t] * out[t - 2] : 0.0);
        }
        for (int t = to - 1; t >= from; t--) {
            out[t] = out[t] / diagonal[t] - (t + 1 < to ? first[t + 1] * out[t + 1] : 0.0) - (t + 2 < to ? second[t + 2] * out[t + 2] : 0.0);
        }
    }

    private int gather() {
        if (flow == null) {
            flow = new ThrustFlow(model, path, false);
        } else {
            flow.lean(model, path);
        }
        double bar = -NEAR;
        int count;
        do {
            count = 0;
            for (int k = 0; k < model.count; k++) {
                count += path.miss[k] > bar || known[k] > 0.0 ? 1 : 0;
            }
            bar *= 0.6;
        } while (count > most && bar < -1.0e-6);
        bar /= 0.6;
        int kept = 0;
        for (int i = 0; i < 2; i++) {
            double[] turned = path.thrust[1 - i];
            double by = i == 0 ? -RAD : RAD;
            for (int r = 0; r < flow.rows(i) && kept < most; r++) {
                int k = flow.row(i, r);
                if (!(path.miss[k] > bar || known[k] > 0.0)) {
                    continue;
                }
                double[] gain = flow.line(i, r);
                int since = flow.from(i, r);
                double[] own = line[kept];
                Arrays.fill(own, 0.0);
                double size = 0.0;
                for (int t = Math.max(0, from - since); t < Math.min(gain.length, to - since); t++) {
                    double v = gain[t] * turned[since + t] * by;
                    own[since + t] = v;
                    size += v * v;
                }
                if (size < 1.0e-16) {
                    continue;
                }
                row[kept] = k;
                price[kept] = known[k];
                over[kept++] = path.miss[k];
                double h = known[k] * RAD * RAD;
                if (h > 0.0) {
                    double[] pushed = path.thrust[i];
                    for (int t = 0; t < gain.length; t++) {
                        plain[since + t] -= h * gain[t] * pushed[since + t];
                    }
                }
            }
        }
        for (int i = 0; i < 2; i++) {
            for (int t = 1; t < n && kept < most; t++) {
                if (guard[i][t]) {
                    kept = hold(i, t, kept);
                }
            }
        }
        for (int t = 0; t < n && kept < most; t++) {
            if (bends[t] && RouteStyle.bent(path.place, t) > -NEAR) {
                straighten(t, kept++);
            }
        }
        return kept;
    }

    private void straighten(int t, int kept) {
        int[] at = RouteStyle.bends(n, t);
        double[][] by = RouteStyle.leans(path.place, at);
        double[] to = line[kept];
        Arrays.fill(to, 0.0);
        for (int i = 0; i < 2; i++) {
            double[] turned = path.thrust[1 - i];
            double turns = i == 0 ? -RAD : RAD;
            for (int k = 0; k < 3; k++) {
                double moving = 0.0;
                for (int s = at[k] - 1; s >= 0 && model.hit[i][s] == 0; s--) {
                    double gain = path.clamped[i][s] ? 0.0 : model.slows[s] * ((model.stuck[i][s] ? 0.0 : 1.0) + model.drag[s] * moving);
                    to[s] += by[i][k] * gain * turned[s] * turns;
                    moving = path.keeps[i][s] ? gain : 0.0;
                }
            }
        }
        row[kept] = model.count + 2 * n + t;
        price[kept] = known[row[kept]];
        over[kept] = RouteStyle.bent(path.place, t);
    }

    private void bending() {
        for (int t = 0; t < n; t++) {
            bends[t] = model.jumps[t] && flick[t] && flick[t + 1] && RouteStyle.bends(n, t) != null && RouteStyle.straightens(path.place, t);
        }
    }

    private double speed(PlanCalmModel.Path at, int i, int t) {
        double goes = at.move[i][t - 1];
        goes = model.slows[t - 1] * (at.clamped[i][t - 1] ? Math.signum(goes) * PlanCalmModel.RUNG_SPEED : goes);
        return model.drag[t - 1] * goes + model.kick[i][t - 1] + model.push[i][t];
    }

    private double strays(PlanCalmModel.Path of) {
        if (model.held == null) {
            return 0.0;
        }
        double sum = 0.0;
        for (int i = 0; i < 2; i++) {
            for (int t = 1; t < n; t++) {
                if (model.hit[i][t - 1] == 0) {
                    double size = Math.abs(speed(of, i, t));
                    sum += Math.max(0.0, model.held[i][t] ? model.inertia + SURE - size : size - model.inertia + SURE);
                }
            }
        }
        return sum;
    }

    private void near(PlanCalmModel.Path of) {
        for (int i = 0; i < 2; i++) {
            for (int t = 1; t < n; t++) {
                double size = Math.abs(speed(of, i, t));
                guard[i][t] = model.hit[i][t - 1] == 0 && (model.held[i][t] ? size < model.inertia + CLOSE : size > model.inertia - CLOSE);
            }
        }
    }

    private int hold(int i, int t, int kept) {
        double speed = speed(path, i, t);
        boolean keeps = path.keeps[i][t];
        double sign = keeps == speed < 0.0 ? 1.0 : -1.0;
        double[] turned = path.thrust[1 - i];
        double by = (i == 0 ? -RAD : RAD) * sign;
        double[] to = line[kept];
        Arrays.fill(to, 0.0);
        double gain = path.clamped[i][t - 1] ? 0.0 : model.slows[t - 1] * model.drag[t - 1];
        double size = 0.0;
        for (int at = t - 1; at >= 0 && gain != 0.0; at--) {
            to[at] = gain * turned[at] * by;
            size += to[at] * to[at];
            gain = at > 0 && path.keeps[i][at] && model.hit[i][at - 1] == 0 && !path.clamped[i][at - 1] ? gain * model.slows[at - 1] * model.drag[at - 1] : 0.0;
        }
        if (size < 1.0e-16) {
            return kept;
        }
        double limit = keeps ? -model.inertia : model.inertia;
        row[kept] = model.count + i * n + t;
        price[kept] = known[row[kept]];
        over[kept] = sign * speed - limit + SURE;
        return kept + 1;
    }

    private boolean guards() {
        boolean fresh = false;
        for (int i = 0; i < 2; i++) {
            for (int t = 1; t < n; t++) {
                if (path.keeps[i][t] != other.keeps[i][t] && model.hit[i][t - 1] == 0 && !guard[i][t]) {
                    guard[i][t] = true;
                    fresh = true;
                }
            }
        }
        return fresh;
    }

    private void prices(int count) {
        for (int j = 0; j < count; j++) {
            solve(line[j], solved[j]);
        }
        for (int t = from; t < to; t++) {
            plain[t] = -slope[t];
        }
        Arrays.fill(move, 0.0);
        solve(plain, move);
        for (int j = 0; j < count; j++) {
            for (int k = j; k < count; k++) {
                double sum = 0.0;
                double[] a = line[k];
                double[] b = solved[j];
                for (int t = from; t < to; t++) {
                    sum += a[t] * b[t];
                }
                cross[j][k] = sum;
                cross[k][j] = sum;
            }
        }
        double[] left = new double[count];
        for (int j = 0; j < count; j++) {
            double sum = over[j];
            double[] a = line[j];
            for (int t = from; t < to; t++) {
                sum += a[t] * move[t];
            }
            left[j] = sum;
        }
        weigh(count, left);
        for (int j = 0; j < count; j++) {
            if (price[j] > 0.0) {
                double[] b = solved[j];
                for (int t = from; t < to; t++) {
                    move[t] -= price[j] * b[t];
                }
            }
        }
        Arrays.fill(known, 0.0);
        for (int j = 0; j < count; j++) {
            known[row[j]] = price[j];
        }
    }

    private void weigh(int count, double[] left) {
        int size = 0;
        for (int j = 0; j < count; j++) {
            if (price[j] > 0.0) {
                chosen[size++] = j;
            }
        }
        for (int round = 0; round < ROUNDS; round++) {
            while (size > 0) {
                direct(size, left);
                double part = 1.0;
                for (int a = 0; a < size; a++) {
                    if (wanted[a] <= 0.0) {
                        double has = price[chosen[a]];
                        part = Math.min(part, has <= 0.0 ? 0.0 : has / (has - wanted[a]));
                    }
                }
                int kept = 0;
                for (int a = 0; a < size; a++) {
                    int j = chosen[a];
                    price[j] += part * (wanted[a] - price[j]);
                    if (part < 1.0 && (price[j] <= 1.0e-12 || wanted[a] <= 0.0 && price[j] < 1.0e-9)) {
                        price[j] = 0.0;
                    } else {
                        chosen[kept++] = j;
                    }
                }
                if (part >= 1.0) {
                    break;
                }
                size = kept == size ? 0 : kept;
            }
            int worst = -1;
            double most = 1.0e-7;
            for (int j = 0; j < count; j++) {
                if (price[j] > 0.0) {
                    continue;
                }
                double sum = left[j];
                for (int a = 0; a < size; a++) {
                    sum -= cross[j][chosen[a]] * price[chosen[a]];
                }
                double far = sum;
                if (far > most) {
                    most = far;
                    worst = j;
                }
            }
            if (worst < 0 || size == most) {
                return;
            }
            chosen[size++] = worst;
        }
    }

    private void direct(int size, double[] left) {
        for (int a = 0; a < size; a++) {
            double[] c = cross[chosen[a]];
            for (int b = 0; b <= a; b++) {
                double sum = c[chosen[b]] + (a == b ? give + 1.0e-9 * c[chosen[a]] : 0.0);
                for (int k = 0; k < b; k++) {
                    sum -= half[a][k] * half[b][k];
                }
                half[a][b] = a == b ? Math.sqrt(Math.max(1.0e-14, sum)) : sum / half[b][b];
            }
        }
        for (int a = 0; a < size; a++) {
            double sum = left[chosen[a]];
            for (int k = 0; k < a; k++) {
                sum -= half[a][k] * wanted[k];
            }
            wanted[a] = sum / half[a][a];
        }
        for (int a = size - 1; a >= 0; a--) {
            double sum = wanted[a];
            for (int k = a + 1; k < size; k++) {
                sum -= half[k][a] * wanted[k];
            }
            wanted[a] = sum / half[a][a];
        }
    }

    double[][] pull(double[] yaw, int[] set) {
        double[][] out = new double[2][n];
        model.run(yaw, set, path);
        if (flow == null) {
            flow = new ThrustFlow(model, path, false);
        } else {
            flow.lean(model, path);
        }
        flow.pullOf(known, out);
        return out;
    }

    double[][] thrust() {
        return path.thrust;
    }

    private double misses(PlanCalmModel.Path of) {
        double sum = 0.0;
        for (int k = 0; k < model.count; k++) {
            double off = Math.max(0.0, of.miss[k]);
            sum += give > GIVE ? off * off / (2.0 * give * STRICT) : off;
        }
        for (int t = 0; t < n; t++) {
            sum += bends[t] ? Math.max(0.0, RouteStyle.bent(of.place, t)) : 0.0;
        }
        return sum + STRAY * strays(of);
    }

    void ease(double[] yaw, int[] set, double[] gives, int most) {
        for (double eased : gives) {
            give = eased;
            refine(yaw, set, most);
        }
        give = GIVE;
    }

    PlanCalmModel.Path refine(double[] yaw, int[] set, int steps) {
        Arrays.fill(guard[0], false);
        Arrays.fill(guard[1], false);
        model.run(yaw, set, path);
        double damping = 1.0e-4;
        bending();
        double style = cost(yaw);
        double off = misses(path);
        for (int step = 0; step < steps; step++) {
            turns(yaw);
            Arrays.fill(plain, 0.0);
            if (model.held != null) {
                near(path);
            }
            int count = gather();
            boolean gained = false;
            for (int tries = 0; tries < 6 && !gained; tries++) {
                turns(yaw);
                double[] curve = tries == 0 ? plain.clone() : curved;
                curved = curve;
                bend(damping);
                for (int t = 0; t < n; t++) {
                    diagonal[t] += Math.max(0.0, curve[t]);
                }
                factor();
                prices(count);
                double far = 0.0;
                for (int t = 0; t < n; t++) {
                    far = Math.max(far, Math.abs(move[t]));
                }
                double scale = far > FAR ? FAR / far : 1.0;
                for (int t = 0; t < n; t++) {
                    next[t] = yaw[t] + scale * move[t];
                }
                model.run(next, set, other);
                double nowStyle = cost(next);
                double nowOff = misses(other);
                double bar = STRICT * off + style;
                double now = STRICT * nowOff + nowStyle;
                if (now < bar - 1.0e-7) {
                    gained = true;
                    boolean small = bar - now < 1.0e-3 && (nowOff < 1.0e-7 || model.held != null);
                    System.arraycopy(next, 0, yaw, 0, n);
                    model.run(yaw, set, path);
                    style = nowStyle;
                    off = nowOff;
                    damping = Math.max(1.0e-6, damping * 0.2);
                    if (small) {
                        step = steps;
                    }
                } else if (model.held == null && guards()) {
                    Arrays.fill(plain, 0.0);
                    count = gather();
                    curved = plain.clone();
                } else {
                    damping = Math.max(1.0e-3, damping) * 12.0;
                }
            }
            if (!gained) {
                break;
            }
        }
        return path;
    }
}
