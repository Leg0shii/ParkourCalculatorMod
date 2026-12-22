package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;

final class PlanWholeReach {

    private static final int CORNERS = 1024;
    private static final double WIDE = 1000.0;
    private static final int FEW = 200;
    private static final double FAR = 1.0e4;
    private static final double ROOM = 1.0e-7;
    private static final double TOUCHING = 1.0e-9;
    private static final int INPUTS = 12;
    private static final int RANGES = 6;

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
    private int size;
    boolean onwards;
    boolean brief;
    private final double[][] inputs;
    private final double[] input = new double[INPUTS];
    private final double[][] over;
    private final double[][] under;
    private final double[][] before;
    private final int[] known = new int[2];
    private final int[] passed = new int[2];

    PlanWholeReach(int ticks) {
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
        below = new double[2][ticks + 1];
        inputs = new double[2][INPUTS * (ticks + 1)];
        over = new double[2][ticks + 1];
        under = new double[2][ticks + 1];
        before = new double[2][RANGES * (ticks + 1)];
    }

    private int resume(PlanWholeChain chain, int axis, double slack) {
        int out = 0;
        double[] was = inputs[axis];
        double[] free = axis == 0 ? chain.freeX : chain.freeZ;
        for (int t = 1; t <= chain.n; t++) {
            int j = t - 1;
            input[0] = axis == 0 ? chain.carryX[j] : chain.carryZ[j];
            input[1] = axis == 0 ? chain.pushX[j] : chain.pushZ[j];
            input[2] = axis == 0 ? chain.keepX[j] : chain.keepZ[j];
            input[3] = free[t];
            input[4] = free[j];
            input[5] = chain.radius[j];
            input[6] = chain.aimLeast[j];
            input[7] = input[6] == 0.0 ? 0.0 : chain.aimX[j];
            input[8] = input[6] == 0.0 ? 0.0 : chain.aimZ[j];
            input[9] = chain.slides[j] ? 1.0 : 0.0;
            input[10] = low[axis][t] - slack;
            input[11] = high[axis][t] + slack;
            boolean same = out == j && t <= known[axis];
            for (int k = 0; same && k < INPUTS; k++) {
                same = was[INPUTS * t + k] == input[k];
            }
            out = same ? t : out;
            if (!same) {
                System.arraycopy(input, 0, was, INPUTS * t, INPUTS);
            }
        }
        known[axis] = out;
        return out;
    }

    private void ranges(int axis, int until) {
        double[] of = before[axis];
        for (int t = 1; t <= until; t++) {
            int k = RANGES * t;
            least[axis][t] = of[brief ? k + 4 : k];
            most[axis][t] = of[brief ? k + 5 : k + 1];
            slowest[axis][t] = of[k + 2];
            fastest[axis][t] = of[k + 3];
        }
    }

    boolean shut(int axis, int ticks) {
        for (int t = 1; t <= ticks; t++) {
            if (low[axis][t] + ROOM > high[axis][t]) {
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

    boolean run(PlanWholeChain chain, int axis, double slack) {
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
        int same = resume(chain, axis, slack);
        passed[axis] = same;
        if (same > 0) {
            size = sizes[axis][same];
            System.arraycopy(ahead[axis][same], 0, from, 0, 2 * size);
        }
        for (int t = same + 1; t <= n; t++) {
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
            over[axis][t] = 0.0;
            under[axis][t] = 0.0;
            if (chain.slides[j] && keep[j] != 0.0) {
                double step = free[t] - free[j];
                slow(axis, t, -PlanWholeChain.SLIDE - step, PlanWholeChain.SLIDE - step);
            }
            range(axis, t, free[t]);
            speeds(axis, t, free[t] - free[j]);
            int k = RANGES * t;
            before[axis][k] = least[axis][t];
            before[axis][k + 1] = most[axis][t];
            before[axis][k + 2] = slowest[axis][t];
            before[axis][k + 3] = fastest[axis][t];
            clip(1.0, 0.0, high[axis][t] + slack - free[t]);
            clip(-1.0, 0.0, free[t] - low[axis][t] + slack);
            if (size == 0) {
                ranges(axis, t);
                return false;
            }
            passed[axis] = t;
            known[axis] = t;
            range(axis, t, free[t]);
            before[axis][k + 4] = least[axis][t];
            before[axis][k + 5] = most[axis][t];
            if (ahead[axis][t].length < 2 * size) {
                ahead[axis][t] = new double[4 * size];
            }
            System.arraycopy(from, 0, ahead[axis][t], 0, 2 * size);
            sizes[axis][t] = size;
        }
        ranges(axis, n);
        if (onwards || brief) {
            return true;
        }
        System.arraycopy(over[axis], 1, above[axis], 1, n);
        System.arraycopy(under[axis], 1, below[axis], 1, n);
        range(axis, n, free[n]);
        for (int t = n; t > 1; t--) {
            int j = t - 1;
            boolean slowed = above[axis][t] > 0.0 || below[axis][t] > 0.0;
            if (carry[j] == 0.0 || keep[j] == 0.0 || slowed && size > FEW / 2) {
                size = sizes[axis][j];
                System.arraycopy(ahead[axis][j], 0, from, 0, 2 * size);
                range(axis, j, free[j]);
                continue;
            }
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
            double[] shape = ahead[axis][j];
            int corners = sizes[axis][j];
            meet(shape, corners);
            if (size == 0) {
                return false;
            }
            range(axis, j, free[j]);
        }
        return true;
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
        over[axis][t] = Math.max(0.0, b - high);
        under[axis][t] = Math.max(0.0, low - a);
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
        for (int i = 0; i < size; i++) {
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
