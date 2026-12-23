package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.routesearch.RouteStyle;

import java.util.Arrays;
import java.util.Random;
import java.util.function.BooleanSupplier;

public final class EvenTurns {

    public static final class Result {
        public int[] keys;
        public float[] yaws;
        public double before;
        public double after;
        public boolean calmer;
        public long tried;
        public long taken;
    }

    private static final int LEAST = 5;
    private static final int WIDEST = 40;
    private static final int STEPS = 22;
    private static final int GUESSES = 24;
    private static final double SAME = 1.0e-7;
    private static final double DRIFT = 2.0e-6;
    private static final double NEAR = 1.0e-4;
    private static final double HOT = 12.0;
    private static final int[] SETS = {FastMovement.W, FastMovement.W | FastMovement.A, FastMovement.W | FastMovement.D, FastMovement.A, FastMovement.D,
            FastMovement.S, FastMovement.S | FastMovement.A, FastMovement.S | FastMovement.D, 0};
    private static final double[] LOSS = {0.0, 0.0, 0.0, 6.0, 6.0, 8.0, 8.0, 8.0, 25.0};
    private static final int MOVES = FastMovement.W | FastMovement.A | FastMovement.S | FastMovement.D;

    private final FastWorld[] worlds;
    private final FastPlayer[] old;
    private final FastPlayer[] aims;
    private final FastPlayer[] now;
    private final FastPlayer spare = new FastPlayer();
    private final Movement189 movement;
    private final EvenTurnsFit fit;
    private int[] keys;
    private float[] yaws;
    private final double first;
    private final int to;
    private final Random random;
    private final Guard guard;
    private final boolean styled;
    private int[] bestKeys;
    private float[] bestYaws;
    private double bestScore;
    private long tried;
    private long taken;

    public interface Guard {
        boolean holds(FastPlayer[] states, float[] yaws);
    }

    private EvenTurns(FastWorld[] worlds, FastPlayer from, int[] keys, float[] yaws, WaveSearch.Goal goal, long seed, Guard guard, boolean styled) {
        this.guard = guard;
        this.worlds = worlds;
        this.keys = keys.clone();
        this.yaws = yaws.clone();
        to = keys.length;
        first = from.yaw;
        random = new Random(seed);
        movement = new Movement189(worlds[0]);
        old = new FastPlayer[to + 1];
        old[0] = from.copy();
        for (int i = 0; i < to; i++) {
            old[i + 1] = old[i].copy();
            old[i + 1].yaw = yaws[i];
            movement.world(worlds[i]);
            movement.tick(old[i + 1], keys[i]);
        }
        aims = old.clone();
        now = new FastPlayer[to + 1];
        for (int i = 0; i <= to; i++) {
            now[i] = old[i].copy();
        }
        fit = new EvenTurnsFit(worlds, aims);
        fit.goal = goal != null && goal.reached(old[to]) ? goal : null;
        this.styled = styled;
        bestScore = cost(0, to);
        bestKeys = keys.clone();
        bestYaws = yaws.clone();
    }

    public static Result calm(FastWorld world, FastWorld[] worlds, FastPlayer origin, int[] keys, float[] yaws, WaveSearch.Goal goal, long nanos, int threads, BooleanSupplier cancelled) {
        FastWorld[] timeline = new FastWorld[Math.max(1, keys.length)];
        for (int i = 0; i < timeline.length; i++) {
            timeline[i] = worlds == null || worlds.length == 0 ? world : worlds[Math.min(i, worlds.length - 1)];
        }
        Result out = calm(timeline, origin, keys, yaws, goal, nanos, threads, cancelled, null, RouteStyle.ON);
        return out.calmer ? out : null;
    }

    public static Result calm(FastWorld[] worlds, FastPlayer from, int[] keys, float[] yaws, WaveSearch.Goal goal, long nanos, int threads, BooleanSupplier stop) {
        return calm(worlds, from, keys, yaws, goal, nanos, threads, stop, null);
    }

    public static Result calm(FastWorld[] worlds, FastPlayer from, int[] keys, float[] yaws, WaveSearch.Goal goal, long nanos, int threads, BooleanSupplier stop, Guard guard) {
        return calm(worlds, from, keys, yaws, goal, nanos, threads, stop, guard, false);
    }

