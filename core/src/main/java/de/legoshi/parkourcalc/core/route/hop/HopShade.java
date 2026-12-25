package de.legoshi.parkourcalc.core.route.hop;

import de.legoshi.parkourcalc.core.route.model.MovementRules;

import java.util.stream.IntStream;

public final class HopShade {

    private static final int LONGEST = 40;
    static final int WAYS = 4;
    private static final double DIAGONAL = Math.sqrt(2.0);
    private static final double FLAT = 1.0e-15;
    private static final double SAME = 1.0e-9;
    private static final double NEAR = 0.01;
    private static final double[] KEPT = IntStream.range(0, HopDesk.MOST).mapToDouble(ticks -> Math.pow(MovementRules.AIR_DRAG, ticks)).toArray();

    private final double[][] at = new double[WAYS][];
    private final double[][] speed = new double[WAYS][];
    private double[] span;

    private HopShade() {
    }

    HopShade(double x, double z, double vx, double vz) {
        for (int way = 0; way < WAYS; way++) {
            at[way] = new double[]{along(way, x, z)};
            speed[way] = new double[]{along(way, vx, vz)};
        }
    }

    HopShade(double[] box, double fastest) {
        for (int way = 0; way < WAYS; way++) {
            double low = low(way, box);
            double high = high(way, box);
            double v = way < 2 ? fastest : fastest * DIAGONAL;
            at[way] = new double[]{low, high, high, low};
            speed[way] = new double[]{-v, -v, v, v};
        }
    }

    private static double along(int way, double x, double z) {
        return way == 0 ? x : way == 1 ? z : way == 2 ? x + z : x - z;
    }

    static double low(int way, double[] box) {
        return way == 0 ? box[0] : way == 1 ? box[2] : way == 2 ? box[0] + box[2] : box[0] - box[3];
    }

    static double high(int way, double[] box) {
        return way == 0 ? box[1] : way == 1 ? box[3] : way == 2 ? box[1] + box[3] : box[1] - box[2];
    }

    double least(int way) {
        return span()[way];
    }

    double most(int way) {
        return span()[WAYS + way];
    }

    private double[] span() {
        if (span == null) {
            double[] out = new double[2 * WAYS];
            for (int way = 0; way < WAYS; way++) {
                double low = Double.POSITIVE_INFINITY;
                double high = Double.NEGATIVE_INFINITY;
                for (double v : at[way]) {
                    low = Math.min(low, v);
                    high = Math.max(high, v);
                }
                out[way] = low;
                out[WAYS + way] = high;
            }
            span = out;
        }
        return span;
    }

    double fastest(int way) {
        double out = 0.0;
        for (double v : speed[way]) {
            out = Math.max(out, Math.abs(v));
        }
        return out;
    }

    boolean inside(HopShade other) {
        for (int way = 0; way < WAYS; way++) {
            if (least(way) < other.least(way) - NEAR || most(way) > other.most(way) + NEAR) {
                return false;
            }
        }
        return true;
    }

    private static int full(double left) {
        return left <= 0.0 ? 0 : (int) Math.ceil(left / MovementRules.LADDER_SPEED - SAME);
    }

    double[] box() {
        return new double[]{least(0), most(0), least(1), most(1)};
    }

