package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;

final class PlanWholeReach {

    private static final int CORNERS = 1024;
    private static final int FEW = 200;
    private static final double FAR = 1.0e4;
    private static final double ROOM = 1.0e-7;

    final double[][] low;
    final double[][] high;
    final double[][] least;
    final double[][] most;
    private final double[][][] ahead;
    private final int[][] sizes;
    private final double[] far = new double[2];
    private double[] from = new double[2 * CORNERS];
    private double[] to = new double[2 * CORNERS];
    private int size;

    PlanWholeReach(int ticks) {
        low = new double[2][ticks + 1];
        high = new double[2][ticks + 1];
        least = new double[2][ticks + 1];
        most = new double[2][ticks + 1];
        ahead = new double[2][ticks + 1][128];
        sizes = new int[2][ticks + 1];
    }

    boolean shut(int axis, int ticks) {
        for (int t = 1; t <= ticks; t++) {
            if (low[axis][t] + ROOM > high[axis][t]) {
                return true;
            }
        }
        return false;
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
            clip(1.0, 0.0, high[axis][t] + slack - free[t]);
            clip(-1.0, 0.0, free[t] - low[axis][t] + slack);
            if (chain.slides[j] && keep[j] != 0.0) {
                double step = free[t] - free[j];
                clip(0.0, 1.0, PlanWholeChain.SLIDE + slack - step);
                clip(0.0, -1.0, PlanWholeChain.SLIDE + slack + step);
            }
            if (size == 0) {
                return false;
            }
            if (ahead[axis][t].length < 2 * size) {
                ahead[axis][t] = new double[4 * size];
            }
            System.arraycopy(from, 0, ahead[axis][t], 0, 2 * size);
            sizes[axis][t] = size;
        }
        range(axis, n, free[n]);
        for (int t = n; t > 1; t--) {
            int j = t - 1;
            if (carry[j] == 0.0 || keep[j] == 0.0) {
                size = sizes[axis][j];
                System.arraycopy(ahead[axis][j], 0, from, 0, 2 * size);
                range(axis, j, free[j]);
                continue;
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
