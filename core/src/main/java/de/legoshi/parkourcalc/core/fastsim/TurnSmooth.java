package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.anglesolver.solver.WatchScore;

import java.util.function.BooleanSupplier;

public final class TurnSmooth {

    public static final class Result {
        public int[] keys = new int[0];
        public float[] yaws = new float[0];
        public boolean reached;
        public double before;
        public double after;
        public int steps;
        public double watchBefore;
        public double watchAfter;
    }

    private static final double TURN_WEIGHT = 1.0;
    private static final double RATE_WEIGHT = 0.5;
    private static final double SOFT_DEG = 0.5;
    private static final double[] PROBES_DEG = {1.0, 0.25};
    private static final double[] SHARES = {1.0, 0.5, 0.25, 0.125, 0.0625};
    private static final double STIFF_START = 1000.0;
    private static final double STIFF_MIN = 10.0;
    private static final double STIFF_MAX = 1.0e9;
    private static final double RIDGE = 1.0e-6;
    private static final double GAIN = 1.0e-3;
    private static final double LOCK = 1.0e6;
    private static final double PIN_DEG = 2.0;
    private static final double PIN_STIFF = 1000.0;
    private static final int ROUNDS = 4;
    private static final int HOLD_BACK = 1;
    private static final double PUSH = 0.003;
    private static final int PIN_TRIES = 4;
    private static final int MOVE_KEYS = FastMovement.W | FastMovement.S | FastMovement.A | FastMovement.D
            | FastMovement.JUMP;

    private final FastWorld world;
    private final FastWorld[] worlds;
    private final FastPlayer start;
    private final WaveSearch.Goal goal;
    private final int n;
    private final int[] keys;
    private final double[] turn;
    private final Movement189 movement;
    private final FastPlayer scratch = new FastPlayer();
    private final FastPlayer[] before;
    private final double[] px;
    private final double[] pz;
    private final int[] marks;
    private final double[] tx;
    private final double[] tz;
    private final int[] tm;
    private final double[][] jx;
    private final double[][] jz;
    private final boolean[] locked;
    private final boolean[] held;
    private final java.util.List<double[]> rows = new java.util.ArrayList<double[]>();
    private double[][] lastSx;
    private double[][] lastSz;

    private TurnSmooth(FastWorld world, FastWorld[] worlds, FastPlayer start, int[] keys, float[] yaws,
                       WaveSearch.Goal goal) {
        this.world = world;
        this.worlds = worlds;
        this.start = start;
        this.goal = goal;
        this.n = keys.length;
        this.keys = keys;
        this.turn = new double[n];
        double prev = start.yaw;
        double sum = 0.0;
        for (int i = 0; i < n; i++) {
            sum += wrap(yaws[i] - prev);
            prev = yaws[i];
            turn[i] = sum;
        }
        this.movement = new Movement189(world);
        this.before = new FastPlayer[n];
        for (int i = 0; i < n; i++) {
            before[i] = new FastPlayer();
        }
        this.px = new double[n];
        this.pz = new double[n];
        this.marks = new int[n];
        this.tx = new double[n];
        this.tz = new double[n];
        this.tm = new int[n];
        this.jx = new double[n][n];
        this.jz = new double[n][n];
        this.locked = new boolean[n];
        this.held = new boolean[n];
    }

    private BooleanSupplier stop = () -> false;

    public static Result smooth(FastWorld world, FastWorld[] worlds, FastPlayer start, int[] keys, float[] yaws,
                                WaveSearch.Goal goal, long budgetNanos) {
        return smooth(world, worlds, start, keys, yaws, goal, budgetNanos, () -> false);
    }

    public static Result smooth(FastWorld world, FastWorld[] worlds, FastPlayer start, int[] keys, float[] yaws,
                                WaveSearch.Goal goal, long budgetNanos, BooleanSupplier stop) {
        TurnSmooth smooth = new TurnSmooth(world, worlds, start, keys.clone(), yaws, goal);
        smooth.stop = stop;
        return smooth.run(yaws, budgetNanos);
    }

    private boolean running(long end) {
        return !stop.getAsBoolean() && System.nanoTime() < end;
    }

    public static double cost(float startYaw, float[] yaws) {
        double[] v = new double[yaws.length];
        double prev = startYaw;
        double sum = 0.0;
        for (int i = 0; i < yaws.length; i++) {
            sum += wrap(yaws[i] - prev);
            prev = yaws[i];
            v[i] = sum;
        }
        return cost(v);
    }