    boolean reaches(double[] box, double lead, double push) {
        for (int way = 0; way < WAYS; way++) {
            double low = Double.POSITIVE_INFINITY;
            double high = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < at[way].length; i++) {
                double v = at[way][i] + lead * speed[way][i];
                low = Math.min(low, v);
                high = Math.max(high, v);
            }
            double wide = way < 2 ? push : push * DIAGONAL;
            if (low - wide > high(way, box) || high + wide < low(way, box)) {
                return false;
            }
        }
        return true;
    }

    private static double gained(int ticks) {
        return MovementRules.SPRINT_AIR_PUSH * (1.0 - KEPT[ticks]) / (1.0 - MovementRules.AIR_DRAG) * MovementRules.AIR_DRAG;
    }

    int presses(int way, double sign, double wall, double lead, double push, int ticks) {
        double kept = KEPT[ticks];
        int best = LONGEST;
        for (int i = 0; i < at[way].length; i++) {
            double q = sign * (at[way][i] + lead * speed[way][i]) + push;
            double v = sign * speed[way][i] * kept + gained(ticks);
            double left = sign * wall - q;
            int k = 0;
            while (left > 0.0 && v + MovementRules.SPRINT_AIR_PUSH < MovementRules.LADDER_SPEED && k + full(left) < best) {
                v = Math.max(-MovementRules.LADDER_SPEED, v + MovementRules.SPRINT_AIR_PUSH);
                left -= v;
                v *= MovementRules.AIR_DRAG;
                k++;
            }
            best = Math.min(best, k + full(left));
        }
        return best;
    }

    int runup(int gone, double[] floor, double[] edge, double[] to, double lead, double push, HopRunup.Floors floors, double[] dip, int most) {
        int out = 0;
        for (int way = 0; way < WAYS && out < most; way++) {
            double scale = way < 2 ? 1.0 : 1.0 / DIAGONAL;
            double low = low(way, to) * scale;
            double high = high(way, to) * scale;
            if (least(way) * scale > high || most(way) * scale < low) {
                double first = low(way, edge) * scale;
                double last = high(way, edge) * scale;
                double dark = dip == null ? Double.NEGATIVE_INFINITY : high(way, dip) * scale;
                double light = dip == null ? Double.NEGATIVE_INFINITY : -low(way, dip) * scale;
                out = Math.max(out, most(way) * scale < low
                        ? runup(way, gone, scale, low(way, floor) * scale, last, low, lead, push, floors, dark)
                        : runup(way, gone, -scale, -high(way, floor) * scale, -first, -high, lead, push, floors, light));
            }
        }
        return out;
    }

    private int runup(int way, int gone, double scale, double back, double last, double low, double lead, double push, HopRunup.Floors floors, double dark) {
        double edge = Math.min(last, low);
        double need = low - edge - push;
        HopRunup open = null;
        HopRunup dim = null;
        byte[] ticks = null;
        byte[] dips = null;
        int out = HopRunup.NEVER;
        for (int i = 0; i < at[way].length; i++) {
            double q = at[way][i] * scale;
            double v = speed[way][i] * scale;
            q += v * HopGuide.LEAD[gone] + HopGuide.PUSH[gone];
            v = v * KEPT[gone] + gained(gone);
            if (q >= low) {
                return 0;
            }
            if (open == null) {
                open = floors.on(edge - back, false);
                ticks = open.ticks(lead, need);
            }
            out = Math.min(out, open.at(ticks, q - edge, v));
            double from = Math.min(q, dark);
            int walks = dark < back ? out : (int) ((q - from) / HopRunup.FASTEST);
            if (walks < out) {
                if (dim == null) {
                    dim = floors.on(edge - back, true);
                    dips = dim.ticks(lead, need);
                }
                out = Math.min(out, walks + dim.at(dips, from - edge, walks > 0 ? HopRunup.FASTEST : v));
            }
        }
        return out;
    }

    public static int runup(double[] from, double[] to, double lead, double push, double most, double run) {
        return runup(from, from, to, lead, push, most, run, false);
    }

    static int runup(double[] floor, double[] edge, double[] to, double lead, double push, double most, double run, boolean dips) {
        int out = 0;
        for (int way = 0; way < WAYS && out < HopRunup.NEVER; way++) {
            out = Math.max(out, runup(way, floor, edge, to, lead, push, most, run, dips));
        }
        return out;
    }

    private static int runup(int way, double[] floor, double[] edge, double[] to, double lead, double push, double most, double run, boolean dips) {
        double scale = way < 2 ? 1.0 : 1.0 / DIAGONAL;
        double low = low(way, to) * scale;
        double high = high(way, to) * scale;
        double first = low(way, edge) * scale;
        double last = high(way, edge) * scale;
        double back = low(way, floor) * scale;
        double front = high(way, floor) * scale;
        return last < low ? HopRunup.least(last - back, lead, low - last - push, most, run, dips)
                : first > high ? HopRunup.least(front - first, lead, first - high - push, most, run, dips) : 0;
    }

    HopShade within(double[] box) {
        HopShade out = new HopShade();
        for (int way = 0; way < WAYS; way++) {
            double low = low(way, box);
            double high = high(way, box);
            double[][] cut = cut(at[way], speed[way], low, 1.0);
            cut = cut.length == 0 ? cut : cut(cut[0], cut[1], -high, -1.0);
            if (cut.length == 0) {
                return null;
            }
            out.at[way] = cut[0];
            out.speed[way] = cut[1];
        }
        return out;
    }

    private static double[][] cut(double[] q, double[] w, double limit, double sign) {
        int n = q.length;
        int inside = 0;
        for (double v : q) {
            inside += sign * v >= limit ? 1 : 0;
        }
        if (inside == n) {
            return new double[][]{q, w};
        }
        if (inside == 0) {
            return new double[0][];
        }
        double[] a = new double[2 * n + 2];
        double[] b = new double[2 * n + 2];
        int count = 0;
        for (int i = 0; i < n; i++) {
            int j = i + 1 == n ? 0 : i + 1;
            double here = sign * q[i] - limit;
            double next = sign * q[j] - limit;
            if (here >= 0.0) {
                a[count] = q[i];
                b[count++] = w[i];
            }
            if (here >= 0.0 != next >= 0.0) {
                double part = here / (here - next);
                a[count] = q[i] + part * (q[j] - q[i]);
                b[count++] = w[i] + part * (w[j] - w[i]);
            }
        }
        return new double[][]{java.util.Arrays.copyOf(a, count), java.util.Arrays.copyOf(b, count)};
    }

    HopShade moved(double push, double drag) {
        HopShade out = new HopShade();
        for (int way = 0; way < WAYS; way++) {
            moved(out, way, way < 2 ? push : push * DIAGONAL, drag);
        }
        return out;
    }

    private void moved(HopShade out, int way, double push, double drag) {
        double[] q = at[way];
        double[] w = speed[way];
        int n = q.length;
        if (n == 1) {
            double v = w[0];
            out.at[way] = new double[]{q[0] + v - push, q[0] + v + push};
            out.speed[way] = new double[]{(v - push) * drag, (v + push) * drag};
            return;
        }
        double[] a = new double[2 * n + 2];
        double[] b = new double[2 * n + 2];
        int count = 0;
        double before = side(q, w, n - 1, 0);
        for (int i = 0; i < n; i++) {
            double after = side(q, w, i, i + 1 == n ? 0 : i + 1);
            double v = w[i];
            a[count] = q[i] + v + before * push;
            b[count++] = (v + before * push) * drag;
            if (after != before) {
                a[count] = q[i] + v + after * push;
                b[count++] = (v + after * push) * drag;
            }
            before = after;
        }
        int kept = 0;
        for (int i = 0; i < count; i++) {
            if (kept == 0 || Math.abs(a[i] - a[kept - 1]) + Math.abs(b[i] - b[kept - 1]) > SAME) {
                a[kept] = a[i];
                b[kept++] = b[i];
            }
        }
        out.at[way] = java.util.Arrays.copyOf(a, kept);
        out.speed[way] = java.util.Arrays.copyOf(b, kept);
    }

    private static double side(double[] q, double[] w, int i, int j) {
        double along = q[j] + w[j] - q[i] - w[i];
        double up = w[j] - w[i];
        return up - along >= FLAT ? 1.0 : -1.0;
    }

    HopShade slowed(double part) {
        HopShade out = new HopShade();
        for (int way = 0; way < WAYS; way++) {
            out.at[way] = at[way];
            out.speed[way] = new double[speed[way].length];
            for (int i = 0; i < speed[way].length; i++) {
                out.speed[way][i] = speed[way][i] * part;
            }
        }
        return out;
    }

    HopShade clamped(double push, double drag, double limit) {
        HopShade out = new HopShade();
        double[] slow = new double[WAYS];
        double[] fast = new double[WAYS];
        for (int way = 0; way < 2; way++) {
            slow[way] = Double.POSITIVE_INFINITY;
            fast[way] = Double.NEGATIVE_INFINITY;
            for (double v : speed[way]) {
                slow[way] = Math.min(slow[way], v - push);
                fast[way] = Math.max(fast[way], v + push);
            }
            slow[way] = Math.max(-limit, Math.min(limit, slow[way]));
            fast[way] = Math.max(-limit, Math.min(limit, fast[way]));
        }
        slow[2] = slow[0] + slow[1];
        fast[2] = fast[0] + fast[1];
        slow[3] = slow[0] - fast[1];
        fast[3] = fast[0] - slow[1];
        for (int way = 0; way < WAYS; way++) {
            double a = least(way);
            double b = most(way);
            out.at[way] = new double[]{a + slow[way], b + slow[way], b + fast[way], a + fast[way]};
            out.speed[way] = new double[]{slow[way] * drag, slow[way] * drag, fast[way] * drag, fast[way] * drag};
        }
        return out;
    }

    HopShade heading(int way, double low, double high) {
        double[] next = at[way].clone();
        for (int i = 0; i < next.length; i++) {
            next[i] += speed[way][i];
        }
        double[][] cut = cut(next, speed[way], low, 1.0);
        cut = cut.length == 0 ? cut : cut(cut[0], cut[1], -high, -1.0);
        if (cut.length == 0) {
            return null;
        }
        HopShade out = new HopShade();
        for (int i = 0; i < WAYS; i++) {
            out.at[i] = at[i];
            out.speed[i] = speed[i];
        }
        out.at[way] = new double[cut[0].length];
        out.speed[way] = cut[1];
        for (int i = 0; i < cut[0].length; i++) {
            out.at[way][i] = cut[0][i] - cut[1][i];
        }
        return out;
    }

    HopShade pinned(int axis, double wall) {
        HopShade out = new HopShade();
        out.at[axis] = new double[]{wall};
        out.speed[axis] = new double[]{0.0};
        out.at[1 - axis] = at[1 - axis];
        out.speed[1 - axis] = speed[1 - axis];
        double[] q = at[1 - axis];
        double[] w = speed[1 - axis];
        double[] sum = new double[q.length];
        double[] less = new double[q.length];
        double[] slow = new double[q.length];
        for (int i = 0; i < q.length; i++) {
            sum[i] = wall + q[i];
            less[i] = axis == 0 ? wall - q[i] : q[i] - wall;
            slow[i] = axis == 0 ? -w[i] : w[i];
        }
        out.at[2] = sum;
        out.speed[2] = w;
        out.at[3] = less;
        out.speed[3] = slow;
        return out;
    }
}
