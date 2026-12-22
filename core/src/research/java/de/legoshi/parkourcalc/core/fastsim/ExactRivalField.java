package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class ExactRivalField {

    static final int DIM = 4;
    static final int ROW = 9;
    static final int HOLD = 0;
    static final int GAIN = 1;
    static final int SHIFT = 2;
    static final int KEEP = 3;
    static final int PLACE_LOW = 4;
    static final int PLACE_HIGH = 5;
    static final int NEXT_LOW = 6;
    static final int NEXT_HIGH = 7;
    static final int CREEP = 8;
    static final int RUNS = 0;
    static final int STOPS = 1;
    static final int BOTH = 2;

    private static final double SPEED_SCALE = 30.0;
    private static final double DEAD = 1.0e-6;
    private static final double ROUND = 1.0e-9;

    final int nodes;
    final int edges;
    final double[] box;
    final int[] tick;
    final boolean[] end;
    final int[] from;
    final int[] to;
    final double[] rows;
    final double[] push;
    final double[] clamp;
    final boolean[] soft;
    final boolean[] nodeOpen;
    final boolean[] edgeOpen;
    final double[] weight;
    private final double[] back;
    private final double[] front;
    private final int[] next;
    private final double[] cost;
    private final double[] leave = new double[DIM];
    private final double[] arrive = new double[DIM];
    private int[] live;
    private int liveCount;
    long passes;
    String why;
    int[][] became;
    double[] arc;
    boolean[] jump;
    private final double[] spot = new double[2];
    private int[] prior;
    final int[] origin;
    private final double[] use;
    private final double[] came;
    final double[] hint;
    private final double[] span;
    static final int LIFT = 4;
    private static final int HEIGHTS = 12;
    private static final double LEVEL = 1.0e-8;
    final double[] lift;
    double last;

    ExactRivalField(double[] box, int[] tick, boolean[] end, int[] from, int[] to, double[] rows, double[] push, double[] clamp, boolean[] soft) {
        this(box, tick, end, from, to, rows, push, clamp, soft, null, null, null, null);
    }

    private ExactRivalField(double[] box, int[] tick, boolean[] end, int[] from, int[] to, double[] rows, double[] push, double[] clamp, boolean[] soft, boolean[] openNodes, boolean[] openEdges, boolean[] shut, double[] lift) {
        this.lift = lift;
        this.nodes = tick.length;
        this.edges = from.length;
        this.box = box;
        this.tick = tick;
        this.end = end;
        this.from = from;
        this.to = to;
        this.rows = rows;
        this.push = push;
        this.clamp = clamp;
        this.soft = soft;
        nodeOpen = new boolean[nodes];
        edgeOpen = new boolean[edges];
        Arrays.fill(nodeOpen, true);
        Arrays.fill(edgeOpen, true);
        if (openNodes != null) {
            System.arraycopy(openEdges, 0, edgeOpen, 0, edges);
            for (int n = 0; n < nodes; n++) nodeOpen[n] = openNodes[n] && !shut[n];
        }
        weight = new double[nodes * DIM];
        back = new double[nodes];
        front = new double[nodes];
        next = new int[nodes];
        prior = new int[nodes];
        cost = new double[edges];
        live = new int[edges];
        use = new double[edges];
        came = new double[edges * DIM];
        hint = new double[4 * edges];
        span = new double[4 * DIM * edges];
        origin = new int[nodes];
        for (int n = 0; n < nodes; n++) origin[n] = n;
        prune();
    }

    static ExactRivalField of(double[] box, int[] tick, boolean[] end, int[] from, int[] to, double[] rows, double[] push, double[] clamp, boolean[] soft, int[] origin, boolean[] jump, double[] arc, double[] lift) {
        ExactRivalField out = new ExactRivalField(box, tick, end, from, to, rows, push, clamp, soft, null, null, null, lift);
        System.arraycopy(origin, 0, out.origin, 0, out.nodes);
        out.jump = jump;
        out.arc = arc;
        return out;
    }

    int openNodes() {
        int n = 0;
        for (boolean b : nodeOpen) if (b) n++;
        return n;
    }

    int openEdges() {
        return liveCount;
    }

    private static double most(double c, double low, double high) {
        return c > 0 ? c * high : c < 0 ? c * low : 0.0;
    }

    private static double pick(double c, double low, double high) {
        return c > 0 ? high : c < 0 ? low : 0.5 * (low + high);
    }

    private static double speed(double cw, double lv, double low, double high, double stop) {
        int kind = slow(low, high, stop);
        if (kind == RUNS) return most(cw - lv, low, high);
        double still = most(-lv, Math.max(low, -stop), Math.min(high, stop));
        return kind == STOPS ? still : Math.max(still, most(cw - lv, runLow(low, stop), runHigh(high, stop)));
    }

    static int slow(double low, double high, double stop) {
        if (stop == 0.0 || low >= stop || high <= -stop) return RUNS;
        return low >= -stop && high <= stop ? STOPS : BOTH;
    }

    static double runLow(double low, double stop) {
        return low > -stop ? stop : low;
    }

    static double runHigh(double high, double stop) {
        return high < stop ? -stop : high;
    }

    int slow(int e, int a) {
        int b = 2 * (from[e] * DIM + 2 + a);
        return slow(box[b], box[b + 1], rows[(2 * e + a) * ROW + CREEP]);
    }

    double thrust(int e, double cx, double cz) {
        double size = Math.sqrt(cx * cx + cz * cz);
        spot[0] = size > 0 ? push[e] * cx / size : 0.0;
        spot[1] = size > 0 ? push[e] * cz / size : 0.0;
        if (arc == null || arc[3 * e + 1] <= 0 || size == 0) return push[e] * size;
        double middle = arc[3 * e];
        double half = arc[3 * e + 1];
        double off = Math.IEEEremainder(StrictMath.atan2(cz, cx) - middle, 2 * Math.PI);
        if (Math.abs(off) <= half) return push[e] * size;
        double best = Double.NEGATIVE_INFINITY;
        for (int side = -1; side < 2; side += 2) {
            double x = StrictMath.cos(middle + side * half);
            double z = StrictMath.sin(middle + side * half);
            for (int i = 0; i < 2; i++) {
                double r = i == 0 ? push[e] : arc[3 * e + 2];
                double sum = r * (x * cx + z * cz);
                if (sum <= best) continue;
                best = sum;
                spot[0] = r * x;
                spot[1] = r * z;
            }
        }
        return best;
    }

    boolean ringed(int e) {
        return arc != null && arc[3 * e + 1] > 0;
    }

    private void hand(ExactRivalField out) {
        System.arraycopy(origin, 0, out.origin, 0, nodes);
        out.jump = jump;
        out.arc = arc;
    }

    ExactRivalField pushed(boolean[] kept, double[] radius, double[] arcs) {
        boolean[] own = edgeOpen.clone();
        for (int e = 0; e < edges; e++) own[e] &= kept[e];
        ExactRivalField out = new ExactRivalField(box.clone(), tick, end, from, to, rows.clone(), radius, clamp, soft, nodeOpen, own, new boolean[nodes], lift);
        hand(out);
        out.arc = arcs;
        return out;
    }

    boolean clamped(int e, int a) {
        int n = from[e] * DIM + 2 + a;
        return clamp[e] < Math.max(box[2 * n + 1], -box[2 * n]) + push[e] + rows[(2 * e + a) * ROW + CREEP];
    }

    private double axis(int e, int a, double m, double k, double[] out) {
        int r = (2 * e + a) * ROW;
        int n = from[e] * DIM;
        int t = to[e] * DIM;
        double lp = weight[n + a];
        double lv = weight[n + 2 + a];
        double np = weight[t + a];
        double nv = weight[t + 2 + a];
        double cw = rows[r + GAIN] * np + rows[r + KEEP] * nv - m - k;
        double cp = rows[r + HOLD] * np - lp - m;
        double value = rows[r + SHIFT] * np + most(cp, rows[r + PLACE_LOW], rows[r + PLACE_HIGH]);
        if (m > 0) value += m * rows[r + NEXT_HIGH];
        else if (m < 0) value += m * rows[r + NEXT_LOW];
        if (k > 0) value += k * box[2 * (t + 2 + a) + 1] / rows[r + KEEP];
        else if (k < 0) value += k * box[2 * (t + 2 + a)] / rows[r + KEEP];
        double low = box[2 * (n + 2 + a)];
        double high = box[2 * (n + 2 + a) + 1];
        if (clamped(e, a)) {
            value += clamp[e] * Math.abs(cw) + most(-lv, low, high);
            out[0] = 0.0;
        } else {
            value += speed(cw, lv, low, high, rows[r + CREEP]);
            out[0] = cw;
        }
        return value;
    }

    private final double[] hold = new double[1];
    private final double[] turn = new double[2];
    private final double[] turnSpeed = new double[2];
    private final double[] picks = new double[7];

    private double solve(int e) {
        if (!soft[e]) return solveOne(e);
        int r = 2 * e * ROW + GAIN;
        double most = Double.NEGATIVE_INFINITY;
        int best = 0;
        for (int k = 0; k < 4; k++) {
            rows[r] = k & 1;
            rows[r + ROW] = k >> 1;
            double value = solveOne(e);
            if (value <= most) continue;
            most = value;
            best = k;
        }
        rows[r] = best & 1;
        rows[r + ROW] = best >> 1;
        return most;
    }

    private double solveOne(int e) {
        double x = axis(e, 0, 0.0, 0.0, hold);
        double cx = hold[0];
        double z = axis(e, 1, 0.0, 0.0, hold);
        double cz = hold[0];
        double best = x + z + thrust(e, cx, cz);
        turn[0] = 0.0;
        turn[1] = 0.0;
        turnSpeed[0] = 0.0;
        turnSpeed[1] = 0.0;
        for (int round = 0; round < 2; round++) {
            boolean better = false;
            for (int a = 0; a < 2; a++) {
                int r = (2 * e + a) * ROW;
                boolean up = rows[r + NEXT_HIGH] < Double.POSITIVE_INFINITY;
                boolean down = rows[r + NEXT_LOW] > Double.NEGATIVE_INFINITY;
                double speedHint = soft[e] ? 0.0 : hint[2 * (2 * e + a) + 1];
                if (!up && !down && speedHint == 0) continue;
                int n = from[e] * DIM;
                int t = to[e] * DIM;
                double cw = rows[r + GAIN] * weight[t + a] + rows[r + KEEP] * weight[t + 2 + a];
                picks[0] = rows[r + HOLD] * weight[t + a] - weight[n + a];
                picks[1] = cw - weight[n + 2 + a];
                picks[2] = cw;
                picks[3] = 0.5 * (picks[0] + picks[1]);
                picks[4] = 0.0;
                picks[5] = soft[e] ? 0.0 : hint[2 * (2 * e + a)];
                picks[6] = 0.0;
                double other = a == 0 ? z : x;
                double cross = a == 0 ? cz : cx;
                for (int i = 0; i < (speedHint == 0 ? 6 : 7); i++) {
                    double m = picks[i];
                    double k = i > 4 ? speedHint : 0.0;
                    if (m > 0 && !up || m < 0 && !down) continue;
                    double own = axis(e, a, m, k, hold);
                    double sum = own + other + (a == 0 ? thrust(e, hold[0], cross) : thrust(e, cross, hold[0]));
                    if (sum >= best - 1.0e-12) continue;
                    best = sum;
                    better = true;
                    turn[a] = m;
                    turnSpeed[a] = k;
                    if (a == 0) {
                        x = own;
                        cx = hold[0];
                    } else {
                        z = own;
                        cz = hold[0];
                    }
                }
            }
            if (!better) break;
        }
        return best;
    }

    private void states(int e) {
        solve(e);
        if (soft[e]) solveOne(e);
        axis(e, 0, turn[0], turnSpeed[0], hold);
        double cx = hold[0];
        axis(e, 1, turn[1], turnSpeed[1], hold);
        double cz = hold[0];
        thrust(e, cx, cz);
        double ux = spot[0];
        double uz = spot[1];
        int n = from[e] * DIM;
        int t = to[e] * DIM;
        for (int a = 0; a < 2; a++) {
            int r = (2 * e + a) * ROW;
            double m = turn[a];
            double cw = rows[r + GAIN] * weight[t + a] + rows[r + KEEP] * weight[t + 2 + a] - m - turnSpeed[a];
            double p = pick(rows[r + HOLD] * weight[t + a] - weight[n + a] - m, rows[r + PLACE_LOW], rows[r + PLACE_HIGH]);
            double low = box[2 * (n + 2 + a)];
            double high = box[2 * (n + 2 + a) + 1];
            double v;
            double w;
            if (clamped(e, a)) {
                v = pick(-weight[n + 2 + a], low, high);
                w = Math.signum(cw) * clamp[e];
            } else {
                double stop = rows[r + CREEP];
                int kind = slow(low, high, stop);
                double runLow = kind == BOTH ? runLow(low, stop) : low;
                double runHigh = kind == BOTH ? runHigh(high, stop) : high;
                boolean still = kind == STOPS || kind == BOTH && most(cw - weight[n + 2 + a], runLow, runHigh) < most(-weight[n + 2 + a], Math.max(low, -stop), Math.min(high, stop));
                v = still ? pick(-weight[n + 2 + a], Math.max(low, -stop), Math.min(high, stop)) : pick(cw - weight[n + 2 + a], runLow, runHigh);
                w = (still ? 0.0 : v) + (a == 0 ? ux : uz);
            }
            leave[a] = p;
            leave[2 + a] = v;
            arrive[a] = rows[r + HOLD] * p + rows[r + GAIN] * w + rows[r + SHIFT];
            arrive[2 + a] = rows[r + KEEP] * w;
        }
    }

    double value() {
        passes++;
        for (int n = 0; n < nodes; n++) {
            back[n] = Double.NEGATIVE_INFINITY;
            next[n] = -1;
            if (!end[n] || !nodeOpen[n]) continue;
            double sum = 0.0;
            for (int d = 0; d < DIM; d++) sum += most(-weight[n * DIM + d], box[2 * (n * DIM + d)], box[2 * (n * DIM + d) + 1]);
            back[n] = sum;
        }
        for (int i = liveCount - 1; i >= 0; i--) {
            int e = live[i];
            double c = solve(e);
            if (Double.isNaN(c)) return last = Double.POSITIVE_INFINITY;
            cost[e] = c;
            double sum = c + back[to[e]];
            if (sum > back[from[e]]) {
                back[from[e]] = sum;
                next[from[e]] = e;
            }
        }
        return last = head() + back[0];
    }

    private double head() {
        double sum = 0.0;
        for (int d = 0; d < DIM; d++) sum += most(weight[d], box[2 * d], box[2 * d + 1]);
        return sum;
    }

    int next(int n) {
        return next[n];
    }

    void forward() {
        Arrays.fill(front, Double.NEGATIVE_INFINITY);
        Arrays.fill(prior, -1);
        front[0] = head();
        for (int i = 0; i < liveCount; i++) {
            int e = live[i];
            double sum = front[from[e]] + cost[e];
            if (sum <= front[to[e]]) continue;
            front[to[e]] = sum;
            prior[to[e]] = e;
        }
    }

    double through(int n) {
        return nodeOpen[n] ? front[n] + back[n] : Double.NEGATIVE_INFINITY;
    }

    ExactRivalMix.Way way(int n) {
        int[] before = new int[nodes];
        int count = 0;
        for (int m = n; prior[m] >= 0; m = from[prior[m]]) before[count++] = prior[m];
        int[] path = new int[nodes];
        for (int i = 0; i < count; i++) path[i] = before[count - 1 - i];
        for (int m = n; next[m] >= 0; m = to[next[m]]) path[count++] = next[m];
        return way(Arrays.copyOf(path, count));
    }

    ExactRivalMix.Way way() {
        return way(worst());
    }

    private ExactRivalMix.Way way(int[] path) {
        double[] gap = new double[(path.length + 1) * DIM];
        double[] out = new double[path.length * DIM];
        double[] in = new double[path.length * DIM];
        for (int d = 0; d < DIM; d++) gap[d] = pick(weight[d], box[2 * d], box[2 * d + 1]);
        for (int i = 0; i < path.length; i++) {
            states(path[i]);
            for (int d = 0; d < DIM; d++) {
                gap[i * DIM + d] -= leave[d];
                gap[(i + 1) * DIM + d] = arrive[d];
                out[i * DIM + d] = leave[d];
                in[i * DIM + d] = arrive[d];
            }
        }
        int last = to[path[path.length - 1]] * DIM;
        for (int d = 0; d < DIM; d++) gap[path.length * DIM + d] -= pick(-weight[last + d], box[2 * (last + d)], box[2 * (last + d) + 1]);
        return new ExactRivalMix.Way(path, gap, out, in);
    }

    boolean holds(ExactRivalMix.Way way) {
        for (int i = 0; i < way.edges.length; i++) {
            int e = way.edges[i];
            if (!edgeOpen[e]) return false;
            for (int d = 0; d < DIM; d++) {
                int b = from[e] * DIM + d;
                double low = d < 2 ? Math.max(box[2 * b], rows[(2 * e + d) * ROW + PLACE_LOW]) : box[2 * b];
                double high = d < 2 ? Math.min(box[2 * b + 1], rows[(2 * e + d) * ROW + PLACE_HIGH]) : box[2 * b + 1];
                if (way.leave[i * DIM + d] < low - 1.0e-7 || way.leave[i * DIM + d] > high + 1.0e-7) return false;
            }
        }
        return true;
    }

    int shrink() {
        forward();
        int killed = 0;
        for (int i = 0; i < liveCount; i++) {
            int e = live[i];
            if (front[from[e]] + cost[e] + back[to[e]] >= -DEAD) continue;
            edgeOpen[e] = false;
            killed++;
        }
        for (int n = 0; n < nodes; n++) {
            if (!nodeOpen[n]) continue;
            if (front[n] + back[n] < -DEAD) nodeOpen[n] = false;
            else tighten(n);
        }
        prune();
        return killed;
    }

    private void tighten(int n) {
        double top = front[n] + DEAD;
        double bottom = -back[n] - DEAD;
        double most = 0.0;
        double least = 0.0;
        for (int d = 0; d < DIM; d++) {
            int i = n * DIM + d;
            most += most(weight[i], box[2 * i], box[2 * i + 1]);
            least -= most(-weight[i], box[2 * i], box[2 * i + 1]);
        }
        for (int d = 0; d < DIM; d++) {
            int i = n * DIM + d;
            double c = weight[i];
            if (Math.abs(c) < 1.0e-9) continue;
            double low = box[2 * i];
            double high = box[2 * i + 1];
            double ownMost = most(c, low, high);
            double ownLeast = -most(-c, low, high);
            double upper = top - (least - ownLeast);
            double lower = bottom - (most - ownMost);
            double newHigh = Math.min(high, c > 0 ? upper / c : lower / c);
            double newLow = Math.max(low, c > 0 ? lower / c : upper / c);
            if (newLow > newHigh) {
                nodeOpen[n] = false;
                return;
            }
            box[2 * i] = newLow;
            box[2 * i + 1] = newHigh;
            most += most(c, newLow, newHigh) - ownMost;
            least += -most(-c, newLow, newHigh) - ownLeast;
        }
    }

    private double[][] within(double[][] heights, int e) {
        double[][] out = new double[0][];
        for (double[] h : heights) {
            double low = Math.max(h[0], lift[LIFT * e]);
            double high = Math.min(h[1], lift[LIFT * e + 1]);
            if (low <= high + LEVEL) out = with(out, Math.min(low, high), Math.max(low, high));
        }
        return out;
    }

    private static double[][] with(double[][] heights, double low, double high) {
        List<double[]> all = new ArrayList<double[]>();
        boolean placed = false;
        for (double[] h : heights) {
            if (h[1] < low - LEVEL) all.add(h);
            else if (h[0] > high + LEVEL) {
                if (!placed) all.add(new double[] {low, high});
                placed = true;
                all.add(h);
            } else {
                low = Math.min(low, h[0]);
                high = Math.max(high, h[1]);
            }
        }
        if (!placed) all.add(new double[] {low, high});
        while (all.size() > HEIGHTS) {
            int near = 0;
            for (int i = 1; i + 1 < all.size(); i++) if (all.get(i + 1)[0] - all.get(i)[1] < all.get(near + 1)[0] - all.get(near)[1]) near = i;
            double[] upper = all.remove(near + 1);
            all.set(near, new double[] {all.get(near)[0], upper[1]});
        }
        return all.toArray(new double[0][]);
    }

    private void heights() {
        if (lift == null) return;
        double[][][] reached = new double[nodes][0][];
        double[][][] wanted = new double[nodes][0][];
        double[][] all = {{Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY}};
        reached[0] = all;
        for (int i = 0; i < liveCount; i++) {
            int e = live[i];
            double[][] own = within(reached[from[e]], e);
            if (own.length == 0) continue;
            double move = lift[LIFT * e + 2];
            if (lift[LIFT * e + 3] > 0) reached[to[e]] = with(reached[to[e]], move, move);
            else for (double[] h : own) reached[to[e]] = with(reached[to[e]], h[0] + move, h[1] + move);
        }
        boolean shut = false;
        for (int n = 0; n < nodes; n++) if (end[n]) wanted[n] = all;
        for (int i = liveCount - 1; i >= 0; i--) {
            int e = live[i];
            double move = lift[LIFT * e + 2];
            double[][] own = new double[0][];
            for (double[] h : wanted[to[e]]) {
                if (lift[LIFT * e + 3] > 0) {
                    if (h[0] <= move + LEVEL && h[1] >= move - LEVEL) own = all;
                } else own = with(own, h[0] - move, h[1] - move);
            }
            own = within(own, e);
            boolean met = false;
            for (double[] h : own) {
                for (double[] o : reached[from[e]]) {
                    double low = Math.max(h[0], o[0]);
                    double high = Math.min(h[1], o[1]);
                    if (low > high + LEVEL) continue;
                    met = true;
                    wanted[from[e]] = with(wanted[from[e]], Math.min(low, high), Math.max(low, high));
                }
            }
            if (met) continue;
            edgeOpen[e] = false;
            shut = true;
        }
        if (shut) reach();
    }

    private void prune() {
        reach();
        heights();
        for (int round = 0; round < 6; round++) {
            for (int e = 0; e < edges; e++) {
                if (!edgeOpen[e]) continue;
                if (!nodeOpen[from[e]] || !nodeOpen[to[e]] || !fits(e)) edgeOpen[e] = false;
            }
            reach();
            if (squeeze() < 1.0e-3) break;
        }
        reach();
    }

    private void reach() {
        boolean[] seen = new boolean[nodes];
        seen[0] = nodeOpen[0];
        for (int e = 0; e < edges; e++) if (edgeOpen[e] && seen[from[e]]) seen[to[e]] = true;
        boolean[] leads = new boolean[nodes];
        for (int n = 0; n < nodes; n++) leads[n] = end[n] && seen[n] && nodeOpen[n];
        for (int e = edges - 1; e >= 0; e--) if (edgeOpen[e] && seen[from[e]] && leads[to[e]]) leads[from[e]] = true;
        liveCount = 0;
        for (int n = 0; n < nodes; n++) nodeOpen[n] &= leads[n] && seen[n];
        for (int e = 0; e < edges; e++) {
            edgeOpen[e] &= nodeOpen[from[e]] && nodeOpen[to[e]];
            if (edgeOpen[e]) live[liveCount++] = e;
        }
    }

    private double squeeze() {
        double[] in = new double[2 * DIM * nodes];
        double[] out = new double[2 * DIM * nodes];
        for (int i = 0; i < in.length; i += 2) {
            in[i] = out[i] = Double.POSITIVE_INFINITY;
            in[i + 1] = out[i + 1] = Double.NEGATIVE_INFINITY;
        }
        for (int i = 0; i < liveCount; i++) {
            int e = live[i];
            for (int d = 0; d < DIM; d++) {
                int s = 4 * (e * DIM + d);
                int n = 2 * (from[e] * DIM + d);
                int t = 2 * (to[e] * DIM + d);
                out[n] = Math.min(out[n], span[s]);
                out[n + 1] = Math.max(out[n + 1], span[s + 1]);
                in[t] = Math.min(in[t], span[s + 2]);
                in[t + 1] = Math.max(in[t + 1], span[s + 3]);
            }
        }
        double most = 0.0;
        for (int n = 0; n < nodes; n++) {
            if (!nodeOpen[n]) continue;
            for (int d = 0; d < DIM; d++) {
                int i = 2 * (n * DIM + d);
                double low = box[i];
                double high = box[i + 1];
                if (n != 0) {
                    low = Math.max(low, in[i] - ROUND);
                    high = Math.min(high, in[i + 1] + ROUND);
                }
                if (!end[n]) {
                    low = Math.max(low, out[i] - ROUND);
                    high = Math.min(high, out[i + 1] + ROUND);
                }
                if (low > high) {
                    if (low > high + 1.0e-7) nodeOpen[n] = false;
                    continue;
                }
                most = Math.max(most, Math.max(low - box[i], box[i + 1] - high));
                box[i] = low;
                box[i + 1] = high;
            }
        }
        return most;
    }

    private boolean fits(int e) {
        for (int a = 0; a < 2; a++) {
            int r = (2 * e + a) * ROW;
            int n = 2 * (from[e] * DIM + a);
            int t = 2 * (to[e] * DIM + a);
            boolean free = !soft[e] && rows[r + GAIN] == 1.0 && rows[r + HOLD] == 1.0;
            if (free) {
                rows[r + NEXT_LOW] = Math.max(rows[r + NEXT_LOW], box[t] - rows[r + SHIFT] - ROUND);
                rows[r + NEXT_HIGH] = Math.min(rows[r + NEXT_HIGH], box[t + 1] - rows[r + SHIFT] + ROUND);
            }
            boolean loose = clamped(e, a);
            double pLow = Math.max(rows[r + PLACE_LOW], box[n]);
            double pHigh = Math.min(rows[r + PLACE_HIGH], box[n + 1]);
            double drift = slow(e, a) == RUNS ? 0.0 : rows[r + CREEP];
            double up = thrust(e, a == 0 ? 1 : 0, a) + drift;
            double down = thrust(e, a == 0 ? -1 : 0, -a) + drift;
            double wLow = loose ? -clamp[e] : box[n + 4] - down;
            double wHigh = loose ? clamp[e] : box[n + 5] + up;
            double keep = rows[r + KEEP];
            if (keep > 0) {
                wLow = Math.max(wLow, box[t + 4] / keep - ROUND);
                wHigh = Math.min(wHigh, box[t + 5] / keep + ROUND);
            }
            if (soft[e]) {
                pLow = Math.max(pLow, box[t] - Math.max(0.0, wHigh));
                pHigh = Math.min(pHigh, box[t + 1] - Math.min(0.0, wLow));
            }
            pLow = Math.max(pLow, rows[r + NEXT_LOW] - wHigh);
            pHigh = Math.min(pHigh, rows[r + NEXT_HIGH] - wLow);
            wLow = Math.max(wLow, rows[r + NEXT_LOW] - pHigh);
            wHigh = Math.min(wHigh, rows[r + NEXT_HIGH] - pLow);
            if (pLow > pHigh + 1.0e-9 || wLow > wHigh + 1.0e-9) {
                why = "edge " + from[e] + ">" + to[e] + " tick " + tick[from[e]] + " axis " + a + " place " + pLow + " " + pHigh + " move " + wLow + " " + wHigh + " from " + box[n] + " " + box[n + 1] + " speed " + box[n + 4] + " " + box[n + 5]
                        + " to " + box[t] + " " + box[t + 1] + " speed " + box[t + 4] + " " + box[t + 5] + " next " + rows[r + NEXT_LOW] + " " + rows[r + NEXT_HIGH] + " soft " + soft[e] + " free " + free;
                return false;
            }
            if (pLow > pHigh) pLow = pHigh = 0.5 * (pLow + pHigh);
            if (wLow > wHigh) wLow = wHigh = 0.5 * (wLow + wHigh);
            rows[r + PLACE_LOW] = pLow;
            rows[r + PLACE_HIGH] = pHigh;
            int s = 4 * (e * DIM + a);
            span[s] = pLow;
            span[s + 1] = pHigh;
            if (soft[e]) {
                span[s + 2] = Math.min(pLow, pLow + wLow);
                span[s + 3] = Math.max(pHigh, pHigh + wHigh);
            } else if (free) {
                span[s + 2] = rows[r + SHIFT] + Math.max(rows[r + NEXT_LOW], pLow + wLow);
                span[s + 3] = rows[r + SHIFT] + Math.min(rows[r + NEXT_HIGH], pHigh + wHigh);
            } else {
                span[s + 2] = rows[r + SHIFT] + most(-rows[r + HOLD], pLow, pHigh) * -1.0 + (rows[r + GAIN] > 0 ? wLow : 0.0);
                span[s + 3] = rows[r + SHIFT] + most(rows[r + HOLD], pLow, pHigh) + (rows[r + GAIN] > 0 ? wHigh : 0.0);
            }
            s += 8;
            span[s] = loose ? box[n + 4] : Math.max(box[n + 4], wLow - up);
            span[s + 1] = loose ? box[n + 5] : Math.min(box[n + 5], wHigh + down);
            span[s + 2] = keep * wLow;
            span[s + 3] = keep * wHigh;
            if (span[s] > span[s + 1]) {
                if (span[s] > span[s + 1] + 1.0e-9) return false;
                span[s] = span[s + 1] = 0.5 * (span[s] + span[s + 1]);
            }
        }
        return true;
    }

    ExactRivalField along(boolean[] kept) {
        boolean[] own = edgeOpen.clone();
        for (int e = 0; e < edges; e++) own[e] &= kept[e];
        ExactRivalField out = new ExactRivalField(box.clone(), tick, end, from, to, rows.clone(), push, clamp, soft, nodeOpen, own, new boolean[nodes], lift);
        hand(out);
        return out;
    }

    ExactRivalField only(boolean[] shut, double[] tighter) {
        ExactRivalField out = new ExactRivalField(tighter == null ? box.clone() : tighter, tick, end, from, to, rows.clone(), push, clamp, soft, nodeOpen, edgeOpen, shut, lift);
        hand(out);
        return out;
    }

    ExactRivalField compact() {
        int[] at = new int[nodes];
        int n = 0;
        for (int i = 0; i < nodes; i++) at[i] = nodeOpen[i] ? n++ : -1;
        int m = 0;
        for (int e = 0; e < edges; e++) if (edgeOpen[e]) m++;
        double[] newBox = new double[2 * DIM * n];
        int[] newTick = new int[n];
        boolean[] newEnd = new boolean[n];
        for (int i = 0; i < nodes; i++) {
            if (at[i] < 0) continue;
            System.arraycopy(box, 2 * DIM * i, newBox, 2 * DIM * at[i], 2 * DIM);
            newTick[at[i]] = tick[i];
            newEnd[at[i]] = end[i];
        }
        int[] newFrom = new int[m];
        int[] newTo = new int[m];
        double[] newRows = new double[2 * ROW * m];
        double[] newPush = new double[m];
        double[] newClamp = new double[m];
        boolean[] newSoft = new boolean[m];
        boolean[] newJump = new boolean[m];
        double[] newArc = arc == null ? null : new double[3 * m];
        double[] newLift = lift == null ? null : new double[LIFT * m];
        int k = 0;
        for (int e = 0; e < edges; e++) {
            if (!edgeOpen[e]) continue;
            newFrom[k] = at[from[e]];
            newTo[k] = at[to[e]];
            System.arraycopy(rows, 2 * ROW * e, newRows, 2 * ROW * k, 2 * ROW);
            newPush[k] = push[e];
            newClamp[k] = clamp[e];
            newSoft[k] = soft[e];
            newJump[k] = jump != null && jump[e];
            if (arc != null) System.arraycopy(arc, 3 * e, newArc, 3 * k, 3);
            if (lift != null) System.arraycopy(lift, LIFT * e, newLift, LIFT * k, LIFT);
            k++;
        }
        ExactRivalField out = new ExactRivalField(newBox, newTick, newEnd, newFrom, newTo, newRows, newPush, newClamp, newSoft, null, null, null, newLift);
        for (int i = 0; i < nodes; i++) if (at[i] >= 0) out.origin[at[i]] = origin[i];
        out.jump = newJump;
        out.arc = newArc;
        return out;
    }

    int[] worst() {
        int[] out = new int[nodes];
        int count = 0;
        int n = 0;
        while (next[n] >= 0) {
            out[count++] = next[n];
            n = to[next[n]];
        }
        return Arrays.copyOf(out, count);
    }

    ExactRivalField split(java.util.List<ExactRivalMix.Way> ways, int most, double share) {
        for (ExactRivalMix.Way w : ways) {
            if (w.share <= 0) continue;
            for (int i = 0; i < w.edges.length; i++) {
                int e = w.edges[i];
                double all = use[e] + w.share;
                for (int d = 0; d < DIM; d++) came[e * DIM + d] += w.share / all * (w.arrive[i * DIM + d] - came[e * DIM + d]);
                use[e] = all;
            }
        }
        double[] flow = new double[nodes];
        double[] mean = new double[nodes * DIM];
        double[] spread = new double[nodes * DIM];
        double whole = 0.0;
        for (int i = 0; i < liveCount; i++) {
            int e = live[i];
            int n = to[e];
            flow[n] += use[e];
            if (from[e] == 0) whole += use[e];
            for (int d = 0; d < DIM; d++) mean[n * DIM + d] += use[e] * came[e * DIM + d];
        }
        for (int i = 0; i < liveCount; i++) {
            int e = live[i];
            int n = to[e];
            if (flow[n] <= 0) continue;
            for (int d = 0; d < DIM; d++) {
                double off = came[e * DIM + d] - mean[n * DIM + d] / flow[n];
                spread[n * DIM + d] += use[e] * off * off * (d < 2 ? 1.0 : SPEED_SCALE) / whole;
            }
        }
        double[] worth = new double[nodes];
        double top = 0.0;
        for (int n = 0; n < nodes; n++) {
            if (!nodeOpen[n] || flow[n] <= 0) continue;
            for (int d = 0; d < DIM; d++) worth[n] += spread[n * DIM + d];
            top = Math.max(top, worth[n]);
        }
        boolean[] twice = new boolean[nodes];
        for (int k = 0; k < most; k++) {
            int best = -1;
            for (int n = 0; n < nodes; n++) if (!twice[n] && worth[n] > share * top && worth[n] > 0 && (best < 0 || worth[n] > worth[best])) best = n;
            if (best < 0) break;
            twice[best] = true;
        }
        int[] first = new int[nodes];
        int[] second = new int[nodes];
        int[] sorted = byTick();
        int count = 0;
        for (int n : sorted) {
            first[n] = second[n] = -1;
            if (!nodeOpen[n]) continue;
            first[n] = count++;
            if (twice[n]) second[n] = count++;
        }
        double[] newBox = new double[count * 2 * DIM];
        double[] newWeight = new double[count * DIM];
        int[] newTick = new int[count];
        boolean[] newEnd = new boolean[count];
        int[] newOrigin = new int[count];
        for (int n = 0; n < nodes; n++) {
            for (int at : new int[] {first[n], second[n]}) {
                if (at < 0) continue;
                System.arraycopy(box, n * 2 * DIM, newBox, at * 2 * DIM, 2 * DIM);
                System.arraycopy(weight, n * DIM, newWeight, at * DIM, DIM);
                newTick[at] = tick[n];
                newEnd[at] = end[n];
                newOrigin[at] = origin[n];
            }
        }
        java.util.List<int[]> list = new java.util.ArrayList<int[]>();
        for (int i = 0; i < liveCount; i++) {
            int e = live[i];
            int n = to[e];
            int target = first[n];
            if (twice[n]) {
                int axis = 0;
                for (int d = 1; d < DIM; d++) if (spread[n * DIM + d] > spread[n * DIM + axis]) axis = d;
                if (use[e] <= 0) states(e);
                double at = use[e] > 0 ? came[e * DIM + axis] : arrive[axis];
                if (at > mean[n * DIM + axis] / flow[n]) target = second[n];
            }
            list.add(new int[] {first[from[e]], target, e});
            if (second[from[e]] >= 0) list.add(new int[] {second[from[e]], target, e});
        }
        java.util.Collections.sort(list, new java.util.Comparator<int[]>() {
            @Override
            public int compare(int[] a, int[] b) {
                return Integer.compare(a[0], b[0]);
            }
        });
        int m = list.size();
        int[] newFrom = new int[m];
        int[] newTo = new int[m];
        double[] newRows = new double[m * 2 * ROW];
        double[] newPush = new double[m];
        double[] newClamp = new double[m];
        boolean[] newSoft = new boolean[m];
        for (int i = 0; i < m; i++) {
            int e = list.get(i)[2];
            newFrom[i] = list.get(i)[0];
            newTo[i] = list.get(i)[1];
            System.arraycopy(rows, e * 2 * ROW, newRows, i * 2 * ROW, 2 * ROW);
            newPush[i] = push[e];
            newClamp[i] = clamp[e];
            newSoft[i] = soft[e];
        }
        ExactRivalField out = new ExactRivalField(newBox, newTick, newEnd, newFrom, newTo, newRows, newPush, newClamp, newSoft);
        System.arraycopy(newWeight, 0, out.weight, 0, newWeight.length);
        System.arraycopy(newOrigin, 0, out.origin, 0, count);
        for (int i = 0; i < m; i++) System.arraycopy(came, list.get(i)[2] * DIM, out.came, i * DIM, DIM);
        out.passes = passes;
        out.became = new int[2 * edges][];
        for (int i = 0; i < m; i++) {
            int e = list.get(i)[2];
            out.became[2 * e + (list.get(i)[0] == first[from[e]] ? 0 : 1)] = new int[] {i, twice[to[e]] && newTo[i] == second[to[e]] ? 1 : 0};
        }
        return out;
    }

    private int[] byTick() {
        Integer[] all = new Integer[nodes];
        for (int n = 0; n < nodes; n++) all[n] = n;
        Arrays.sort(all, new java.util.Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                return a.intValue() == b.intValue() ? 0 : tick[a] != tick[b] ? Integer.compare(tick[a], tick[b]) : Integer.compare(a, b);
            }
        });
        int[] out = new int[nodes];
        for (int i = 0; i < nodes; i++) out[i] = all[i];
        return out;
    }
}
