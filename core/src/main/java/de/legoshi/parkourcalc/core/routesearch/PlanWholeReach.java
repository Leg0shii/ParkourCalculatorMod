package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;

final class PlanWholeReach {

    private static final int CORNERS = 1024;
    private static final double WIDE = 1000.0;
    private static final int FEW = 200;
    private static final double FAR = 1.0e4;
    private static final double TOUCHING = 1.0e-9;
    private static final double SAME = 1.0e-12;
    private static final boolean MEETS = !"false".equals(System.getProperty("pkc.whole.meets"));
    private static final int INPUTS = 9;
    private static final int AIM = 4;
    private static final int FREE = 5;
    private static final int REMEMBERED = 12;
    private static final boolean REMEMBERS = !"false".equals(System.getProperty("pkc.whole.remember"));

    final double[][] low;
    final double[][] high;
    final double[][] least;
    final double[][] most;
    final double[][] slowest;
    final double[][] fastest;
    private final double[][][] ahead;
    private final int[][] sizes;
    private final double[][][] behind;
    private final int[][] left;
    private final double[][] above;
    private final double[][] below;
    private final double[] far = new double[2];
    private double[] from = new double[2 * CORNERS];
    private double[] to = new double[2 * CORNERS];
    private final double[][] middle;
    private final double[][][] onto;
    private final int[][] since;
    private int size;
    boolean onwards;
    private final int[] passed = new int[2];
    private final Known[][] known = new Known[2][REMEMBERED];
    private final Ways[] ways;
    private final int[] at = new int[4];
    private final double[] height = new double[4];
    private final double[] slope = new double[4];

    PlanWholeReach(int ticks) {
        ways = new Ways[]{new Ways(ticks), new Ways(ticks)};
        low = new double[2][ticks + 1];
        high = new double[2][ticks + 1];
        least = new double[2][ticks + 1];
        most = new double[2][ticks + 1];
        slowest = new double[2][ticks + 1];
        fastest = new double[2][ticks + 1];
        ahead = new double[2][ticks + 1][128];
        sizes = new int[2][ticks + 1];
        behind = new double[2][ticks + 1][128];
        left = new int[2][ticks + 1];
        above = new double[2][ticks + 1];
        middle = new double[2][ticks + 1];
        onto = new double[2][ticks + 1][128];
        since = new int[2][ticks + 1];
        below = new double[2][ticks + 1];
    }

    boolean shut(int axis, int ticks, double overlap) {
        for (int t = 1; t <= ticks; t++) {
            if (low[axis][t] > high[axis][t] + overlap) {
                return true;
            }
        }
        return false;
    }

    void back(PlanWholeChain chain, int axis, double slack) {
        int n = chain.n;
        double[] carry = axis == 0 ? chain.carryX : chain.carryZ;
        double[] push = axis == 0 ? chain.pushX : chain.pushZ;
        double[] keep = axis == 0 ? chain.keepX : chain.keepZ;
        double[] free = axis == 0 ? chain.freeX : chain.freeZ;
        anywhere();
        for (int t = n; t > 0; t--) {
            int j = t - 1;
            clip(1.0, 0.0, high[axis][t] + slack - free[t]);
            clip(-1.0, 0.0, free[t] - low[axis][t] + slack);
            if (behind[axis][t].length < 2 * size) {
                behind[axis][t] = new double[4 * size];
            }
            System.arraycopy(from, 0, behind[axis][t], 0, 2 * size);
            left[axis][t] = size;
            if (carry[j] == 0.0 || keep[j] == 0.0) {
                anywhere();
                continue;
            }
            if (chain.slides[j]) {
                double step = free[t] - free[j];
                above[axis][t] = 2.0;
                below[axis][t] = 2.0;
                hurry(axis, t, -PlanWholeChain.SLIDE - step, PlanWholeChain.SLIDE - step);
            }
            thrust(chain, axis, j, slack);
            shift(-push[j] * 0.5 * (far[0] + far[1]));
            spread(push[j] * 0.5 * (far[1] - far[0]));
            for (int i = 0; i < size; i++) {
                double v = from[2 * i + 1];
                from[2 * i] -= v;
                from[2 * i + 1] = v / carry[j];
            }
            clip(0.0, 1.0, 2.0);
            clip(0.0, -1.0, 2.0);
        }
    }