    private static double cost(double[] v) {
        double sum = 0.0;
        double prev = 0.0;
        double rate = 0.0;
        for (int i = 0; i < v.length; i++) {
            double d = v[i] - prev;
            sum += TURN_WEIGHT * Math.abs(d);
            if (i > 0) {
                sum += RATE_WEIGHT * Math.abs(d - rate);
            }
            rate = d;
            prev = v[i];
        }
        return sum;
    }

    private Result run(float[] yaws, long budgetNanos) {
        long end = System.nanoTime() + budgetNanos;
        Result result = new Result();
        result.keys = keys.clone();
        result.yaws = yaws.clone();
        result.before = cost(turn);
        result.after = result.before;
        result.reached = n > 0 && path(turn, true);
        if (!result.reached) {
            return result;
        }
        rows.add(new double[]{n - 1, 0.0, px[n - 1]});
        rows.add(new double[]{n - 1, 1.0, pz[n - 1]});
        boolean[] pinned = new boolean[n];
        double first = watch(turn);
        double[] best = turn.clone();
        double bestWatch = first;
        for (int round = 0; round < ROUNDS && running(end); round++) {
            result.steps += descend(pinned, end);
            int pins = pin(pinned, end);
            double w = watch(turn);
            if (w < bestWatch) {
                bestWatch = w;
                best = turn.clone();
            }
            if (pins == 0) {
                break;
            }
        }
        if (bestWatch >= first) {
            return result;
        }
        result.after = cost(best);
        result.watchBefore = first;
        result.watchAfter = bestWatch;
        for (int i = 0; i < n; i++) {
            result.yaws[i] = (float) (start.yaw + best[i]);
        }
        return result;
    }

    public static double watch(float startYaw, float[] yaws) {
        double[] d = new double[yaws.length];
        double prev = startYaw;
        for (int i = 0; i < yaws.length; i++) {
            d[i] = wrap(yaws[i] - prev);
            prev = yaws[i];
        }
        return WatchScore.ofDeltas(d).cost;
    }

    private static double watch(double[] v) {
        double[] d = new double[v.length];
        double prev = 0.0;
        for (int i = 0; i < v.length; i++) {
            d[i] = v[i] - prev;
            prev = v[i];
        }
        return WatchScore.ofDeltas(d).cost;
    }

    private int descend(boolean[] pinned, long end) {
        double stiff = STIFF_START;
        double value = cost(turn);
        double[] trial = new double[n];
        double[] fixed = new double[n];
        int steps = 0;
        while (running(end) && stiff <= STIFF_MAX) {
            path(turn, true);
            slopes();
            for (int i = 0; i < n; i++) {
                fixed[i] = pinned[i] ? 0.0 : Double.NaN;
            }
            double[] step = step(stiff, fixed);
            if (step == null) {
                break;
            }
            boolean moved = false;
            for (double share : SHARES) {
                apply(step, share, trial);
                double c = cost(trial);
                if (c < value - GAIN && path(trial, false)) {
                    System.arraycopy(trial, 0, turn, 0, n);
                    value = c;
                    moved = true;
                    steps++;
                    break;
                }
            }
            if (moved) {
                stiff = Math.max(STIFF_MIN, stiff * 0.5);
            } else if (!react(trial)) {
                stiff *= 4.0;
            }
        }
        return steps;
    }

