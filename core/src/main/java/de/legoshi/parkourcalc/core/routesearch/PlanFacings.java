package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.Far;
import java.util.Arrays;
import java.util.Random;

final class PlanFacings {

    static final int SETS = PlanCalmModel.SETS.length;
    private static final double SWAP = 3.0;

    private static final int STEPS_AROUND = 48;
    final int STEPS;
    final double STEP;
    private final int STATES;
    final PlanCalmModel model;
    final int n;
    final int rows;
    final double[] base;
    private final double[][] gain;
    private final double start;
    private final double[][] pushX;
    private final double[][] pushZ;
    private final int[][] from;
    private double[] cost;
    private double[] next;
    private final double[] opened;
    private final int[] openedFrom;
    private final double[] broad;
    private final int[] broadFrom;
    private final double[] wantX;
    private final double[] wantZ;
    final int[][] arc;
    private final boolean[][] after;

    PlanFacings(PlanCalmModel model, double start) {
        this(model, start, STEPS_AROUND, null);
    }

    PlanFacings(PlanCalmModel model, double start, int steps, boolean[][] keeps) {
        this.keeps = keeps;
        STEPS = steps;
        STEP = 360.0 / steps;
        STATES = STEPS * SETS * 2;
        cost = new double[STATES];
        next = new double[STATES];
        opened = new double[STATES];
        openedFrom = new int[STATES];
        broad = new double[2 * steps];
        broadFrom = new int[2 * steps];
        this.model = model;
        this.start = start;
        n = model.n;
        rows = model.count;
        base = new double[rows];
        gain = new double[rows][n];
        pushX = new double[n][STATES];
        pushZ = new double[n][STATES];
        from = new int[n][STATES];
        wantX = new double[n];
        wantZ = new double[n];
        arc = new int[n][];
        after = new boolean[n][2 * SETS];
        double[] v = new double[2];
        for (int t = 0; t < n; t++) {
            for (int s = 0; s < 2 * SETS; s++) {
                after[t][s] = model.sprintsAfter(t, s / 2, s % 2 == 1);
            }
            arc[t] = new int[]{0, STEPS};
            for (int state = 0; state < STATES; state++) {
                model.thrust(t, yaw(state / SETS / 2), state / 2 % SETS, state % 2 == 1, v);
                pushX[t][state] = v[0];
                pushZ[t][state] = v[1];
            }
        }
        for (int k = 0; k < rows; k++) {
            row(k);
        }
    }

    double yaw(int step) {
        return PlanCalm.wrap(step * STEP);
    }

    private void row(int k) {
        int i = model.axis[k];
        int t = model.kind[k] == PlanCalmModel.PLACE ? model.tick[k] - 1 : model.tick[k];
        double place = model.kind[k] == PlanCalmModel.MOVE ? 0.0 : 1.0;
        double speed = 0.0;
        double at = model.limit[k];
        double way = model.sign[k];
        double[] line = gain[k];
        if (model.kind[k] == PlanCalmModel.REACH) {
            speed = 1.0;
        } else if (model.kind[k] != PlanCalmModel.PLACE) {
            double g = model.kind[k] == PlanCalmModel.RAW ? model.slows[t] : 1.0;
            line[t] = way * g;
            speed = keeps == null || keeps[i][t] ? g : 0.0;
            at += way * speed * model.push[i][t];
            t--;
        }
        for (; t >= 0; t--) {
            if (model.hit[i][t] != 0) {
                at += way * place * model.wall[i][t];
                base[k] = at;
                return;
            }
            double g = model.slows[t] * ((model.stuck[i][t] ? 0.0 : place) + model.drag[t] * speed);
            at += way * ((model.stuck[i][t] ? 0.0 : place * model.trim[i][t]) + speed * model.kick[i][t]);
            line[t] = way * g;
            speed = keeps == null || keeps[i][t] ? g : 0.0;
            at += way * speed * model.push[i][t];
        }
        at += way * (place * PlanCalmModel.x(model.trace[0], i) + speed * (i == 0 ? model.trace[0].motionX : model.trace[0].motionZ));
        base[k] = at;
    }