    private void anywhere() {
        double[] box = {-WIDE, -2.0, WIDE, -2.0, WIDE, 2.0, -WIDE, 2.0};
        System.arraycopy(box, 0, from, 0, 8);
        size = 4;
    }

    boolean continues(PlanWholeChain chain, int axis, int t, double at, double slack) {
        double[] free = axis == 0 ? chain.freeX : chain.freeZ;
        double x = at - free[t];
        double v = free[t - 1] - free[t];
        double[] shape = behind[axis][t];
        int corners = left[axis][t];
        for (int i = 0; i < corners; i++) {
            int k = i + 1 == corners ? 0 : i + 1;
            double dx = shape[2 * k] - shape[2 * i];
            double dv = shape[2 * k + 1] - shape[2 * i + 1];
            if (dv * (x - shape[2 * i]) - dx * (v - shape[2 * i + 1]) > slack * Math.hypot(dx, dv)) {
                return false;
            }
        }
        return corners > 0;
    }

    void ending(PlanWholeChain chain, int axis, int t, double[] out) {
        double free = axis == 0 ? chain.freeX[t] : chain.freeZ[t];
        out[2 * t] = Double.MAX_VALUE;
        out[2 * t + 1] = -Double.MAX_VALUE;
        for (int i = 0; i < left[axis][t]; i++) {
            out[2 * t] = Math.min(out[2 * t], free + behind[axis][t][2 * i]);
            out[2 * t + 1] = Math.max(out[2 * t + 1], free + behind[axis][t][2 * i]);
        }
    }

    int passed(int axis) {
        return passed[axis];
    }

    void forward(PlanWholeChain chain, int axis, int t, double[] out) {
        double free = axis == 0 ? chain.freeX[t] : chain.freeZ[t];
        out[2 * axis] = free;
        out[2 * axis + 1] = free;
        for (int i = 0; t > 0 && i < sizes[axis][t]; i++) {
            double at = free + ahead[axis][t][2 * i];
            out[2 * axis] = i == 0 ? at : Math.min(out[2 * axis], at);
            out[2 * axis + 1] = i == 0 ? at : Math.max(out[2 * axis + 1], at);
        }
    }

    private static final class Known {
        final double[][] inputs;
        final double[] least;
        final double[] most;
        int ticks;
        double slack;
        boolean open;

        Known(int ticks) {
            inputs = new double[INPUTS][ticks + 1];
            least = new double[ticks + 1];
            most = new double[ticks + 1];
        }
    }

    private double[][] inputs(PlanWholeChain chain, int axis) {
        return axis == 0 ? new double[][]{low[0], high[0], chain.radius, chain.aimLeast, chain.aimX, chain.freeX, chain.carryX, chain.pushX, chain.keepX}
                : new double[][]{low[1], high[1], chain.radius, chain.aimLeast, chain.aimZ, chain.freeZ, chain.carryZ, chain.pushZ, chain.keepZ};
    }

    private static boolean same(Known known, double[][] inputs, int n, double slack) {
        if (known.ticks != n || known.slack != slack || known.inputs[FREE][n] != inputs[FREE][n]) {
            return false;
        }
        for (int i = 0; i < INPUTS; i++) {
            double[] was = known.inputs[i];
            double[] now = inputs[i];
            boolean aim = i == AIM;
            for (int t = i < 2 ? 1 : 0; t < n || i < 2 && t == n; t++) {
                if (was[t] != now[t] && !(aim && inputs[AIM - 1][t] == 0.0)) {
                    return false;
                }
            }
        }
        return true;
    }