    private static Result calm(FastWorld[] worlds, FastPlayer from, int[] keys, float[] yaws, WaveSearch.Goal goal, long nanos, int threads, BooleanSupplier stop, Guard guard, boolean styled) {
        long until = System.nanoTime() + nanos;
        Result out = new Result();
        out.keys = keys;
        out.yaws = yaws;
        if (keys.length < LEAST || from.yaw != from.yaw) {
            return out;
        }
        EvenTurns[] crew = new EvenTurns[Math.max(1, threads)];
        for (int i = 0; i < crew.length; i++) {
            crew[i] = new EvenTurns(worlds, from, keys, yaws, goal, 7L + i, guard, styled);
        }
        out.before = crew[0].bestScore;
        out.after = out.before;
        if (!together(crew, until, stop)) {
            return out;
        }
        for (EvenTurns one : crew) {
            out.tried += one.tried;
            out.taken += one.taken;
            if (one.bestScore < out.after - 1.0e-6 && one.holds()) {
                out.after = one.bestScore;
                out.keys = one.bestKeys;
                out.yaws = one.bestYaws;
                out.calmer = true;
            }
        }
        return out;
    }

    private static boolean together(EvenTurns[] crew, long until, BooleanSupplier stop) {
        Thread[] running = new Thread[crew.length];
        for (int i = 1; i < crew.length; i++) {
            EvenTurns one = crew[i];
            running[i] = new Thread(() -> {
                try {
                    one.walk(until, stop);
                } catch (RuntimeException e) {
                    one.bestScore = Double.POSITIVE_INFINITY;
                }
            }, "pkc-route-even");
            running[i].setDaemon(true);
            running[i].start();
        }
        crew[0].walk(until, stop);
        for (int i = 1; i < crew.length; i++) {
            try {
                running[i].join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return true;
    }

    private void follow(int from) {
        for (int i = from; i < to; i++) {
            now[i + 1].copyFrom(now[i]);
            now[i + 1].yaw = yaws[i];
            movement.world(worlds[i]);
            movement.tick(now[i + 1], keys[i]);
        }
        for (int i = 1; i <= to; i++) {
            boolean even = Math.abs(now[i].posY - old[i].posY) <= SAME && now[i].onGround == old[i].onGround;
            aims[i] = even && EvenTurnsFit.apart(now[i], old[i]) < NEAR ? old[i] : now[i].copy();
        }
    }

    private boolean holds() {
        FastPlayer p = old[0].copy();
        for (int i = 0; i < to; i++) {
            p.yaw = bestYaws[i];
            movement.world(worlds[i]);
            movement.tick(p, bestKeys[i]);
        }
        return fit.goal != null ? fit.goal.reached(p) : EvenTurnsFit.like(p, old[to]) && EvenTurnsFit.apart(p, old[to]) <= DRIFT;
    }

    private double before(int a) {
        return a == 0 ? first : yaws[a - 1];
    }

    private int held(int a) {
        return keys[Math.max(0, a - 1)];
    }

    private double turn(int row) {
        return row < 0 || row >= to ? 0.0 : EvenTurnsFit.turn(before(row), yaws[row]);
    }

    private double[] turns(int from, int last) {
        int a = Math.max(0, from);
        int b = Math.min(to - 1, last);
        double[] out = new double[Math.max(0, b - a + 1)];
        for (int i = 0; i < out.length; i++) {
            out[i] = turn(a + i);
        }
        return out;
    }

    private double slice(int a, int m) {
        int s = Math.max(0, a - EvenTurnsFit.AROUND);
        int e = Math.min(to, m + EvenTurnsFit.AROUND);
        fit.first = a - s;
        fit.from = before(s);
        fit.came = s == 0 ? old[0].turnRate : turn(s - 1);
        fit.sliceYaw = new double[e - s];
        fit.sliceKeys = new int[e - s];
        fit.slicePlace = new double[2][e - s + 1];
        for (int i = s; i <= e; i++) {
            if (i < e) {
                fit.sliceYaw[i - s] = yaws[i];
                fit.sliceKeys[i - s] = keys[i];
            }
            fit.slicePlace[0][i - s] = now[i].posX;
            fit.slicePlace[1][i - s] = now[i].posZ;
        }
        return EvenTurnsFit.STYLE * RouteStyle.cost(fit.from, fit.came, fit.sliceYaw, fit.sliceKeys, fit.slicePlace);
    }

    private double cost(int a, int m) {
        if (styled) {
            return slice(a, m);
        }
        double sum = EvenTurnsFit.watch(turns(a - EvenTurnsFit.AROUND, m + EvenTurnsFit.AROUND));
        for (int i = a; i <= Math.min(m, to - 1); i++) {
            sum += EvenTurnsFit.price(turn(i)) + EvenTurnsFit.even(turn(i - 1), turn(i)) + EvenTurnsFit.swap(held(i), keys[i]);
        }
        return m + 1 < to ? sum + EvenTurnsFit.even(turn(m), turn(m + 1)) : m < to ? sum + EvenTurnsFit.even(turn(m), 0.0) : sum;
    }

    private void walk(long until, BooleanSupplier stop) {
        long began = System.nanoTime();
        double[] heavy = new double[to];
        while (true) {
            double gone = (System.nanoTime() - began) / (double) Math.max(1L, until - began);
            if (gone >= 1.0 || stop.getAsBoolean()) {
                return;
            }
            double sum = 0.0;
            for (int i = 0; i < to; i++) {
                sum += 0.3 + EvenTurnsFit.price(turn(i)) + EvenTurnsFit.even(turn(i - 1), turn(i));
                heavy[i] = sum;
            }
            for (int go = 0; go < GUESSES && System.nanoTime() < until; go++) {
                int spot = Arrays.binarySearch(heavy, random.nextDouble() * sum);
                int row = Math.min(to - 1, spot < 0 ? -spot - 1 : spot);
                int size = LEAST + random.nextInt(random.nextInt(WIDEST - LEAST) + 1);
                int a = Math.max(0, row - random.nextInt(size + 1));
                int m = Math.min(to, a + size);
                a = Math.max(0, m - size);
                if (m - a < LEAST) {
                    continue;
                }
                double heat = HOT * (1.0 - gone) * (1.0 - gone);
                double bar = cost(a, m) - 0.05 - heat * Math.log(Math.max(1.0e-9, random.nextDouble()));
                guess(a, m, row);
                if (solve(a, m, bar) && commit(a, m)) {
                    taken++;
                    break;
                }
            }
        }
    }

    private boolean solve(int a, int m, double bar) {
        int n = m - a;
        fit.trace[0].copyFrom(now[a]);
        tried++;
        double last = before(a);
        for (int t = 0; t < n; t++) {
            fit.yaw[t] = last + EvenTurnsFit.turn(last, fit.yaw[t]);
            last = fit.yaw[t];
        }
        fit.open = m == to;
        fit.styled = styled;
        if (styled) {
            slice(a, m);
        }
        fit.lead = turn(a - 1);
        fit.trail = turn(m + 1);
        fit.head = turns(a - EvenTurnsFit.AROUND, a - 1);
        fit.tail = turns(m + 1, m + EvenTurnsFit.AROUND);
        int next = Math.min(m, to - 1);
        return fit.fit(a, n, before(a), held(a), yaws[next], keys[next], bar, STEPS);
    }

    private boolean commit(int a, int m) {
        spare.copyFrom(fit.trace[m - a]);
        for (int i = m; i < to; i++) {
            spare.yaw = yaws[i];
            movement.world(worlds[i]);
            movement.tick(spare, keys[i]);
            if (Math.abs(spare.posY - aims[i + 1].posY) > SAME || spare.onGround != aims[i + 1].onGround) {
                return false;
            }
        }
        if (fit.goal != null ? !fit.goal.reached(spare) : EvenTurnsFit.apart(spare, old[to]) > DRIFT) {
            return false;
        }
        int[] keptKeys = guard == null ? null : keys.clone();
        float[] keptYaws = guard == null ? null : yaws.clone();
        for (int t = 0; t < m - a; t++) {
            keys[a + t] = fit.keys[t];
            yaws[a + t] = fit.cast[t];
            now[a + t + 1].copyFrom(fit.trace[t + 1]);
        }
        follow(m);
        if (guard != null && !guard.holds(now, yaws)) {
            keys = keptKeys;
            yaws = keptYaws;
            follow(a);
            return false;
        }
        double score = cost(0, to);
        if (score < bestScore - 1.0e-6) {
            bestScore = score;
            bestKeys = keys.clone();
            bestYaws = yaws.clone();
        }
        return true;
    }

    private boolean allowed(int row, int set) {
        return !now[row].onGround || (keys[row] & FastMovement.JUMP) == 0 || (set & FastMovement.W) != 0 || (set & MOVES) == (keys[row] & MOVES);
    }

    private void put(int a, int t, int set, double yaw) {
        if (allowed(a + t, set)) {
            fit.keys[t] = fit.keys[t] & ~MOVES | set;
            fit.yaw[t] = yaw;
        }
    }

    private void guess(int a, int m, int row) {
        int n = m - a;
        for (int t = 0; t < n; t++) {
            fit.keys[t] = keys[a + t];
            fit.yaw[t] = yaws[a + t];
        }
        int way = random.nextInt(10);
        if (way == 0) {
            return;
        }
        if (way < 5) {
            int p = Math.max(0, Math.min(n - 1, row - a - random.nextInt(6)));
            int q = Math.min(n, p + 1 + random.nextInt(8));
            int set = SETS[random.nextInt(SETS.length)];
            boolean still = random.nextInt(3) == 0;
            for (int t = p; t < q; t++) {
                put(a, t, set, still ? fit.yaw[t] : fit.yaw[t] + EvenTurnsFit.side(fit.keys[t]) - EvenTurnsFit.side(set));
            }
            return;
        }
        if (way < 7) {
            chain(a, n);
            return;
        }
        double first = before(a);
        double turn = EvenTurnsFit.turn(first, yaws[Math.min(m, to - 1)]);
        if (random.nextInt(4) == 0) {
            turn -= Math.signum(turn) * 360.0;
        }
        double bend = way == 9 ? 60.0 * random.nextGaussian() : 0.0;
        double loss = 2.0 * random.nextDouble();
        for (int t = 0; t < n; t++) {
            double s = (t + 1.0) / (n + 1.0);
            double camera = first + s * turn + 4.0 * s * (1.0 - s) * bend;
            double heading = yaws[a + t] + EvenTurnsFit.side(keys[a + t]);
            boolean empty = (keys[a + t] & MOVES) == 0;
            int best = 0;
            double least = Double.POSITIVE_INFINITY;
            for (int k = 0; k < SETS.length; k++) {
                double off = SETS[k] == 0 ? 90.0 : empty ? 100.0 : Math.abs(EvenTurnsFit.turn(camera + EvenTurnsFit.side(SETS[k]), heading));
                double c = off + loss * LOSS[k] + (allowed(a + t, SETS[k]) ? 0.0 : 1.0e6);
                if (c < least) {
                    least = c;
                    best = k;
                }
            }
            double off = SETS[best] == 0 || empty ? 0.0 : EvenTurnsFit.turn(camera + EvenTurnsFit.side(SETS[best]), heading);
            put(a, t, SETS[best], camera + off * (way == 7 ? 0.0 : random.nextDouble()));
        }
    }

    private void chain(int a, int n) {
        double loss = 3.0 * random.nextDouble();
        double held = 2.0 + 10.0 * random.nextDouble();
        double[][] cost = new double[n][SETS.length];
        int[][] by = new int[n][SETS.length];
        double[][] camera = new double[n][SETS.length];
        for (int t = 0; t < n; t++) {
            double heading = yaws[a + t] + EvenTurnsFit.side(keys[a + t]);
            boolean empty = (keys[a + t] & MOVES) == 0;
            for (int k = 0; k < SETS.length; k++) {
                cost[t][k] = Double.POSITIVE_INFINITY;
                if (!allowed(a + t, SETS[k]) || empty && SETS[k] != 0) {
                    continue;
                }
                for (int j = 0; j < (t == 0 ? 1 : SETS.length); j++) {
                    double before = t == 0 ? before(a) : camera[t - 1][j];
                    double sofar = t == 0 ? 0.0 : cost[t - 1][j];
                    double yaw = SETS[k] == 0 ? before : heading - EvenTurnsFit.side(SETS[k]);
                    double c = sofar + EvenTurnsFit.price(EvenTurnsFit.turn(before, yaw)) + loss * LOSS[k] + (t > 0 && j != k ? held : 0.0);
                    if (c < cost[t][k]) {
                        cost[t][k] = c;
                        by[t][k] = j;
                        camera[t][k] = yaw;
                    }
                }
            }
        }
        int k = 0;
        double after = yaws[Math.min(a + n, to - 1)];
        double least = Double.POSITIVE_INFINITY;
        for (int j = 0; j < SETS.length; j++) {
            double c = cost[n - 1][j] + EvenTurnsFit.price(EvenTurnsFit.turn(camera[n - 1][j], after));
            if (c < least) {
                least = c;
                k = j;
            }
        }
        for (int t = n - 1; t >= 0 && least < Double.POSITIVE_INFINITY; t--) {
            put(a, t, SETS[k], camera[t][k]);
            k = by[t][k];
        }
    }
}