    double bound(double[] price, double limit, double[] yaw, int[] set) {
        double out = want(price);
        int wide = (int) Math.floor(limit / STEP + 1.0e-9);
        double[] now = new double[2 * STEPS];
        double[] then = new double[2 * STEPS];
        double[] reach = new double[2 * STEPS];
        for (int t = 0; t < n; t++) {
            for (int y = 0; y < STEPS; y++) {
                if (t == 0) {
                    boolean near = Math.abs(PlanCalm.wrap(yaw(y) - start)) <= limit;
                    reach[2 * y] = near && !model.sprintsAtStart ? 0.0 : PlanCalm.NONE;
                    reach[2 * y + 1] = near && model.sprintsAtStart ? 0.0 : PlanCalm.NONE;
                    continue;
                }
                for (int b = 0; b < 2; b++) {
                    int best = 2 * y + b;
                    double least = now[best];
                    if (y > 0 && openedFrom[2 * (y - 1) + b] / 2 != (y - 1 - wide + STEPS) % STEPS) {
                        best = openedFrom[2 * (y - 1) + b];
                        least = now[best];
                        int in = 2 * ((y + wide) % STEPS) + b;
                        if (now[in] < least) {
                            least = now[in];
                            best = in;
                        }
                        reach[2 * y + b] = least;
                        openedFrom[2 * y + b] = best;
                        continue;
                    }
                    for (int d = 1; d <= wide; d++) {
                        int up = y + d >= STEPS ? 2 * (y + d - STEPS) + b : 2 * (y + d) + b;
                        int down = y - d < 0 ? 2 * (y - d + STEPS) + b : 2 * (y - d) + b;
                        if (now[up] < least) {
                            least = now[up];
                            best = up;
                        }
                        if (now[down] < least) {
                            least = now[down];
                            best = down;
                        }
                    }
                    reach[2 * y + b] = least;
                    openedFrom[2 * y + b] = best;
                }
            }
            Arrays.fill(then, PlanCalm.NONE);
            boolean leans = model.leans(t);
            double x = wantX[t];
            double z = wantZ[t];
            for (int q = 0; q < arc[t][1]; q++) {
                int y = arc[t][0] + q >= STEPS ? arc[t][0] + q - STEPS : arc[t][0] + q;
                for (int b = 0; b < 2; b++) {
                    double c = reach[2 * y + b];
                    if (c >= PlanCalm.NONE) {
                        continue;
                    }
                    for (int s = 0; s < SETS; s++) {
                        if (s == PlanCalmModel.STILL && leans) {
                            continue;
                        }
                        int state = (y * SETS + s) * 2 + b;
                        double v = c + x * pushX[t][state] + z * pushZ[t][state];
                        int to = 2 * y + (after[t][2 * s + b] ? 1 : 0);
                        if (v < then[to]) {
                            then[to] = v;
                            from[t][to] = openedFrom[2 * y + b] * SETS + s;
                        }
                    }
                }
            }
            double[] old = now;
            now = then;
            then = old;
        }
        int best = 0;
        for (int state = 1; state < 2 * STEPS; state++) {
            best = now[state] < now[best] ? state : best;
        }
        if (now[best] >= PlanCalm.NONE) {
            return PlanCalm.NONE;
        }
        out += now[best];
        for (int t = n - 1; t >= 0; t--) {
            yaw[t] = yaw(best / 2);
            set[t] = from[t][best] % SETS;
            best = from[t][best] / SETS;
        }
        return out;
    }

    private double want(double[] price) {
        Arrays.fill(wantX, 0.0);
        Arrays.fill(wantZ, 0.0);
        double out = 0.0;
        for (int k = 0; k < rows; k++) {
            if (price[k] == 0.0) {
                continue;
            }
            out += price[k] * base[k];
            double[] want = model.axis[k] == 0 ? wantX : wantZ;
            for (int t = 0; t < n; t++) {
                want[t] += price[k] * gain[k][t];
            }
        }
        return out;
    }

    void near(double[][] want, double worth, double limit, double turning, double swapping, double[] yaw, int[] set) {
        for (int t = 0; t < n; t++) {
            wantX[t] = -2.0 * worth * want[0][t];
            wantZ[t] = -2.0 * worth * want[1][t];
        }
        chain(worth, limit, turning, swapping, yaw, set);
    }

    double[][] thrusts(double[] yaw, int[] set) {
        double[][] out = new double[2][n];
        double[] v = new double[2];
        boolean fast = model.sprintsAtStart;
        for (int t = 0; t < n; t++) {
            model.thrust(t, yaw[t], set[t], fast, v);
            out[0][t] = v[0];
            out[1][t] = v[1];
            fast = model.sprintsAfter(t, set[t], fast);
        }
        return out;
    }