    boolean run(PlanWholeChain chain, int axis, double slack) {
        boolean slides = false;
        for (int t = 0; t < chain.n; t++) {
            slides |= chain.slides[t];
        }
        if (!REMEMBERS || onwards || slides) {
            return measure(chain, axis, slack);
        }
        int n = chain.n;
        double[][] inputs = inputs(chain, axis);
        Known[] all = known[axis];
        for (int i = 0; i < all.length && all[i] != null; i++) {
            Known k = all[i];
            if (same(k, inputs, n, slack)) {
                System.arraycopy(all, 0, all, 1, i);
                all[0] = k;
                System.arraycopy(k.least, 0, least[axis], 0, n + 1);
                System.arraycopy(k.most, 0, most[axis], 0, n + 1);
                return k.open;
            }
        }
        Known k = all[all.length - 1] == null ? new Known(low[0].length - 1) : all[all.length - 1];
        System.arraycopy(all, 0, all, 1, all.length - 1);
        all[0] = k;
        k.ticks = n;
        k.slack = slack;
        for (int i = 0; i < INPUTS; i++) {
            System.arraycopy(inputs[i], 0, k.inputs[i], 0, Math.min(inputs[i].length, n + 1));
        }
        k.open = MEETS && plain(chain, axis) ? meets(chain, axis, slack, inputs) : measure(chain, axis, slack);
        System.arraycopy(least[axis], 0, k.least, 0, n + 1);
        System.arraycopy(most[axis], 0, k.most, 0, n + 1);
        return k.open;
    }

    private static final class Ways {
        final Known held;
        final double[][] front;
        final double[][] rear;
        final int[] fronts;
        final int[] rears;
        final int[][] ends;
        int reached;
        int backTo;

        Ways(int ticks) {
            held = new Known(ticks);
            front = new double[ticks + 1][64];
            rear = new double[ticks + 1][64];
            fronts = new int[ticks + 1];
            rears = new int[ticks + 1];
            ends = new int[4][ticks + 1];
        }
    }

    private boolean plain(PlanWholeChain chain, int axis) {
        double[] carry = axis == 0 ? chain.carryX : chain.carryZ;
        double[] keep = axis == 0 ? chain.keepX : chain.keepZ;
        for (int t = 0; t < chain.n; t++) {
            if (keep[t] == 0.0 || t > 0 && carry[t] == 0.0) {
                return false;
            }
        }
        return true;
    }

    private void changes(Ways ways, double[][] inputs, int n, double slack) {
        Known held = ways.held;
        if (held.ticks != n || held.slack != slack || held.inputs[FREE][0] != inputs[FREE][0]) {
            held.ticks = n;
            held.slack = slack;
            ways.reached = 0;
            ways.backTo = n;
        } else {
            int first = n + 1;
            int last = 0;
            for (int t = 1; t <= n; t++) {
                boolean changed = held.inputs[FREE][t] != inputs[FREE][t] || held.inputs[0][t] != inputs[0][t] || held.inputs[1][t] != inputs[1][t];
                for (int i = 2; !changed && i < INPUTS; i++) {
                    changed = i != FREE && held.inputs[i][t - 1] != inputs[i][t - 1];
                }
                if (changed) {
                    first = Math.min(first, t);
                    last = t;
                }
            }
            ways.reached = Math.min(ways.reached, first - 1);
            ways.backTo = Math.max(ways.backTo, last);
        }
        for (int i = 0; i < INPUTS; i++) {
            System.arraycopy(inputs[i], 0, held.inputs[i], 0, Math.min(inputs[i].length, n + 1));
        }
    }