    private boolean react(double[] v) {
        scratch.copyFrom(start);
        double prev = 0.0;
        double was = 0.0;
        double[] moved = new double[n];
        for (int i = 0; i < n; i++) {
            moved[i] = (v[i] - prev) - (turn[i] - was);
            prev = v[i];
            was = turn[i];
        }
        for (int i = 0; i < n; i++) {
            scratch.yaw = (float) (start.yaw + v[i]);
            movement.world(at(i));
            movement.tick(scratch, keys[i]);
            int now = mark(scratch);
            if (now == marks[i]) {
                continue;
            }
            if ((now & 2) != 0 && (marks[i] & 2) == 0 && lastSx != null) {
                double offX = scratch.posX - px[i] - dot(lastSx[i], moved);
                double offZ = scratch.posZ - pz[i] - dot(lastSz[i], moved);
                double ax = Math.abs(offX);
                double az = Math.abs(offZ);
                int axis = ax > 4.0 * az ? 0 : (az > 4.0 * ax ? 1 : -1);
                if (axis >= 0 && Math.max(ax, az) > 1.0e-9 && !has(i, axis)) {
                    double sign = Math.signum(axis == 0 ? offX : offZ);
                    rows.add(new double[]{i, axis, (axis == 0 ? px[i] : pz[i]) + sign * PUSH});
                    return true;
                }
            }
            for (int t = i; t >= Math.max(0, i - 1); t--) {
                boolean added = false;
                for (int axis = 0; axis < 2; axis++) {
                    if (!has(t, axis)) {
                        rows.add(new double[]{t, axis, axis == 0 ? px[t] : pz[t]});
                        added = true;
                    }
                }
                if (added) {
                    return true;
                }
            }
            for (int t = i; t >= Math.max(0, i - HOLD_BACK); t--) {
                if (!held[t]) {
                    held[t] = true;
                    return true;
                }
            }
            return false;
        }
        return false;
    }

    private boolean has(int tick, int axis) {
        for (double[] row : rows) {
            if ((int) row[0] == tick && (int) row[1] == axis) {
                return true;
            }
        }
        return false;
    }

    private void apply(double[] step, double share, double[] out) {
        double sum = 0.0;
        double prev = 0.0;
        for (int i = 0; i < n; i++) {
            double d = turn[i] - prev;
            prev = turn[i];
            sum += d + share * step[i];
            out[i] = sum;
        }
    }

    private int pin(boolean[] pinned, long end) {
        int pins = 0;
        double[] trial = new double[n];
        double[] fixed = new double[n];
        boolean[] tried = new boolean[n];
        double score = watch(turn);
        while (running(end)) {
            int pick = -1;
            double least = PIN_DEG;
            double prev = 0.0;
            for (int i = 0; i < n; i++) {
                double d = Math.abs(turn[i] - prev);
                prev = turn[i];
                if (!pinned[i] && !tried[i] && d < least) {
                    least = d;
                    pick = i;
                }
            }
            if (pick < 0) {
                break;
            }
            tried[pick] = true;
            double own = turn[pick] - (pick > 0 ? turn[pick - 1] : 0.0);
            if (own == 0.0) {
                pinned[pick] = true;
                continue;
            }
            path(turn, true);
            slopes();
            for (int i = 0; i < n; i++) {
                fixed[i] = pinned[i] ? 0.0 : Double.NaN;
            }
            fixed[pick] = -own;
            boolean kept = false;
            for (int attempt = 0; attempt < PIN_TRIES && !kept; attempt++) {
                double stiff = PIN_STIFF;
                double[] step = step(stiff, fixed);
                if (step == null) {
                    break;
                }
                apply(step, 1.0, trial);
                double w = watch(trial);
                if (w > score) {
                    break;
                }
                if (path(trial, false)) {
                    System.arraycopy(trial, 0, turn, 0, n);
                    score = w;
                    kept = true;
                } else if (!react(trial)) {
                    break;
                }
            }
            if (kept) {
                pinned[pick] = true;
                pins++;
            }
        }
        return pins;
    }

    private FastWorld at(int tick) {
        if (worlds == null) {
            return world;
        }
        return worlds[Math.min(tick, worlds.length - 1)];
    }

    private static int mark(FastPlayer p) {
        return (p.onGround ? 1 : 0) | (p.collidedHorizontally ? 2 : 0) | (p.inWater ? 4 : 0) | (p.sprinting ? 8 : 0)
                | ((p.medium & Movement189.MEDIUM_LADDER) != 0 ? 16 : 0);
    }

    private boolean path(double[] v, boolean keep) {
        scratch.copyFrom(start);
        for (int i = 0; i < n; i++) {
            if (keep) {
                before[i].copyFrom(scratch);
            }
            scratch.yaw = (float) (start.yaw + v[i]);
            movement.world(at(i));
            movement.tick(scratch, keys[i]);
            if (keep) {
                px[i] = scratch.posX;
                pz[i] = scratch.posZ;
                marks[i] = mark(scratch);
            }
        }
        return goal.reached(scratch);
    }