    double[][] project(double[][] at, int sweeps) {
        if (gram == null) {
            gram = new double[rows][rows];
            for (int k = 0; k < rows; k++) {
                for (int j = 0; j < rows && model.count > 0; j++) {
                    for (int t = 0; t < n && model.axis[k] == model.axis[j]; t++) {
                        gram[k][j] += gain[k][t] * gain[j][t];
                    }
                }
            }
        }
        double[] miss = base.clone();
        for (int k = 0; k < rows; k++) {
            for (int t = 0; t < n; t++) {
                miss[k] += gain[k][t] * at[model.axis[k]][t];
            }
        }
        double[] price = new double[rows];
        for (int sweep = 0; sweep < sweeps; sweep++) {
            double most = 0.0;
            for (int k = 0; k < rows; k++) {
                if (gram[k][k] < 1.0e-12) {
                    continue;
                }
                double now = Math.max(0.0, price[k] + miss[k] / gram[k][k]);
                double d = now - price[k];
                if (d == 0.0) {
                    continue;
                }
                price[k] = now;
                most = Math.max(most, Math.abs(d) * gram[k][k]);
                for (int j = 0; j < rows; j++) {
                    miss[j] -= d * gram[j][k];
                }
            }
            if (most < 1.0e-5) {
                break;
            }
        }
        double[][] out = {at[0].clone(), at[1].clone()};
        for (int k = 0; k < rows; k++) {
            for (int t = 0; t < n && price[k] > 0.0; t++) {
                out[model.axis[k]][t] -= price[k] * gain[k][t];
            }
        }
        return out;
    }

    private double[][] gram;
    private final boolean[][] keeps;

    private double chain(double worth, double limit, double turning, double swapping, double[] yaw, int[] set) {
        int wide = (int) Math.floor(limit / STEP + 1.0e-9);
        double[] bend = new double[wide + 1];
        for (int d = 0; d <= wide; d++) {
            bend[d] = turning * (d * STEP + PlanCalm.steep(d * STEP));
        }
        double swap = swapping * SWAP;
        for (int t = 0; t < n; t++) {
            Arrays.fill(next, PlanCalm.NONE);
            open(t, limit, bend, wide, swap, turning);
            boolean leans = model.leans(t);
            for (int q = 0; q < arc[t][1]; q++) {
                int y = (arc[t][0] + q) % STEPS;
                for (int s = 0; s < SETS; s++) {
                    if (s == PlanCalmModel.STILL && leans) {
                        continue;
                    }
                    for (int b = 0; b < 2; b++) {
                        int state = (y * SETS + s) * 2 + b;
                        double c = opened[state];
                        if (c >= PlanCalm.NONE) {
                            continue;
                        }
                        double x = pushX[t][state];
                        double z = pushZ[t][state];
                        c += (worth * x + wantX[t]) * x + (worth * z + wantZ[t]) * z;
                        int to = (y * SETS + s) * 2 + (after[t][2 * s + b] ? 1 : 0);
                        if (c < next[to]) {
                            next[to] = c;
                            from[t][to] = openedFrom[state];
                        }
                    }
                }
            }
            double[] old = cost;
            cost = next;
            next = old;
        }
        int best = 0;
        for (int state = 1; state < STATES; state++) {
            best = cost[state] < cost[best] ? state : best;
        }
        double out = cost[best];
        if (out >= PlanCalm.NONE) {
            return PlanCalm.NONE;
        }
        for (int t = n - 1; t >= 0; t--) {
            yaw[t] = yaw(best / SETS / 2);
            set[t] = best / 2 % SETS;
            best = from[t][best];
        }
        return out;
    }