    private boolean meets(PlanWholeChain chain, int axis, double slack, double[][] inputs) {
        int n = chain.n;
        Ways w = ways[axis];
        changes(w, inputs, n, slack);
        double[] carry = inputs[6];
        double[] push = inputs[7];
        double[] free = inputs[FREE];
        if (w.reached == 0) {
            size = 1;
            from[0] = 0.0;
            from[1] = 0.0;
        } else {
            size = w.fronts[w.reached];
            System.arraycopy(w.front[w.reached], 0, from, 0, 2 * size);
        }
        for (int t = w.reached + 1; t <= n; t++) {
            int j = t - 1;
            for (int i = 0; i < size; i++) {
                double v = carry[j] * from[2 * i + 1];
                from[2 * i] += v;
                from[2 * i + 1] = v;
            }
            thrust(chain, axis, j, slack);
            shift(push[j] * 0.5 * (far[0] + far[1]));
            spread(push[j] * 0.5 * (far[1] - far[0]));
            clip(1.0, 0.0, high[axis][t] + slack - free[t]);
            clip(-1.0, 0.0, free[t] - low[axis][t] + slack);
            if (size == 0) {
                return false;
            }
            w.front[t] = kept(w.front[t]);
            w.fronts[t] = size;
            ends(w, 0, t);
            w.reached = t;
        }
        if (w.backTo == n) {
            anywhere();
        } else {
            size = w.rears[w.backTo];
            System.arraycopy(w.rear[w.backTo], 0, from, 0, 2 * size);
        }
        for (int t = w.backTo; t > 1; t--) {
            int j = t - 1;
            clip(1.0, 0.0, high[axis][t] + slack - free[t]);
            clip(-1.0, 0.0, free[t] - low[axis][t] + slack);
            thrust(chain, axis, j, slack);
            shift(-push[j] * 0.5 * (far[0] + far[1]));
            spread(push[j] * 0.5 * (far[1] - far[0]));
            for (int i = 0; i < size; i++) {
                double v = from[2 * i + 1];
                from[2 * i] -= v;
                from[2 * i + 1] = v / carry[j];
            }
            if (size == 0) {
                return false;
            }
            w.rear[j] = kept(w.rear[j]);
            w.rears[j] = size;
            ends(w, 2, j);
            w.backTo = j;
        }
        least[axis][0] = free[0];
        most[axis][0] = free[0];
        least[axis][n] = free[n] + w.front[n][2 * w.ends[0][n]];
        most[axis][n] = free[n] + w.front[n][2 * w.ends[1][n]];
        for (int t = 1; t < n; t++) {
            double east = furthest(w, t, 1);
            double west = furthest(w, t, -1);
            if (Double.isNaN(east) || Double.isNaN(west)) {
                return false;
            }
            least[axis][t] = free[t] - west;
            most[axis][t] = free[t] + east;
        }
        return true;
    }

    private double[] kept(double[] into) {
        double[] out = into.length < 2 * size ? new double[4 * size] : into;
        System.arraycopy(from, 0, out, 0, 2 * size);
        return out;
    }

    private void ends(Ways w, int first, int t) {
        int a = 0;
        int b = 0;
        for (int i = 1; i < size; i++) {
            a = from[2 * i] < from[2 * a] ? i : a;
            b = from[2 * i] > from[2 * b] ? i : b;
        }
        w.ends[first][t] = a;
        w.ends[first + 1][t] = b;
    }

    private double furthest(Ways w, int t, int way) {
        double[] a = w.front[t];
        double[] b = w.rear[t];
        int sizeA = w.fronts[t];
        int sizeB = w.rears[t];
        int nearA = w.ends[way > 0 ? 1 : 0][t];
        int nearB = w.ends[way > 0 ? 3 : 2][t];
        double end = Math.max(way * a[2 * w.ends[way > 0 ? 0 : 1][t]], way * b[2 * w.ends[way > 0 ? 2 : 3][t]]);
        double x = Math.min(way * a[2 * nearA], way * b[2 * nearB]);
        for (int k = 0; k < 4; k++) {
            at[k] = k < 2 ? nearA : nearB;
        }
        while (x >= end - SAME) {
            line(a, sizeA, 0, way, x, way);
            line(a, sizeA, 1, -way, x, way);
            line(b, sizeB, 2, way, x, way);
            line(b, sizeB, 3, -way, x, way);
            int up = height[0] <= height[2] ? 0 : 2;
            int down = height[1] >= height[3] ? 1 : 3;
            double open = height[up] - height[down];
            if (open >= -SAME) {
                return x;
            }
            double closes = slope[up] - slope[down];
            if (closes >= 0.0) {
                return Double.NaN;
            }
            double next = x - open / closes;
            if (!(next < x)) {
                return x;
            }
            x = next;
        }
        return Double.NaN;
    }