    private boolean probe(int from, double yaw) {
        scratch.copyFrom(before[from]);
        boolean same = true;
        for (int i = from; i < n; i++) {
            scratch.yaw = (float) (start.yaw + (i == from ? yaw : turn[i]));
            movement.world(at(i));
            movement.tick(scratch, keys[i]);
            tx[i] = scratch.posX;
            tz[i] = scratch.posZ;
            if (mark(scratch) != marks[i]) {
                same = false;
            }
        }
        return same;
    }

    private void slopes() {
        for (int i = 0; i < n; i++) {
            locked[i] = held[i];
            for (int t = 0; t < n; t++) {
                jx[t][i] = 0.0;
                jz[t][i] = 0.0;
            }
            if ((keys[i] & MOVE_KEYS) == 0) {
                continue;
            }
            boolean done = false;
            for (double h : PROBES_DEG) {
                boolean up = probe(i, turn[i] + h);
                double[] ux = tx.clone();
                double[] uz = tz.clone();
                boolean down = probe(i, turn[i] - h);
                if (!up && !down) {
                    continue;
                }
                for (int t = i; t < n; t++) {
                    if (up && down) {
                        jx[t][i] = (ux[t] - tx[t]) / (2.0 * h);
                        jz[t][i] = (uz[t] - tz[t]) / (2.0 * h);
                    } else if (up) {
                        jx[t][i] = (ux[t] - px[t]) / h;
                        jz[t][i] = (uz[t] - pz[t]) / h;
                    } else {
                        jx[t][i] = (px[t] - tx[t]) / h;
                        jz[t][i] = (pz[t] - tz[t]) / h;
                    }
                }
                done = true;
                break;
            }
            locked[i] = held[i] || !done;
        }
    }

    private double[] step(double stiff, double[] fixed) {
        double[] delta = new double[n];
        double prev = 0.0;
        for (int i = 0; i < n; i++) {
            delta[i] = turn[i] - prev;
            prev = turn[i];
        }
        double[][] h = new double[n][n];
        for (int i = 0; i < n; i++) {
            h[i][i] += TURN_WEIGHT / (Math.abs(delta[i]) + SOFT_DEG);
            if (i > 0) {
                double q = RATE_WEIGHT / (Math.abs(delta[i] - delta[i - 1]) + SOFT_DEG);
                h[i][i] += q;
                h[i - 1][i - 1] += q;
                h[i][i - 1] -= q;
                h[i - 1][i] -= q;
            }
        }
        double[] pull = new double[n];
        for (int i = 0; i < n; i++) {
            double sum = 0.0;
            for (int j = Math.max(0, i - 1); j <= Math.min(n - 1, i + 1); j++) {
                sum += h[i][j] * delta[j];
            }
            pull[i] = sum;
        }
        double[][] sx = new double[n][n];
        double[][] sz = new double[n][n];
        for (int t = 0; t < n; t++) {
            double ax = 0.0;
            double az = 0.0;
            for (int j = t; j >= 0; j--) {
                ax += jx[t][j];
                az += jz[t][j];
                sx[t][j] = ax;
                sz[t][j] = az;
            }
        }
        for (int i = 0; i < n; i++) {
            for (int j = 0; j <= i; j++) {
                double sum = 0.0;
                for (int t = i; t < n; t++) {
                    sum += sx[t][i] * sx[t][j] + sz[t][i] * sz[t][j];
                }
                sum *= stiff;
                for (int t = i; t < n; t++) {
                    if (locked[t]) {
                        sum += LOCK;
                    }
                }
                h[i][j] += sum;
                if (i != j) {
                    h[j][i] += sum;
                }
            }
            h[i][i] += RIDGE;
        }
        int[] free = new int[n];
        int m = 0;
        for (int i = 0; i < n; i++) {
            if (Double.isNaN(fixed[i])) {
                free[m++] = i;
            }
        }
        double[] d = new double[n];
        for (int i = 0; i < n; i++) {
            d[i] = Double.isNaN(fixed[i]) ? 0.0 : fixed[i];
        }
        if (m == 0) {
            return d;
        }
        double[][] k = new double[m][m];
        double[] g = new double[m];
        for (int a = 0; a < m; a++) {
            int i = free[a];
            double sum = pull[i];
            for (int j = 0; j < n; j++) {
                if (!Double.isNaN(fixed[j])) {
                    sum += h[i][j] * fixed[j];
                }
            }
            g[a] = sum;
            for (int b = 0; b < m; b++) {
                k[a][b] = h[i][free[b]];
            }
        }
        if (!factor(k)) {
            return null;
        }
        int count = rows.size();
        double[][] lines = new double[count][];
        double[][] solved = new double[count][];
        double[] miss = new double[count];
        for (int r = 0; r < count; r++) {
            double[] row = rows.get(r);
            int t = (int) row[0];
            double[] slope = row[1] == 0.0 ? sx[t] : sz[t];
            double gap = row[2] - (row[1] == 0.0 ? px[t] : pz[t]);
            double[] line = new double[m];
            for (int a = 0; a < m; a++) {
                line[a] = slope[free[a]];
            }
            for (int j = 0; j < n; j++) {
                if (!Double.isNaN(fixed[j])) {
                    gap -= slope[j] * fixed[j];
                }
            }
            lines[r] = line;
            solved[r] = solve(k, line);
            miss[r] = gap;
        }
        double[] kp = solve(k, g);
        double[][] schur = new double[count][count + 1];
        double trace = 0.0;
        for (int r = 0; r < count; r++) {
            for (int c = 0; c < count; c++) {
                schur[r][c] = dot(lines[r], solved[c]);
            }
            trace += schur[r][r];
            schur[r][count] = -dot(lines[r], kp) - miss[r];
        }
        for (int r = 0; r < count; r++) {
            schur[r][r] += 1.0e-10 * trace + 1.0e-300;
        }
        double[] lambda = eliminate(schur);
        for (int a = 0; a < m; a++) {
            double v = -kp[a];
            for (int r = 0; r < count; r++) {
                v -= solved[r][a] * lambda[r];
            }
            d[free[a]] = v;
        }
        lastSx = sx;
        lastSz = sz;
        return d;
    }