    private void open(int t, double limit, double[] bend, int wide, double swap, double turning) {
        Arrays.fill(opened, PlanCalm.NONE);
        Arrays.fill(broad, PlanCalm.NONE);
        if (t == 0) {
            int b = model.sprintsAtStart ? 1 : 0;
            for (int y = 0; y < STEPS; y++) {
                double d = Math.abs(PlanCalm.wrap(yaw(y) - start));
                for (int s = 0; s < SETS && d <= limit; s++) {
                    opened[(y * SETS + s) * 2 + b] = turning * (d + PlanCalm.steep(d));
                }
            }
            return;
        }
        for (int q = 0; q < arc[t - 1][1]; q++) {
            int y = (arc[t - 1][0] + q) % STEPS;
            for (int b = 0; b < 2; b++) {
                int least = 0;
                for (int s = 1; s < SETS; s++) {
                    least = cost[(y * SETS + s) * 2 + b] < cost[(y * SETS + least) * 2 + b] ? s : least;
                }
                double low = cost[(y * SETS + least) * 2 + b] + swap;
                if (low >= PlanCalm.NONE) {
                    continue;
                }
                spread(broad, broadFrom, 2 * y + b, 2, low, (y * SETS + least) * 2 + b, bend, wide);
                for (int s = 0; s < SETS; s++) {
                    int own = (y * SETS + s) * 2 + b;
                    if (cost[own] < low) {
                        spread(opened, openedFrom, own, 2 * SETS, cost[own], own, bend, wide);
                    }
                }
            }
        }
        for (int y = 0; y < STEPS; y++) {
            for (int b = 0; b < 2; b++) {
                double low = broad[2 * y + b];
                for (int s = 0; s < SETS; s++) {
                    int own = (y * SETS + s) * 2 + b;
                    if (low < opened[own]) {
                        opened[own] = low;
                        openedFrom[own] = broadFrom[2 * y + b];
                    }
                }
            }
        }
    }

    private static void spread(double[] to, int[] source, int at, int stride, double cost, int from, double[] bend, int wide) {
        int size = to.length;
        for (int d = -wide, k = at - wide * stride; d <= wide; d++, k += stride) {
            int i = k < 0 ? k + size : k >= size ? k - size : k;
            double now = cost + bend[d < 0 ? -d : d];
            if (now < to[i]) {
                to[i] = now;
                source[i] = from;
            }
        }
    }

    Follow follow(Random random, double[][] own, double limit) {
        return new Follow(random, own, limit);
    }

    final class Follow {
        private final double limit;
        private final double turning;
        private final double grow;
        private double worth;
        private double[][] to = new double[2][n];
        private final double[][] slack = new double[2][n];

        private Follow(Random random, double[][] own, double limit) {
            this.limit = limit;
            turning = 0.3 + random.nextDouble();
            worth = Math.pow(10.0, 2.5 + 1.5 * random.nextDouble());
            grow = Math.pow(10.0, 0.04 + 0.08 * random.nextDouble());
            double noise = random.nextInt(4) == 0 ? 0.0 : 0.6 * random.nextDouble();
            double keep = random.nextInt(3) == 0 ? 0.0 : random.nextDouble();
            for (int t = 0; t < n; t++) {
                double size = Far.of(own[0][t], own[1][t]);
                to[0][t] = keep * own[0][t] + noise * size * random.nextGaussian();
                to[1][t] = keep * own[1][t] + noise * size * random.nextGaussian();
            }
            to = project(to, 100);
        }

        double step(double[] yaw, int[] set) {
            double[][] want = new double[2][n];
            for (int i = 0; i < 2; i++) {
                for (int t = 0; t < n; t++) {
                    want[i][t] = to[i][t] - slack[i][t];
                }
            }
            near(want, worth, limit, turning, turning, yaw, set);
            double[][] push = thrusts(yaw, set);
            for (int i = 0; i < 2; i++) {
                for (int t = 0; t < n; t++) {
                    push[i][t] += slack[i][t];
                }
            }
            to = project(push, 60);
            worth *= grow;
            for (int i = 0; i < 2; i++) {
                for (int t = 0; t < n; t++) {
                    slack[i][t] = (push[i][t] - to[i][t]) / grow;
                }
            }
            double sum = 0.0;
            for (double v : miss(yaw, set)) {
                sum += v > 0.0 ? v * v : 0.0;
            }
            return Math.sqrt(sum);
        }
    }

    double[] miss(double[] yaw, int[] set) {
        double[] out = base.clone();
        double[] x = new double[n];
        double[] z = new double[n];
        double[] v = new double[2];
        boolean fast = model.sprintsAtStart;
        for (int t = 0; t < n; t++) {
            model.thrust(t, yaw[t], set[t], fast, v);
            x[t] = v[0];
            z[t] = v[1];
            fast = model.sprintsAfter(t, set[t], fast);
        }
        for (int k = 0; k < rows; k++) {
            double[] u = model.axis[k] == 0 ? x : z;
            for (int t = 0; t < n; t++) {
                out[k] += gain[k][t] * u[t];
            }
        }
        return out;
    }
}