    private void line(double[] shape, int corners, int k, int step, double x, int way) {
        int i = at[k];
        int next = i;
        for (int tries = 0; tries < corners; tries++) {
            next = i + step == corners ? 0 : i + step < 0 ? corners - 1 : i + step;
            if (way * shape[2 * next] < x) {
                break;
            }
            i = next;
        }
        at[k] = i;
        double wide = way * shape[2 * next] - way * shape[2 * i];
        slope[k] = wide == 0.0 ? 0.0 : (shape[2 * next + 1] - shape[2 * i + 1]) / wide;
        height[k] = shape[2 * i + 1] + slope[k] * (x - way * shape[2 * i]);
    }

    private boolean measure(PlanWholeChain chain, int axis, double slack) {
        int n = chain.n;
        double[] carry = axis == 0 ? chain.carryX : chain.carryZ;
        double[] push = axis == 0 ? chain.pushX : chain.pushZ;
        double[] keep = axis == 0 ? chain.keepX : chain.keepZ;
        double[] free = axis == 0 ? chain.freeX : chain.freeZ;
        size = 1;
        from[0] = 0.0;
        from[1] = 0.0;
        least[axis][0] = free[0];
        most[axis][0] = free[0];
        for (int t = 1; t <= n; t++) {
            int j = t - 1;
            for (int i = 0; i < size; i++) {
                double v = carry[j] * from[2 * i + 1];
                from[2 * i] = keep[j] * from[2 * i] + v;
                from[2 * i + 1] = v;
            }
            double wide = keep[j] == 0.0 ? collapse() : 0.0;
            thrust(chain, axis, j, slack);
            shift(push[j] * 0.5 * (far[0] + far[1]));
            spread(wide + push[j] * 0.5 * (far[1] - far[0]));
            above[axis][t] = 0.0;
            below[axis][t] = 0.0;
            if (chain.slides[j] && keep[j] != 0.0) {
                double step = free[t] - free[j];
                slow(axis, t, -PlanWholeChain.SLIDE - step, PlanWholeChain.SLIDE - step);
            }
            range(axis, t, free[t]);
            speeds(axis, t, free[t] - free[j]);
            clip(1.0, 0.0, high[axis][t] + slack - free[t]);
            clip(-1.0, 0.0, free[t] - low[axis][t] + slack);
            passed[axis] = size == 0 ? j : t;
            if (size == 0) {
                return false;
            }
            if (ahead[axis][t].length < 2 * size) {
                ahead[axis][t] = new double[4 * size];
            }
            System.arraycopy(from, 0, ahead[axis][t], 0, 2 * size);
            sizes[axis][t] = size;
        }
        System.arraycopy(free, 0, middle[axis], 0, n + 1);
        if (onwards) {
            Arrays.fill(since[axis], 0, n + 1, 0);
            return true;
        }
        boolean everywhere = true;
        since[axis][n] = 0;
        for (int t = n; t > 1; t--) {
            int j = t - 1;
            since[axis][j] = 0;
            boolean slowed = above[axis][t] > 0.0 || below[axis][t] > 0.0;
            boolean shuts = high[axis][t] + slack - free[t] <= FAR || free[t] - low[axis][t] + slack <= FAR;
            everywhere = everywhere && !shuts || carry[j] == 0.0 || keep[j] == 0.0 || slowed && !everywhere && size > FEW / 2;
            if (everywhere) {
                anywhere();
                continue;
            }
            clip(1.0, 0.0, high[axis][t] + slack - free[t]);
            clip(-1.0, 0.0, free[t] - low[axis][t] + slack);
            if (slowed) {
                double step = free[t] - free[j];
                hurry(axis, t, -PlanWholeChain.SLIDE - step, PlanWholeChain.SLIDE - step);
            }
            thrust(chain, axis, j, slack);
            shift(-push[j] * 0.5 * (far[0] + far[1]));
            spread(push[j] * 0.5 * (far[1] - far[0]));
            for (int i = 0; i < size; i++) {
                double v = from[2 * i + 1];
                from[2 * i] -= v;
                from[2 * i + 1] = v / carry[j];
            }
            clip(0.0, 1.0, 2.0);
            clip(0.0, -1.0, 2.0);
            keep(axis, j);
        }
        return true;
    }

