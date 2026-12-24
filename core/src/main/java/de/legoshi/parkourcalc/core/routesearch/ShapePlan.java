package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class ShapePlan {

    static final int BINS = 64;
    static final double BIN = 360.0 / BINS;
    private static final int MASK = BINS - 1;
    private static final int[] TICKS = {1, 2, 3, 5, 8, 12, 18};
    private static final int RESTS = 11;
    private static final int KINDS = 3;
    private static final double SHARPEST = 48.0;
    private static final double MOST = 190.0;
    private static final float NEVER = 1.0e9F;
    private static final double[] MIDDLE = {2.0, 5.5, 10.0};

    static final class Turn {
        final int from;
        final int ticks;
        final double amount;

        Turn(int from, int ticks, double amount) {
            this.from = from;
            this.ticks = ticks;
            this.amount = amount;
        }

        int until() {
            return from + ticks;
        }
    }

    private static final class Shape {
        int ticks;
        int bins;
        int kind;
        int sign;
        int index;
        int[] offs;
        double price;
    }

    private static final List<Shape> SHAPES = new ArrayList<Shape>();

    static {
        for (int ticks : TICKS) {
            int most = (int) Math.min(MOST / BIN, SHARPEST * (ticks + 1) / 2.0 / BIN);
            for (int size = 1; size <= most; size += Math.max(1, size / 3)) {
                if (ticks > 6 * size) {
                    continue;
                }
                SHAPES.add(shape(ticks, size, 1));
                SHAPES.add(shape(ticks, size, -1));
            }
        }
        for (int i = 0; i < SHAPES.size(); i++) {
            SHAPES.get(i).index = i;
        }
    }

    private static Shape shape(int ticks, int size, int sign) {
        Shape out = new Shape();
        out.ticks = ticks;
        out.bins = sign * size;
        out.kind = ticks < 4 ? 0 : ticks < 8 ? 1 : 2;
        out.sign = sign > 0 ? 1 : 0;
        out.offs = new int[ticks];
        double before = 0.0;
        double last = 0.0;
        for (int t = 0; t < ticks; t++) {
            double turned = eased(ticks, t + 1) * size * BIN;
            double d = turned - before;
            out.price += cost(d) + change(d - last);
            before = turned;
            last = d;
            out.offs[t] = (int) Math.round(sign * eased(ticks, t + 1) * size) & MASK;
        }
        out.price += change(last) + START + size * BIN * TRAVEL;
        return out;
    }

    static double eased(int ticks, int t) {
        double all = 0.0;
        double done = 0.0;
        for (int i = 0; i < ticks; i++) {
            double s = Math.sin(Math.PI * (i + 1.0) / (ticks + 1.0));
            all += s * s;
            done += i < t ? s * s : 0.0;
        }
        return done / all;
    }

    private static final double START = 0.85;
    private static final double TRAVEL = 0.011;

    static double cost(double d) {
        double a = Math.abs(d);
        return RouteStyle.SQUARE * a * a + RouteStyle.HEAVY_WORTH * Math.max(0.0, a - RouteStyle.HEAVY);
    }

    static double change(double c) {
        double a = Math.abs(c);
        return RouteStyle.JERK * a * a + RouteStyle.CHANGE * a;
    }

    private int n;
    final float[][] price;
    private final float[][] summed;
    private final float[][] ends;
    private final int[][] endBy;
    private final float[][] old;
    private final int[][] oldBy;
    private final float[][] enter;
    private final int[][] enterBy;
    private final float[] sums = new float[BINS];
    double total;

    ShapePlan(int n) {
        this.n = n;
        price = new float[n][2 * BINS];
        summed = new float[n + 1][BINS];
        ends = new float[n + 1][BINS * 2 * KINDS];
        endBy = new int[n + 1][BINS * 2 * KINDS];
        old = new float[n + 1][BINS * 3];
        oldBy = new int[n + 1][BINS * 3];
        enter = new float[n + 1][BINS * 2];
        enterBy = new int[n + 1][BINS * 2];
    }

    private static double switched(int kind, int rest, boolean turns) {
        double hold = MIDDLE[kind] + rest;
        if (!turns) {
            return rest <= 6 ? 0.9 : 0.0;
        }
        double held = hold <= 6.0 ? 1.0 : hold >= 12.0 ? 0.25 : 1.0 - 0.75 * (hold - 6.0) / 6.0;
        return 4.0 * held + 1.2 * Math.max(0.0, 1.0 - rest / 12.0);
    }

    private static final float[][][] SWITCH = new float[KINDS][RESTS][2];

    static {
        for (int k = 0; k < KINDS; k++) {
            for (int r = 0; r < RESTS; r++) {
                SWITCH[k][r][0] = (float) switched(k, r, false);
                SWITCH[k][r][1] = (float) switched(k, r, true);
            }
        }
    }

    List<Turn> lay(int ticks, double startWorth, int end) {
        n = ticks;
        for (int t = 0; t < n; t++) {
            System.arraycopy(price[t], 0, price[t], BINS, BINS);
            for (int y = 0; y < BINS; y++) {
                summed[t + 1][y] = summed[t][y] + price[t][y];
            }
        }
        for (int t = 0; t <= n; t++) {
            Arrays.fill(ends[t], NEVER);
            Arrays.fill(old[t], NEVER);
        }
        Arrays.fill(oldBy[0], 0);
        old[0][2 * BINS] = 0.0F;
        for (int t = 0; t <= n; t++) {
            rest(t);
            if (t == n) {
                break;
            }
            enters(t);
            for (Shape s : SHAPES) {
                if (t + s.ticks <= n) {
                    turn(t, s, startWorth);
                }
            }
        }
        return trace(end);
    }

    private void rest(int t) {
        if (t == 0) {
            return;
        }
        float[] was = old[t - 1];
        float[] now = old[t];
        float[] cost = price[t - 1];
        for (int s = 0; s < 3; s++) {
            for (int y = 0; y < BINS; y++) {
                now[s * BINS + y] = was[s * BINS + y] + cost[y];
                oldBy[t][s * BINS + y] = -1;
            }
        }
        int from = t - RESTS;
        if (from < 1) {
            return;
        }
        for (int k = 0; k < KINDS; k++) {
            for (int s = 0; s < 2; s++) {
                int base = (k * 2 + s) * BINS;
                for (int y = 0; y < BINS; y++) {
                    float v = ends[from][base + y] + summed[t][y] - summed[from][y];
                    if (v < now[s * BINS + y]) {
                        now[s * BINS + y] = v;
                        oldBy[t][s * BINS + y] = base + y;
                    }
                }
            }
        }
    }

    private void enters(int t) {
        for (int s = 0; s < 2; s++) {
            for (int y = 0; y < BINS; y++) {
                float least = old[t][2 * BINS + y];
                int by = -3;
                float same = old[t][s * BINS + y];
                float other = old[t][(1 - s) * BINS + y] + 1.0F;
                if (same < least) {
                    least = same;
                    by = -1 - s;
                }
                if (other < least) {
                    least = other;
                    by = -1 - (1 - s);
                }
                enter[t][s * BINS + y] = least;
                enterBy[t][s * BINS + y] = by;
            }
            for (int r = 0; r < RESTS && t - r >= 1; r++) {
                float[] end = ends[t - r];
                float[] sumNow = summed[t];
                float[] sumThen = summed[t - r];
                for (int k = 0; k < KINDS; k++) {
                    for (int was = 0; was < 2; was++) {
                        int base = (k * 2 + was) * BINS;
                        float more = SWITCH[k][r][was == s ? 0 : 1];
                        for (int y = 0; y < BINS; y++) {
                            float v = end[base + y] + sumNow[y] - sumThen[y] + more;
                            if (v < enter[t][s * BINS + y]) {
                                enter[t][s * BINS + y] = v;
                                enterBy[t][s * BINS + y] = r << 16 | base + y;
                            }
                        }
                    }
                }
            }
        }
    }

    private void turn(int t, Shape s, double worth) {
        float[] sum = sums;
        Arrays.fill(sum, 0.0F);
        if (s.ticks < 8) {
            for (int i = 0; i < s.ticks; i++) {
                pile(sum, price[t + i], s.offs[i]);
            }
        } else {
            for (int i = 0; i < s.ticks; i += 2) {
                pair(sum, price[t + i + (i >> 1 & 1)], s.offs[i + (i >> 1 & 1)]);
            }
        }
        float[] in = enter[t];
        int inBase = s.sign * BINS;
        float[] out = ends[t + s.ticks];
        int[] by = endBy[t + s.ticks];
        int outBase = (s.kind * 2 + s.sign) * BINS;
        float own = (float) (s.price * worth);
        for (int y = 0; y < BINS; y++) {
            float v = in[inBase + y] + sum[y] + own;
            int to = outBase + (y + s.bins & MASK);
            if (v < out[to]) {
                out[to] = v;
                by[to] = s.index;
            }
        }
    }

    private static void pair(float[] sum, float[] price, int off) {
        for (int y = 0; y < BINS; y++) {
            sum[y] += 2.0F * price[y + off];
        }
    }

    private static void pile(float[] sum, float[] price, int off) {
        for (int y = 0; y < BINS; y++) {
            sum[y] += price[y + off];
        }
    }

    private List<Turn> trace(int end) {
        float least = NEVER;
        int at = -1;
        int rest = -1;
        for (int i = 0; i < 3 * BINS; i++) {
            if (old[n][i] < least && (end < 0 || (i & MASK) == end)) {
                least = old[n][i];
                at = i;
            }
        }
        for (int r = 0; r < RESTS && n - r >= 1; r++) {
            for (int i = 0; i < 2 * KINDS * BINS; i++) {
                int y = i & MASK;
                float v = ends[n - r][i] + summed[n][y] - summed[n - r][y];
                if (v < least && (end < 0 || y == end)) {
                    least = v;
                    at = i;
                    rest = r;
                }
            }
        }
        total = least;
        if (at < 0) {
            return null;
        }
        List<Turn> out = new ArrayList<Turn>();
        int t = n;
        while (true) {
            if (rest < 0) {
                while (t > 0 && oldBy[t][at] == -1) {
                    t--;
                }
                if (t == 0) {
                    break;
                }
                at = oldBy[t][at];
                t -= RESTS;
            } else {
                t -= rest;
            }
            Shape s = SHAPES.get(endBy[t][at]);
            int y = (at & MASK) - s.bins & MASK;
            t -= s.ticks;
            out.add(0, new Turn(t, s.ticks, s.bins * BIN));
            int by = enterBy[t][s.sign * BINS + y];
            if (by < 0) {
                rest = -1;
                at = (-1 - by) * BINS + y;
            } else {
                rest = by >> 16;
                at = by & 0xFFFF;
            }
        }
        return out;
    }

    static double[] facing(double from, List<Turn> turns, int n) {
        double[] out = new double[n];
        double at = from;
        int t = 0;
        for (Turn turn : turns) {
            for (; t < turn.from; t++) {
                out[t] = at;
            }
            for (int i = 0; i < turn.ticks; i++) {
                out[t++] = at + turn.amount * eased(turn.ticks, i + 1);
            }
            at += turn.amount;
        }
        for (; t < n; t++) {
            out[t] = at;
        }
        return out;
    }
}
