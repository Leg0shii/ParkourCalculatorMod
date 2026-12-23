package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class ExactRivalField {

    static final int HINTS = 4;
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

    private static final double BENT = 1.0e-7;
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
    final double[] arc;
    final byte[] jump;
    final byte[] mode;
    final byte[] fixed;
    final double[] drive;
    final double[] whole;
    final int[] base;
    private final double[] spot = new double[2];
    private int[] prior;
    final int[] origin;
    private final double[] use;
    private final double[] came;
    final double[] hint;
    private final double[] span;
    private final double[][] kept;
    static final int LIFT = 4;
    private static final int HEIGHTS = 12;
    private static final double LEVEL = 1.0e-8;
    final double[] lift;
    double last;

    static final class More {
        double[] arc;
        byte[] jump;
        byte[] mode;
        byte[] fixed;
        double[] drive;
        double[] whole;
        int[] base;

        static More of(int edges) {
            More out = new More();
            out.arc = new double[3 * edges];
            out.jump = new byte[edges];
            out.mode = new byte[2 * edges];
            out.fixed = new byte[2 * edges];
            out.drive = new double[4 * edges];
            for (int i = 0; i < out.drive.length; i++) out.drive[i] = i % 2 == 0 ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY;
            return out;
        }
    }

    ExactRivalField(double[] box, int[] tick, boolean[] end, int[] from, int[] to, double[] rows, double[] push, double[] clamp, boolean[] soft) {
        this(box, tick, end, from, to, rows, push, clamp, soft, null, null, null, null, More.of(from.length));
    }

    private ExactRivalField(double[] box, int[] tick, boolean[] end, int[] from, int[] to, double[] rows, double[] push, double[] clamp, boolean[] soft, boolean[] openNodes, boolean[] openEdges, boolean[] shut, double[] lift, More more) {
        this.lift = lift;
        arc = more.arc;
        jump = more.jump;
        mode = more.mode;
        fixed = more.fixed;
        drive = more.drive;
        whole = more.whole == null ? push : more.whole;
        base = more.base;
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
        hint = new double[HINTS * 2 * edges];
        span = new double[4 * DIM * edges];
        kept = new double[2 * edges][];
        origin = new int[nodes];
        for (int n = 0; n < nodes; n++) origin[n] = n;
        prune();
    }

    static ExactRivalField of(double[] box, int[] tick, boolean[] end, int[] from, int[] to, double[] rows, double[] push, double[] clamp, boolean[] soft, int[] origin, More more, double[] lift) {
        ExactRivalField out = new ExactRivalField(box, tick, end, from, to, rows, push, clamp, soft, null, null, null, lift, more);
        System.arraycopy(origin, 0, out.origin, 0, out.nodes);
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
        if (arc[3 * e + 1] <= 0 || size == 0) return push[e] * size;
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

    double lands(int e, int a) {
        int r = (2 * e + a) * ROW;
        return soft[e] ? rows[r + GAIN] : part(r);
    }

    boolean loose(int e, int a) {
        return soft[e] && fixed[2 * e + a] == 0 && rows[(2 * e + a) * ROW + HOLD] > 0;
    }

    double wantLow(int e, int a) {
        return Math.max(drive[4 * e + 2 * a], box[2 * (to[e] * DIM + 2 + a)] / rows[(2 * e + a) * ROW + KEEP]);
    }

    double wantHigh(int e, int a) {
        return Math.min(drive[4 * e + 2 * a + 1], box[2 * (to[e] * DIM + 2 + a) + 1] / rows[(2 * e + a) * ROW + KEEP]);
    }

    boolean ringed(int e) {
        return arc[3 * e + 1] > 0;
    }

    private More more() {
        More out = new More();
        out.arc = arc;
        out.jump = jump;
        out.mode = mode;
        out.fixed = fixed;
        out.drive = drive;
        out.whole = whole;
        out.base = base;
        return out;
    }

    ExactRivalField with(List<ExactRivalCut> cuts) {
        double[] newBox = box.clone();
        boolean[] shut = new boolean[nodes];
        boolean[] own = edgeOpen.clone();
        double[] newPush = push.clone();
        More more = more();
        more.arc = arc.clone();
        more.mode = mode.clone();
        more.fixed = fixed.clone();
        more.drive = drive.clone();
        more.whole = whole.clone();
        double[] newRows = rows.clone();
        more.jump = jump.clone();
        for (ExactRivalCut cut : cuts) cut.on(this, newBox, shut, own, more, newPush, newRows);
        ExactRivalField out = new ExactRivalField(newBox, tick, end, from, to, newRows, newPush, clamp, soft, nodeOpen, own, shut, lift, more);
        System.arraycopy(origin, 0, out.origin, 0, nodes);
        return out;
    }

    ExactRivalField later(int first) {
        int[] at = new int[nodes];
        Arrays.fill(at, -1);
        int many = 1;
        int lead = -1;
        for (int n = 0; n < nodes; n++) {
            if (!nodeOpen[n]) continue;
            if (end[n] && tick[n] <= first) return null;
            if (tick[n] < first) continue;
            if (tick[n] == first) {
                at[n] = 0;
                if (lead < 0) lead = n;
            } else {
                at[n] = many++;
            }
        }
        if (lead < 0) return null;
        double[] ownBox = new double[2 * DIM * many];
        int[] ownTick = new int[many];
        boolean[] ownEnd = new boolean[many];
        int[] ownOrigin = new int[many];
        System.arraycopy(box, 2 * DIM * lead, ownBox, 0, 2 * DIM);
        ownTick[0] = first;
        ownOrigin[0] = origin[lead];
        for (int n = 0; n < nodes; n++) {
            if (at[n] < 0) continue;
            if (at[n] == 0) {
                for (int i = 0; i < 2 * DIM; i += 2) {
                    ownBox[i] = Math.min(ownBox[i], box[2 * DIM * n + i]);
                    ownBox[i + 1] = Math.max(ownBox[i + 1], box[2 * DIM * n + i + 1]);
                }
                continue;
            }
            System.arraycopy(box, 2 * DIM * n, ownBox, 2 * DIM * at[n], 2 * DIM);
            ownTick[at[n]] = tick[n];
            ownEnd[at[n]] = end[n];
            ownOrigin[at[n]] = origin[n];
        }
        int[] pick = new int[edges];
        int ways = 0;
        for (int side = 0; side < 2; side++) {
            for (int e = 0; e < edges; e++) {
                if (edgeOpen[e] && at[from[e]] >= 0 && at[to[e]] > 0 && at[from[e]] == 0 == (side == 0)) pick[ways++] = e;
            }
        }
        int[] ownFrom = new int[ways];
        int[] ownTo = new int[ways];
        double[] ownPush = new double[ways];
        double[] ownClamp = new double[ways];
        boolean[] ownSoft = new boolean[ways];
        double[] ownRows = new double[2 * ROW * ways];
        double[] ownLift = lift == null ? null : new double[LIFT * ways];
        More more = More.of(ways);
        more.whole = new double[ways];
        for (int i = 0; i < ways; i++) {
            int e = pick[i];
            ownFrom[i] = at[from[e]];
            ownTo[i] = at[to[e]];
            ownPush[i] = push[e];
            ownClamp[i] = clamp[e];
            ownSoft[i] = soft[e];
            System.arraycopy(rows, 2 * ROW * e, ownRows, 2 * ROW * i, 2 * ROW);
            if (lift != null) System.arraycopy(lift, LIFT * e, ownLift, LIFT * i, LIFT);
            System.arraycopy(arc, 3 * e, more.arc, 3 * i, 3);
            more.jump[i] = jump[e];
            System.arraycopy(mode, 2 * e, more.mode, 2 * i, 2);
            System.arraycopy(fixed, 2 * e, more.fixed, 2 * i, 2);
            System.arraycopy(drive, 4 * e, more.drive, 4 * i, 4);
            more.whole[i] = whole[e];
        }
        return of(ownBox, ownTick, ownEnd, ownFrom, ownTo, ownRows, ownPush, ownClamp, ownSoft, ownOrigin, more, ownLift);
    }

    ExactRivalField numbered() {
        More more = more();
        more.base = new int[edges];
        for (int e = 0; e < edges; e++) more.base[e] = e;
        ExactRivalField out = new ExactRivalField(box.clone(), tick, end, from, to, rows.clone(), push, clamp, soft, nodeOpen, edgeOpen, new boolean[nodes], lift, more);
        System.arraycopy(origin, 0, out.origin, 0, nodes);
        return out;
    }

    boolean clamped(int e, int a) {
        int n = from[e] * DIM + 2 + a;
        if (mode[2 * e + a] != ExactRivalCut.LOOSE) return mode[2 * e + a] != ExactRivalCut.INSIDE;
        return clamp[e] < Math.max(box[2 * n + 1], -box[2 * n]) + push[e] + rows[(2 * e + a) * ROW + CREEP];
    }

    double held(int e, int a, int side) {
        int own = mode[2 * e + a];
        return own == ExactRivalCut.TOP || own != ExactRivalCut.BOTTOM && side > 0 ? clamp[e] : -clamp[e];
    }

    double slowest(int e, int a) {
        double low = box[2 * (from[e] * DIM + 2 + a)];
        return mode[2 * e + a] == ExactRivalCut.TOP ? Math.min(box[2 * (from[e] * DIM + 2 + a) + 1], Math.max(low, clamp[e] - push[e] - rows[(2 * e + a) * ROW + CREEP])) : low;
    }

    double fastest(int e, int a) {
        double high = box[2 * (from[e] * DIM + 2 + a) + 1];
        return mode[2 * e + a] == ExactRivalCut.BOTTOM ? Math.max(box[2 * (from[e] * DIM + 2 + a)], Math.min(high, push[e] + rows[(2 * e + a) * ROW + CREEP] - clamp[e])) : high;
    }

    void bend(int e, int a, double[] out) {
        double c = clamp[e];
        double stop = slow(e, a) == RUNS ? 0.0 : rows[(2 * e + a) * ROW + CREEP];
        int own = mode[2 * e + a];
        if (own == ExactRivalCut.TOP) {
            out[0] = stop;
            out[1] = 1.0;
            out[2] = c;
            out[3] = 0.0;
            return;
        }
        if (own == ExactRivalCut.BOTTOM) {
            out[0] = c;
            out[1] = 0.0;
            out[2] = stop;
            out[3] = 1.0;
            return;
        }
        double low = slowest(e, a) - push[e] - stop;
        double high = fastest(e, a) + push[e] + stop;
        bend(low, high, c, stop, out, 0);
        bend(-high, -low, c, stop, out, 2);
    }

    private static void bend(double low, double high, double c, double stop, double[] out, int at) {
        double tilt = 1.0;
        double flat = 0.0;
        if (high <= -c) {
            tilt = 0.0;
            flat = -c;
        } else if (low < -c) {
            double top = Math.min(high, c);
            tilt = (top + c) / (top - low);
            flat = top - tilt * top;
        }
        out[at] = flat + tilt * stop + BENT;
        out[at + 1] = tilt;
    }

    private double axis(int e, int a, double m, double k, double up, double down, double[] out) {
        int r = (2 * e + a) * ROW;
        int n = from[e] * DIM;
        int t = to[e] * DIM;
        double lp = weight[n + a];
        double lv = weight[n + 2 + a];
        double np = weight[t + a];
        double nv = weight[t + 2 + a];
        double cw = carried(e, a, np, m) + rows[r + KEEP] * nv - k;
        double cp = rows[r + HOLD] * np - lp - m;
        double value = rows[r + SHIFT] * np + most(cp, rows[r + PLACE_LOW], rows[r + PLACE_HIGH]);
        if (loose(e, a)) value += (np - m) * kept(e, a)[np > m ? 1 : 3];
        if (m > 0) value += m * rows[r + NEXT_HIGH];
        else if (m < 0) value += m * rows[r + NEXT_LOW];
        if (k > 0) value += k * wantHigh(e, a);
        else if (k < 0) value += k * wantLow(e, a);
        double low = slowest(e, a);
        double high = fastest(e, a);
        if (clamped(e, a)) {
            double pull = 0.0;
            if (up > 0 || down > 0) {
                bend(e, a, bend);
                value += up * bend[0] + down * bend[2];
                cw += down - up;
                pull = up * bend[1] - down * bend[3];
            }
            value += most(cw, held(e, a, 0), held(e, a, 1)) + most(pull - lv, low, high);
            out[0] = pull;
        } else {
            value += speed(cw, lv, low, high, rows[r + CREEP]);
            out[0] = cw;
        }
        return value;
    }

    private double carried(int e, int a, double place, double m) {
        double q = place - m;
        if (!loose(e, a)) return rows[(2 * e + a) * ROW + GAIN] * place - m * lands(e, a);
        return q * kept(e, a)[q > 0 ? 0 : 2];
    }

    double[] kept(int e, int a) {
        double[] out = kept[2 * e + a];
        if (out != null) return out;
        int n = 2 * (from[e] * DIM + 2 + a);
        double drift = slow(e, a) == RUNS ? 0.0 : rows[(2 * e + a) * ROW + CREEP];
        boolean held = clamped(e, a);
        double low = held ? held(e, a, 0) : box[n] - thrust(e, a == 0 ? -1 : 0, -a) - drift;
        double high = held ? held(e, a, 1) : box[n + 1] + thrust(e, a == 0 ? 1 : 0, a) + drift;
        low = Math.max(low, wantLow(e, a)) - BENT;
        high = Math.min(high, wantHigh(e, a)) + BENT;
        if (low >= 0 || high <= 0 || low >= high) out = low >= 0 ? new double[] {1, 0, 0, 0} : new double[] {0, 0, 1, 0};
        else out = new double[] {high / (high - low), -high * low / (high - low), -low / (high - low), low * high / (high - low)};
        kept[2 * e + a] = out;
        return out;
    }

    static int hint(int e, int a) {
        return HINTS * (2 * e + a);
    }

    private final double[] hold = new double[1];
    private final double[] turn = new double[2];
    private final double[] turnSpeed = new double[2];
    private final double[] turnUp = new double[2];
    private final double[] turnDown = new double[2];
    private final double[] bend = new double[4];
    private final double[] picks = new double[7];

    private double solve(int e) {
        double x = axis(e, 0, 0.0, 0.0, 0.0, 0.0, hold);
        double cx = hold[0];
        double z = axis(e, 1, 0.0, 0.0, 0.0, 0.0, hold);
        double cz = hold[0];
        double best = x + z + thrust(e, cx, cz);
        turn[0] = 0.0;
        turn[1] = 0.0;
        turnSpeed[0] = turnSpeed[1] = 0.0;
        turnUp[0] = turnUp[1] = 0.0;
        turnDown[0] = turnDown[1] = 0.0;
        for (int round = 0; round < 2; round++) {
            boolean better = false;
            for (int a = 0; a < 2; a++) {
                int r = (2 * e + a) * ROW;
                boolean up = rows[r + NEXT_HIGH] < Double.POSITIVE_INFINITY;
                boolean down = rows[r + NEXT_LOW] > Double.NEGATIVE_INFINITY;
                int told = hint(e, a);
                double speedHint = hint[told + 1];
                double hintUp = hint[told + 2];
                double hintDown = hint[told + 3];
                if (!up && !down && speedHint == 0 && hintUp == 0 && hintDown == 0) continue;
                int n = from[e] * DIM;
                int t = to[e] * DIM;
                double cw = rows[r + GAIN] * weight[t + a] + rows[r + KEEP] * weight[t + 2 + a];
                picks[0] = rows[r + HOLD] * weight[t + a] - weight[n + a];
                picks[1] = cw - weight[n + 2 + a];
                picks[2] = cw;
                picks[3] = 0.5 * (picks[0] + picks[1]);
                picks[4] = 0.0;
                picks[5] = hint[told];
                picks[6] = 0.0;
                double other = a == 0 ? z : x;
                double cross = a == 0 ? cz : cx;
                for (int i = 0; i < (speedHint == 0 ? 6 : 7); i++) {
                    double m = picks[i];
                    double k = i > 4 ? speedHint : 0.0;
                    if (m > 0 && !up || m < 0 && !down) continue;
                    double u = i > 4 ? hintUp : 0.0;
                    double d = i > 4 ? hintDown : 0.0;
                    double own = axis(e, a, m, k, u, d, hold);
                    double sum = own + other + (a == 0 ? thrust(e, hold[0], cross) : thrust(e, cross, hold[0]));
                    if (sum >= best - 1.0e-12) continue;
                    best = sum;
                    better = true;
                    turn[a] = m;
                    turnSpeed[a] = k;
                    turnUp[a] = u;
                    turnDown[a] = d;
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
        axis(e, 0, turn[0], turnSpeed[0], turnUp[0], turnDown[0], hold);
        double cx = hold[0];
        axis(e, 1, turn[1], turnSpeed[1], turnUp[1], turnDown[1], hold);
        double cz = hold[0];
        thrust(e, cx, cz);
        double ux = spot[0];
        double uz = spot[1];
        int n = from[e] * DIM;
        int t = to[e] * DIM;
        for (int a = 0; a < 2; a++) {
            int r = (2 * e + a) * ROW;
            double m = turn[a];
            double cw = carried(e, a, weight[t + a], m) + rows[r + KEEP] * weight[t + 2 + a] - turnSpeed[a];
            double p = pick(rows[r + HOLD] * weight[t + a] - weight[n + a] - m, rows[r + PLACE_LOW], rows[r + PLACE_HIGH]);
            double low = slowest(e, a);
            double high = fastest(e, a);
            double v;
            double w;
            if (clamped(e, a)) {
                bend(e, a, bend);
                v = pick(turnUp[a] * bend[1] - turnDown[a] * bend[3] - weight[n + 2 + a], low, high);
                w = pick(cw + turnDown[a] - turnUp[a], held(e, a, 0), held(e, a, 1));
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
            int line = weight[t + a] > m ? 0 : 2;
            arrive[a] = rows[r + HOLD] * p + (loose(e, a) ? kept(e, a)[line] * w + kept(e, a)[line + 1] : rows[r + GAIN] * w) + rows[r + SHIFT];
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

    void spare(ExactRivalField from, boolean[] dead) {
        System.arraycopy(from.weight, 0, weight, 0, weight.length);
        System.arraycopy(from.hint, 0, hint, 0, hint.length);
        value();
        forward();
        for (int i = 0; i < liveCount; i++) {
            int e = live[i];
            if (front[this.from[e]] + cost[e] + back[to[e]] < -DEAD) dead[e] = true;
        }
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

    private double part(int r) {
        double gain = rows[r + GAIN];
        return gain > 0.0 && gain < 1.0 ? gain : 1.0;
    }

    private boolean fits(int e) {
        for (int a = 0; a < 2; a++) {
            int r = (2 * e + a) * ROW;
            int n = 2 * (from[e] * DIM + a);
            int t = 2 * (to[e] * DIM + a);
            boolean free = !loose(e, a) && rows[r + GAIN] == 1.0 && rows[r + HOLD] == 1.0;
            if (free || part(r) < 1.0) {
                rows[r + NEXT_LOW] = Math.max(rows[r + NEXT_LOW], box[t] - rows[r + SHIFT] - ROUND);
                rows[r + NEXT_HIGH] = Math.min(rows[r + NEXT_HIGH], box[t + 1] - rows[r + SHIFT] + ROUND);
            }
            boolean loose = clamped(e, a);
            double pLow = Math.max(rows[r + PLACE_LOW], box[n]);
            double pHigh = Math.min(rows[r + PLACE_HIGH], box[n + 1]);
            double drift = slow(e, a) == RUNS ? 0.0 : rows[r + CREEP];
            double up = thrust(e, a == 0 ? 1 : 0, a) + drift;
            double down = thrust(e, a == 0 ? -1 : 0, -a) + drift;
            double wLow = loose ? held(e, a, 0) : box[n + 4] - down;
            double wHigh = loose ? held(e, a, 1) : box[n + 5] + up;
            if (mode[2 * e + a] == ExactRivalCut.TOP && box[n + 5] + up < clamp[e] - ROUND || mode[2 * e + a] == ExactRivalCut.BOTTOM && box[n + 4] - down > ROUND - clamp[e]) return false;
            if (mode[2 * e + a] == ExactRivalCut.INSIDE) {
                wLow = Math.max(wLow, -clamp[e]);
                wHigh = Math.min(wHigh, clamp[e]);
            }
            double keep = rows[r + KEEP];
            if (keep > 0) {
                wLow = Math.max(wLow, wantLow(e, a) - ROUND);
                wHigh = Math.min(wHigh, wantHigh(e, a) + ROUND);
            }
            if (loose(e, a)) {
                double low = Math.max(rows[r + NEXT_LOW], box[t]);
                double high = Math.min(rows[r + NEXT_HIGH], box[t + 1]);
                if (low > high + 1.0e-7) return false;
                pLow = Math.max(pLow, low - Math.max(0.0, wHigh));
                pHigh = Math.min(pHigh, high - Math.min(0.0, wLow));
            } else if (soft[e] && rows[r + GAIN] == 0) {
                pLow = Math.max(pLow, rows[r + NEXT_LOW]);
                pHigh = Math.min(pHigh, rows[r + NEXT_HIGH]);
            } else {
                double gain = part(r);
                pLow = Math.max(pLow, rows[r + NEXT_LOW] - gain * wHigh);
                pHigh = Math.min(pHigh, rows[r + NEXT_HIGH] - gain * wLow);
                wLow = Math.max(wLow, (rows[r + NEXT_LOW] - pHigh) / gain);
                wHigh = Math.min(wHigh, (rows[r + NEXT_HIGH] - pLow) / gain);
            }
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
            if (loose(e, a)) {
                span[s + 2] = Math.max(rows[r + NEXT_LOW], Math.min(pLow, pLow + wLow));
                span[s + 3] = Math.min(rows[r + NEXT_HIGH], Math.max(pHigh, pHigh + wHigh));
            } else if (free) {
                span[s + 2] = rows[r + SHIFT] + Math.max(rows[r + NEXT_LOW], pLow + wLow);
                span[s + 3] = rows[r + SHIFT] + Math.min(rows[r + NEXT_HIGH], pHigh + wHigh);
            } else {
                span[s + 2] = rows[r + SHIFT] + most(-rows[r + HOLD], pLow, pHigh) * -1.0 + rows[r + GAIN] * wLow;
                span[s + 3] = rows[r + SHIFT] + most(rows[r + HOLD], pLow, pHigh) + rows[r + GAIN] * wHigh;
            }
            s += 8;
            span[s] = loose ? slowest(e, a) : Math.max(box[n + 4], wLow - up);
            span[s + 1] = loose ? fastest(e, a) : Math.min(box[n + 5], wHigh + down);
            span[s + 2] = keep * wLow;
            span[s + 3] = keep * wHigh;
            if (span[s] > span[s + 1]) {
                if (span[s] > span[s + 1] + 1.0e-9) return false;
                span[s] = span[s + 1] = 0.5 * (span[s] + span[s + 1]);
            }
        }
        return true;
    }

    ExactRivalField trimmed(boolean[] own, int a, double low, double high, boolean runs) {
        return within(own, 2 + a, low, high, runs);
    }

    double[] span(boolean[] own, int d) {
        double[] out = {Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY};
        for (int n = 0; n < nodes; n++) {
            if (!own[n]) continue;
            out[0] = Math.min(out[0], box[2 * (n * DIM + d)]);
            out[1] = Math.max(out[1], box[2 * (n * DIM + d) + 1]);
        }
        return out;
    }

    ExactRivalField within(boolean[] own, int d, double low, double high, boolean runs) {
        double[] newBox = box.clone();
        double[] newRows = rows.clone();
        boolean[] shut = new boolean[nodes];
        for (int n = 0; n < nodes; n++) {
            if (!own[n]) continue;
            int i = 2 * (n * DIM + d);
            newBox[i] = Math.max(newBox[i], low);
            newBox[i + 1] = Math.min(newBox[i + 1], high);
            if (newBox[i] <= newBox[i + 1]) continue;
            shut[n] = true;
            newBox[i] = newBox[i + 1];
        }
        if (runs) for (int e = 0; e < edges; e++) if (own[from[e]]) newRows[(2 * e + d - 2) * ROW + CREEP] = 0.0;
        return made(newBox, newRows, shut, more());
    }

    ExactRivalField aimed(int t, double middle, double half) {
        More more = more();
        more.arc = arc.clone();
        for (int e = 0; e < edges; e++) {
            if (!edgeOpen[e] || tick[from[e]] != t || !ExactRivalCut.leaps(this, e)) continue;
            more.arc[3 * e] = middle;
            more.arc[3 * e + 1] = half;
            more.arc[3 * e + 2] = ExactRivalCut.inner(push[e]);
        }
        return made(box.clone(), rows.clone(), new boolean[nodes], more);
    }

    private ExactRivalField made(double[] newBox, double[] newRows, boolean[] shut, More more) {
        ExactRivalField out = new ExactRivalField(newBox, tick, end, from, to, newRows, push, clamp, soft, nodeOpen, edgeOpen, shut, lift, more);
        System.arraycopy(origin, 0, out.origin, 0, nodes);
        return out;
    }

    ExactRivalField along(boolean[] kept) {
        boolean[] own = edgeOpen.clone();
        for (int e = 0; e < edges; e++) own[e] &= kept[e];
        ExactRivalField out = new ExactRivalField(box.clone(), tick, end, from, to, rows.clone(), push, clamp, soft, nodeOpen, own, new boolean[nodes], lift, more());
        System.arraycopy(origin, 0, out.origin, 0, nodes);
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
        More more = More.of(m);
        more.whole = new double[m];
        if (base != null) more.base = new int[m];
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
            more.jump[k] = jump[e];
            System.arraycopy(arc, 3 * e, more.arc, 3 * k, 3);
            System.arraycopy(mode, 2 * e, more.mode, 2 * k, 2);
            System.arraycopy(fixed, 2 * e, more.fixed, 2 * k, 2);
            System.arraycopy(drive, 4 * e, more.drive, 4 * k, 4);
            more.whole[k] = whole[e];
            if (base != null) more.base[k] = base[e];
            if (lift != null) System.arraycopy(lift, LIFT * e, newLift, LIFT * k, LIFT);
            k++;
        }
        ExactRivalField out = new ExactRivalField(newBox, newTick, newEnd, newFrom, newTo, newRows, newPush, newClamp, newSoft, null, null, null, newLift, more);
        for (int i = 0; i < nodes; i++) if (at[i] >= 0) out.origin[at[i]] = origin[i];
        return out;
    }
}