    private void keep(int axis, int t) {
        if (onto[axis][t].length < 2 * size) {
            onto[axis][t] = new double[4 * size];
        }
        System.arraycopy(from, 0, onto[axis][t], 0, 2 * size);
        since[axis][t] = size;
    }

    void at(int t, double[] span) {
        for (int axis = 0; axis < 2; axis++) {
            if (since[axis][t] > 0) {
                boolean fewer = sizes[axis][t] < 3 || since[axis][t] > 2 && area(ahead[axis][t], sizes[axis][t]) < area(onto[axis][t], since[axis][t]);
                double[] inner = (fewer ? ahead : onto)[axis][t];
                size = (fewer ? sizes : since)[axis][t];
                System.arraycopy(inner, 0, from, 0, 2 * size);
                meet((fewer ? onto : ahead)[axis][t], (fewer ? since : sizes)[axis][t]);
                since[axis][t] = 0;
                double free = middle[axis][t];
                double before = least[axis][t];
                double after = most[axis][t];
                range(axis, t, free);
                if (size == 0) {
                    least[axis][t] = before;
                    most[axis][t] = after;
                }
            }
            span[2 * axis] = least[axis][t];
            span[2 * axis + 1] = most[axis][t];
        }
    }

    private void thrust(PlanWholeChain chain, int axis, int j, double slack) {
        double r = chain.radius[j];
        far[0] = -r - slack;
        far[1] = r + slack;
        double least = chain.aimLeast[j];
        if (least != 0.0) {
            double along = axis == 0 ? chain.aimX[j] : chain.aimZ[j];
            double across = Math.abs(axis == 0 ? chain.aimZ[j] : chain.aimX[j]);
            double side = Math.sqrt(Math.max(0.0, r * r - least * least));
            far[0] = along <= -least / r ? far[0] : least * along - side * across - slack;
            far[1] = along >= least / r ? far[1] : least * along + side * across + slack;
        }
    }

    private void shift(double by) {
        for (int i = 0; by != 0.0 && i < size; i++) {
            from[2 * i] += by;
            from[2 * i + 1] += by;
        }
    }

    private void slow(int axis, int t, double low, double high) {
        double a = Double.MAX_VALUE;
        double b = -Double.MAX_VALUE;
        for (int i = 0; i < size; i++) {
            a = Math.min(a, from[2 * i + 1]);
            b = Math.max(b, from[2 * i + 1]);
        }
        above[axis][t] = Math.max(0.0, b - high);
        below[axis][t] = Math.max(0.0, low - a);
        if (b <= high && a >= low) {
            return;
        }
        int out = 0;
        for (int i = 0; i < size; i++) {
            int k = i + 1 == size ? 0 : i + 1;
            double x = from[2 * i];
            double v = from[2 * i + 1];
            double held = Math.max(low, Math.min(high, v));
            to[2 * out] = x + held - v;
            to[2 * out++ + 1] = held;
            double nextX = from[2 * k];
            double nextV = from[2 * k + 1];
            for (int side = 0; side < 2; side++) {
                double limit = side == 0 ? low : high;
                if (v < limit != nextV < limit) {
                    to[2 * out] = x + (limit - v) / (nextV - v) * (nextX - x);
                    to[2 * out++ + 1] = limit;
                }
            }
        }
        swap(out);
        wrap();
    }