    private static double[] eliminate(double[][] m) {
        int size = m.length;
        for (int c = 0; c < size; c++) {
            int best = c;
            for (int r = c + 1; r < size; r++) {
                if (Math.abs(m[r][c]) > Math.abs(m[best][c])) {
                    best = r;
                }
            }
            double[] swap = m[c];
            m[c] = m[best];
            m[best] = swap;
            double pivot = m[c][c];
            if (pivot == 0.0) {
                continue;
            }
            for (int r = c + 1; r < size; r++) {
                double f = m[r][c] / pivot;
                if (f != 0.0) {
                    for (int q = c; q <= size; q++) {
                        m[r][q] -= f * m[c][q];
                    }
                }
            }
        }
        double[] out = new double[size];
        for (int r = size - 1; r >= 0; r--) {
            double v = m[r][size];
            for (int q = r + 1; q < size; q++) {
                v -= m[r][q] * out[q];
            }
            out[r] = m[r][r] == 0.0 ? 0.0 : v / m[r][r];
        }
        return out;
    }

    private static double dot(double[] a, double[] b) {
        double sum = 0.0;
        for (int i = 0; i < a.length; i++) {
            sum += a[i] * b[i];
        }
        return sum;
    }

    private static boolean factor(double[][] m) {
        int size = m.length;
        for (int j = 0; j < size; j++) {
            double sum = m[j][j];
            for (int k = 0; k < j; k++) {
                sum -= m[j][k] * m[j][k];
            }
            if (!(sum > 0.0)) {
                return false;
            }
            double root = Math.sqrt(sum);
            m[j][j] = root;
            for (int i = j + 1; i < size; i++) {
                double v = m[i][j];
                for (int k = 0; k < j; k++) {
                    v -= m[i][k] * m[j][k];
                }
                m[i][j] = v / root;
            }
        }
        return true;
    }

    private static double[] solve(double[][] lower, double[] rhs) {
        int size = rhs.length;
        double[] y = new double[size];
        for (int i = 0; i < size; i++) {
            double v = rhs[i];
            for (int k = 0; k < i; k++) {
                v -= lower[i][k] * y[k];
            }
            y[i] = v / lower[i][i];
        }
        for (int i = size - 1; i >= 0; i--) {
            double v = y[i];
            for (int k = i + 1; k < size; k++) {
                v -= lower[k][i] * y[k];
            }
            y[i] = v / lower[i][i];
        }
        return y;
    }

    private static double wrap(double yaw) {
        double v = yaw % 360.0;
        if (v >= 180.0) {
            v -= 360.0;
        }
        if (v < -180.0) {
            v += 360.0;
        }
        return v;
    }
}