    private void hurry(int axis, int t, double low, double high) {
        clip(0.0, 1.0, high + TOUCHING);
        clip(0.0, -1.0, TOUCHING - low);
        int out = size;
        System.arraycopy(from, 0, to, 0, 2 * size);
        for (int i = 0; i < size; i++) {
            double v = from[2 * i + 1];
            double more = v >= high - TOUCHING ? above[axis][t] : v <= low + TOUCHING ? -below[axis][t] : 0.0;
            if (more != 0.0) {
                to[2 * out] = from[2 * i] + more;
                to[2 * out++ + 1] = v + more;
            }
        }
        swap(out);
        wrap();
    }

    private void wrap() {
        for (int i = 1; i < size; i++) {
            double x = from[2 * i];
            double v = from[2 * i + 1];
            int k = i - 1;
            for (; k >= 0 && (from[2 * k] > x || from[2 * k] == x && from[2 * k + 1] > v); k--) {
                from[2 * k + 2] = from[2 * k];
                from[2 * k + 3] = from[2 * k + 1];
            }
            from[2 * k + 2] = x;
            from[2 * k + 3] = v;
        }
        int out = 0;
        for (int pass = 0; pass < 2; pass++) {
            int start = out;
            for (int i = 0; i < size; i++) {
                int k = pass == 0 ? i : size - 1 - i;
                while (out >= start + 2 && !left(out - 2, out - 1, from[2 * k], from[2 * k + 1])) {
                    out--;
                }
                to[2 * out] = from[2 * k];
                to[2 * out++ + 1] = from[2 * k + 1];
            }
            out = Math.max(1, out - 1);
        }
        swap(out);
    }

    private boolean left(int a, int b, double x, double v) {
        return (to[2 * b] - to[2 * a]) * (v - to[2 * a + 1]) - (to[2 * b + 1] - to[2 * a + 1]) * (x - to[2 * a]) > 0.0;
    }

    private double collapse() {
        double a = Double.MAX_VALUE;
        double b = -Double.MAX_VALUE;
        for (int i = 0; i < size; i++) {
            a = Math.min(a, from[2 * i + 1]);
            b = Math.max(b, from[2 * i + 1]);
        }
        from[0] = 0.5 * (a + b);
        from[1] = from[0];
        size = 1;
        return 0.5 * (b - a);
    }

    private void speeds(int axis, int t, double drift) {
        double a = Double.MAX_VALUE;
        double b = -Double.MAX_VALUE;
        for (int i = 0; onwards && i < size; i++) {
            a = Math.min(a, from[2 * i + 1]);
            b = Math.max(b, from[2 * i + 1]);
        }
        slowest[axis][t] = a + drift;
        fastest[axis][t] = b + drift;
    }

    private void range(int axis, int t, double free) {
        double a = Double.MAX_VALUE;
        double b = -Double.MAX_VALUE;
        for (int i = 0; i < size; i++) {
            a = Math.min(a, from[2 * i]);
            b = Math.max(b, from[2 * i]);
        }
        least[axis][t] = free + a;
        most[axis][t] = free + b;
    }

    private void spread(double by) {
        if (by <= 0.0 || size == 0) {
            return;
        }
        if (size == 1) {
            double x = from[0];
            double v = from[1];
            from[0] = x - by;
            from[1] = v - by;
            from[2] = x + by;
            from[3] = v + by;
            size = 2;
            return;
        }
        int first = 0;
        int last = 0;
        double a = Double.MAX_VALUE;
        double b = -Double.MAX_VALUE;
        for (int i = 0; i < size; i++) {
            double across = from[2 * i] - from[2 * i + 1];
            if (across < a) {
                a = across;
                first = i;
            }
            if (across > b) {
                b = across;
                last = i;
            }
        }
        int out = 0;
        int i = last;
        while (true) {
            to[2 * out] = from[2 * i] + by;
            to[2 * out++ + 1] = from[2 * i + 1] + by;
            if (i == first) {
                break;
            }
            i = i + 1 == size ? 0 : i + 1;
        }
        while (true) {
            to[2 * out] = from[2 * i] - by;
            to[2 * out++ + 1] = from[2 * i + 1] - by;
            if (i == last) {
                break;
            }
            i = i + 1 == size ? 0 : i + 1;
        }
        swap(out);
    }

    private void swap(int count) {
        double[] was = from;
        from = to;
        to = was;
        size = count;
    }

    private void clip(double x, double v, double limit) {
        if (limit > FAR || size == 0) {
            return;
        }
        int out = 0;
        double lastX = from[2 * size - 2];
        double lastV = from[2 * size - 1];
        double last = x * lastX + v * lastV - limit;
        for (int i = 0; i < size; i++) {
            double nextX = from[2 * i];
            double nextV = from[2 * i + 1];
            double next = x * nextX + v * nextV - limit;
            if (last > 0.0 != next > 0.0 && size > 1) {
                double part = last / (last - next);
                to[2 * out] = lastX + part * (nextX - lastX);
                to[2 * out++ + 1] = lastV + part * (nextV - lastV);
            }
            if (next <= 0.0) {
                to[2 * out] = nextX;
                to[2 * out++ + 1] = nextV;
            }
            lastX = nextX;
            lastV = nextV;
            last = next;
        }
        if (out <= Math.max(FEW, size)) {
            swap(out);
        }
    }

    private void meet(double[] shape, int corners) {
        if (corners < 3) {
            return;
        }
        int at = -1;
        for (int i = 0; i < corners && size > 0; i++) {
            int k = i + 1 == corners ? 0 : i + 1;
            double dx = shape[2 * k] - shape[2 * i];
            double dv = shape[2 * k + 1] - shape[2 * i + 1];
            if (Math.abs(dx) + Math.abs(dv) < 1.0e-12) {
                continue;
            }
            at = furthest(at, dv, -dx);
            double limit = dv * shape[2 * i] - dx * shape[2 * i + 1] + 1.0e-12;
            if (dv * from[2 * at] - dx * from[2 * at + 1] > limit) {
                clip(dv, -dx, limit);
                at = Math.min(at, size - 1);
            }
        }
    }

    private static double area(double[] shape, int corners) {
        double out = 0.0;
        for (int i = 0; i < corners; i++) {
            int k = i + 1 == corners ? 0 : i + 1;
            out += (shape[2 * i] - shape[0]) * (shape[2 * k + 1] - shape[1]) - (shape[2 * k] - shape[0]) * (shape[2 * i + 1] - shape[1]);
        }
        return out;
    }

    private int furthest(int near, double x, double v) {
        if (near < 0) {
            int out = 0;
            for (int i = 1; i < size; i++) {
                out = x * from[2 * i] + v * from[2 * i + 1] > x * from[2 * out] + v * from[2 * out + 1] ? i : out;
            }
            return out;
        }
        int out = near;
        double most = x * from[2 * out] + v * from[2 * out + 1];
        for (int way = 1; way >= -1; way -= 2) {
            for (int tries = 0; tries < size; tries++) {
                int next = out + way == size ? 0 : out + way < 0 ? size - 1 : out + way;
                double here = x * from[2 * next] + v * from[2 * next + 1];
                if (here < most || here == most && way < 0) {
                    break;
                }
                out = next;
                most = here;
            }
        }
        return out;
    }

    void open(int ticks) {
        for (int axis = 0; axis < 2; axis++) {
            Arrays.fill(low[axis], 0, ticks + 1, -Double.MAX_VALUE);
            Arrays.fill(high[axis], 0, ticks + 1, Double.MAX_VALUE);
        }
    }
}
