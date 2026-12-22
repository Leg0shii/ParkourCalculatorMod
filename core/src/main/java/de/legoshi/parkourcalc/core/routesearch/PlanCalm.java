package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.TurnSmooth;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;

import java.util.Arrays;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

public final class PlanCalm {

    public static final class Config {
        public long nanos = 2_000_000_000L;
        public int threads = 1;
        public int runs = 24;
        public int rounds = 1500;
        public boolean trace;
        public BooleanSupplier cancelled = () -> false;
    }

    public static final class Result {
        public int[] keys;
        public float[] yaws;
        public boolean found;
        public double cost;
        public String note = "";
    }

    private static final int W = FastMovement.W;
    private static final int A = FastMovement.A;
    private static final int S = FastMovement.S;
    private static final int D = FastMovement.D;
    private static final int R = FastMovement.SPRINT;
    static final int[] SETS = {W | R, W | A | R, W | D | R, A, D, S, S | A, S | D, 0};
    private static final double[] SIDE = {0, -45, 45, -90, 90, 180, -135, 135, 0};
    static final double[] SET_COST = {0, 0, 0, 3, 3, 4, 4, 4, 3};
    static final double SWAP = 3.0;
    private static final double INPUT = 0.98F;
    private static final double SNEAK = 0.3;
    private static final double BOOST = 0.2;
    private static final double FAST = 1.3;
    private static final double MARGIN = 2.0e-5;
    private static final double SAFE = 3.0e-5;
    private static final double INERTIA = 0.005;
    private static final double GROUND_DRAG = 0.6F * 0.91F;
    private static final double AIR_DRAG = 0.91F;
    private static final double NONE = 1.0e18;
    private static final double SOFT = 1.0;
    private static final double KNEE = 25.0;
    private static final double STEEP = 0.1;
    private static final double PRICE = 10000.0;
    private static final double[] STIFFS = {1.0e4, 1.0e5, 1.0e6, 1.0e7, 1.0e8, 1.0e9, 1.0e10};
    private static final double[] QUICK = {1.0e5, 1.0e7};
    private static final double[] LAST = {1.0e7, 1.0e8, 1.0e9, 1.0e10};

    private final FastWorld world;
    private final FastWorld[] worlds;
    private final FastPlayer origin;
    private final WaveSearch.Goal goal;
    private final double[] goalRect;
    private final double goalHeight;
    private final Config config;
    private final long end;
    private final StringBuilder note = new StringBuilder();

    private FastPlayer[] trace;
    private int[] routeKeys;
    private float[] routeYaws;
    private int to;
    private WindowTail tail;
    private WindowRollout rollout;
    private WindowRows rows;
    private WindowDescent descent;
    private WindowPlan plan;
    private int n;
    private Result best = new Result();
    private Result landed;
    private int landings;

    private boolean[] jumps;
    private boolean[] sneaks;
    private boolean[] ground;
    private boolean[] blocked;
    private boolean sprintsAtStart;
    private double[] drag;
    private double[] biasX;
    private double[] biasZ;
    private int count;
    private double[] bound;
    private int[] tick;
    private double[] normalX;
    private double[] normalZ;
    private boolean[] ofMotion;

    private PlanCalm(FastWorld world, FastWorld[] worlds, FastPlayer origin, WaveSearch.Goal goal, double[] goalRect,
                     double goalHeight, Config config) {
        this.world = world;
        this.worlds = worlds;
        this.origin = origin;
        this.goal = goal;
        this.goalRect = goalRect;
        this.goalHeight = goalHeight;
        this.config = config;
        this.end = System.nanoTime() + config.nanos;
    }

    public static Result solve(FastWorld world, FastWorld[] worlds, FastPlayer origin, int[] keys, float[] yaws, WaveSearch.Goal goal,
                               double[] goalRect, double goalHeight, Config config) {
        PlanCalm[] crew = new PlanCalm[Math.max(1, config.threads)];
        Thread[] threads = new Thread[crew.length];
        AtomicInteger seeds = new AtomicInteger();
        for (int i = 0; i < crew.length; i++) {
            PlanCalm calm = new PlanCalm(world, worlds, origin, goal, goalRect, goalHeight, config);
            crew[i] = calm;
            if (i > 0) {
                threads[i] = new Thread(() -> calm.run(keys, yaws, seeds), "pkc-route-calm-" + i);
                threads[i].setDaemon(true);
                threads[i].start();
            }
        }
        crew[0].run(keys, yaws, seeds);
        boolean interrupted = false;
        for (int i = 1; i < crew.length; i++) {
            while (threads[i].isAlive()) {
                try {
                    threads[i].join();
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        Result best = crew[0].best;
        int landings = 0;
        for (PlanCalm calm : crew) {
            landings += calm.landings;
            if (calm.best.found && (!best.found || calm.best.cost < best.cost)) {
                best = calm.best;
            }
        }
        best.note = crew[0].note + String.format(Locale.ROOT, ", %d of %d seeds land", landings, Math.min(seeds.get(), config.runs));
        return best;
    }

    private boolean spent() {
        return System.nanoTime() > end || config.cancelled.getAsBoolean();
    }

    private FastWorld worldAt(int tick) {
        return worlds == null ? world : worlds[Math.min(tick, worlds.length - 1)];
    }

    private void run(int[] keys, float[] yaws, AtomicInteger seeds) {
        best.keys = keys;
        best.yaws = yaws;
        routeKeys = keys;
        routeYaws = yaws;
        trace = play(keys, yaws);
        to = keys.length;
        for (int i = 1; i < trace.length; i++) {
            if (WindowScene.holds(trace[i])) {
                to = i;
                break;
            }
        }
        if (!prepare()) {
            return;
        }
        measure();
        restore();
        best.cost = NONE;
        for (int seed = seeds.getAndIncrement(); seed < config.runs && !spent(); seed = seeds.getAndIncrement()) {
            anneal(new Random(31L * seed + 5L), seed);
        }
    }

    private FastPlayer[] play(int[] keys, float[] yaws) {
        Movement189 movement = new Movement189(world);
        FastPlayer p = origin.copy();
        FastPlayer[] out = new FastPlayer[keys.length + 1];
        out[0] = p.copy();
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.world(worldAt(i));
            movement.tick(p, keys[i]);
            out[i + 1] = p.copy();
        }
        return out;
    }

    private boolean prepare() {
        final int[] keys = Arrays.copyOf(routeKeys, to);
        tail = to == routeKeys.length ? null : new WindowTail(world, worlds, trace[to], Arrays.copyOfRange(routeKeys, to, routeKeys.length),
                Arrays.copyOfRange(routeYaws, to, routeYaws.length), goal, goalRect, goalHeight, config.cancelled);
        WindowRows.Target target = tail == null ? new WindowRows.Target(goalRect) : tail.target(to);
        if (target == null) {
            note.append("rigid tail");
            return false;
        }
        FastPlayer[] head = Arrays.copyOf(trace, to + 1);
        WindowScene scene = new WindowScene(this::worldAt, head);
        plan = scene.read(head, keys);
        note.append(plan.text()).append(plan.covered() ? "" : " uncovered" + plan.gap).append(" to ").append(to);
        if (!plan.covered()) {
            return false;
        }
        rollout = new WindowRollout(origin, scene);
        rows = new WindowRows(scene, rollout, target);
        rows.flightWalls = true;
        rows.margin = plan.hasLadder() ? 0.0 : MARGIN;
        descent = new WindowDescent(rollout, rows, new WindowDescent.Replay() {
            @Override
            public boolean lands(WindowRollout r) {
                return replay(r);
            }

            @Override
            public boolean gained() {
                return true;
            }
        }, this::spent);
        descent.climbing = plan.hasLadder();
        descent.longest = to;
        plan.maxTicks = to;
        if (plan.contact(plan.size() - 1).endsAtGrab) {
            rows.grabs.add(to);
        }
        double[] headings = new double[WindowRollout.MAX_TICKS];
        rollout.held = new int[WindowRollout.MAX_TICKS];
        for (int i = 0; i < headings.length; i++) {
            int k = Math.min(i, to - 1);
            rollout.held[i] = keys[k] & (W | A | S | D | R);
            headings[i] = routeYaws[k] - ((keys[k] & A) != 0 ? 45.0 : 0.0);
        }
        if (!rollout.play(plan, headings) || rollout.length != to) {
            note.append(" plan replay ").append(rollout.length);
            return false;
        }
        n = to;
        rows.collect(plan);
        note.append(String.format(Locale.ROOT, " base miss %.6f", rows.worst()));
        return true;
    }

    private boolean replay(WindowRollout r) {
        Movement189 movement = new Movement189(world);
        FastPlayer p = origin.copy();
        for (int i = 0; i < r.length; i++) {
            p.yaw = r.yaws[i];
            movement.world(worldAt(i));
            movement.tick(p, r.keys[i]);
            if (tail == null && goal.reached(p)) {
                if (i + 1 != routeKeys.length) {
                    return false;
                }
                landed = new Result();
                landed.keys = Arrays.copyOf(r.keys, i + 1);
                landed.yaws = Arrays.copyOf(r.yaws, i + 1);
                return true;
            }
        }
        if (tail == null || !tail.finish(p, r.length) || r.length + tail.landedKeys.length > routeKeys.length) {
            return false;
        }
        landed = new Result();
        landed.keys = Arrays.copyOf(r.keys, r.length + tail.landedKeys.length);
        landed.yaws = Arrays.copyOf(r.yaws, landed.keys.length);
        System.arraycopy(tail.landedKeys, 0, landed.keys, r.length, tail.landedKeys.length);
        System.arraycopy(tail.landedYaws, 0, landed.yaws, r.length, tail.landedYaws.length);
        return true;
    }

    private void measure() {
        jumps = new boolean[n];
        sneaks = new boolean[n];
        ground = new boolean[n];
        blocked = new boolean[n];
        sprintsAtStart = rollout.states[0].jumpMovementFactor > 0.021F;
        rollout.linearise(rows.gates);
        drag = new double[n];
        biasX = new double[n + 1];
        biasZ = new double[n + 1];
        for (int t = 0; t < n; t++) {
            FastPlayer a = rollout.states[t];
            int k = rollout.keys[t];
            ground[t] = a.onGround;
            jumps[t] = a.onGround && (k & FastMovement.JUMP) != 0;
            sneaks[t] = (k & FastMovement.SNEAK) != 0;
            blocked[t] = a.collidedHorizontally;
            drag[t] = a.onGround ? GROUND_DRAG : AIR_DRAG;
        }
    }

    private boolean sprintsAfter(int t, int set) {
        return (SETS[set] & W) != 0 && !sneaks[t] && !blocked[t];
    }

    private void thrust(int t, double yaw, int set, boolean sprintBefore, double[] out) {
        double rad = Math.toRadians(yaw + SIDE[set]);
        boolean fast = ground[t] ? sprintsAfter(t, set) : sprintBefore;
        double size = set == 8 ? 0.0 : (ground[t] ? 0.1 : 0.02) * (fast ? FAST : 1.0) * length(set, sneaks[t]);
        out[0] = -Math.sin(rad) * size;
        out[1] = Math.cos(rad) * size;
        if (jumps[t] && sprintsAfter(t, set)) {
            double own = Math.toRadians(yaw);
            out[0] -= Math.sin(own) * BOOST;
            out[1] += Math.cos(own) * BOOST;
        }
    }

    private static double length(int set, boolean sneaks) {
        boolean two = Math.abs(SIDE[set]) == 45 || Math.abs(SIDE[set]) == 135;
        double one = INPUT * (sneaks ? SNEAK : 1.0);
        return two ? Math.min(1.0, one * Math.sqrt(2.0)) : one;
    }

    private double cost(Result r) {
        double before = origin.yaw;
        double out = 0.0;
        for (int t = 0; t < r.yaws.length; t++) {
            double d = Math.abs(wrap(r.yaws[t] - before));
            out += turnCost(d);
            before = r.yaws[t];
        }
        return out;
    }

    static double turnCost(double d) {
        double over = Math.max(0.0, d - KNEE);
        return d + STEEP * over * over;
    }

    static double wrap(double v) {
        return v - 360.0 * Math.floor((v + 180.0) / 360.0);
    }

    private void forward(double[] x, double[] z, double[] px, double[] pz, boolean[] keepX, boolean[] keepZ) {
        double vx = rollout.states[0].motionX;
        double vz = rollout.states[0].motionZ;
        px[0] = rollout.states[0].posX;
        pz[0] = rollout.states[0].posZ;
        double rawX = px[0];
        double rawZ = pz[0];
        for (int t = 0; t < n; t++) {
            keepX[t] = Math.abs(vx) >= INERTIA;
            keepZ[t] = Math.abs(vz) >= INERTIA;
            double dx = (keepX[t] ? vx : 0.0) + x[t];
            double dz = (keepZ[t] ? vz : 0.0) + z[t];
            rawX += dx;
            rawZ += dz;
            px[t + 1] = rawX + biasX[t + 1];
            pz[t + 1] = rawZ + biasZ[t + 1];
            vx = drag[t] * dx;
            vz = drag[t] * dz;
        }
    }

    private double[] violations(double[] px, double[] pz) {
        double[] out = new double[count];
        for (int k = 0; k < count; k++) {
            int t = tick[k];
            out[k] = bound[k] + normalX[k] * px[t] + normalZ[k] * pz[t];
            if (ofMotion[k]) {
                out[k] -= normalX[k] * px[t - 1] + normalZ[k] * pz[t - 1];
            }
        }
        return out;
    }

    private static double missed(double[] values) {
        double sum = 0.0;
        for (double v : values) {
            sum += v > 0.0 ? v * v : 0.0;
        }
        return Math.sqrt(sum);
    }

    private void freeze(double[] px, double[] pz) {
        for (int t = 0; t <= n; t++) {
            rollout.states[t].posX = px[t];
            rollout.states[t].posZ = pz[t];
        }
        rows.collect(plan);
        count = rows.count;
        bound = new double[count];
        tick = Arrays.copyOf(rows.tick, count);
        normalX = Arrays.copyOf(rows.normalX, count);
        normalZ = Arrays.copyOf(rows.normalZ, count);
        ofMotion = Arrays.copyOf(rows.ofMotion, count);
        double[] now = violations(px, pz);
        for (int k = 0; k < count; k++) {
            bound[k] = rows.value[k] - now[k] + SAFE;
        }
    }

    private final class Draft {
        double[] yaw = new double[n];
        int[] set = new int[n];
        double miss;
        double turns;
        double keys;
        double total;

        Draft copy() {
            Draft out = new Draft();
            out.yaw = yaw.clone();
            out.set = set.clone();
            out.miss = miss;
            out.turns = turns;
            out.keys = keys;
            out.total = total;
            return out;
        }
    }

    private double softCost(double d) {
        double a = Math.sqrt(d * d + SOFT * SOFT) - SOFT;
        double over = Math.max(0.0, Math.abs(d) - KNEE);
        return a + STEEP * over * over;
    }

    private double softPull(double d) {
        double over = Math.max(0.0, Math.abs(d) - KNEE);
        return 1.0 / Math.sqrt(d * d + SOFT * SOFT) + (over > 0.0 ? 2.0 * STEEP * over / Math.abs(d) : 0.0);
    }

    private void thrusts(Draft at, double[] x, double[] z) {
        double[] v = new double[2];
        boolean fast = sprintsAtStart;
        for (int t = 0; t < n; t++) {
            thrust(t, at.yaw[t], at.set[t], fast, v);
            x[t] = v[0];
            z[t] = v[1];
            fast = sprintsAfter(t, at.set[t]);
        }
    }

    private void judge(Draft at) {
        double[] x = new double[n];
        double[] z = new double[n];
        double[] px = new double[n + 1];
        double[] pz = new double[n + 1];
        boolean[] keep = new boolean[n];
        thrusts(at, x, z);
        forward(x, z, px, pz, keep, new boolean[n]);
        at.miss = missed(violations(px, pz));
        at.turns = 0.0;
        at.keys = 0.0;
        double before = origin.yaw;
        for (int t = 0; t < n; t++) {
            at.turns += softCost(wrap(at.yaw[t] - before));
            before = at.yaw[t];
            at.keys += SET_COST[at.set[t]] + (t > 0 && at.set[t] != at.set[t - 1] ? SWAP : 0.0);
        }
        at.total = at.turns + at.keys;
    }

    private void refine(Draft at, double[] stiffs, int steps) {
        double[] x = new double[n];
        double[] z = new double[n];
        double[] nx = new double[n];
        double[] nz = new double[n];
        double[] px = new double[n + 1];
        double[] pz = new double[n + 1];
        double[] qx = new double[n + 1];
        double[] qz = new double[n + 1];
        boolean[] keepX = new boolean[n];
        boolean[] keepZ = new boolean[n];
        boolean[] heldX = new boolean[n];
        boolean[] heldZ = new boolean[n];
        double[][] gainX = new double[n + 1][n];
        double[][] gainZ = new double[n + 1][n];
        double rad = Math.PI / 180.0;
        double damping = 1.0e-3;
        double[] line = new double[n];
        for (double stiff : stiffs) {
            thrusts(at, x, z);
            forward(x, z, px, pz, keepX, keepZ);
            double[] values = violations(px, pz);
            double cost = refineCost(at.yaw, values, stiff);
            for (int step = 0; step < steps; step++) {
                gains(gainX, keepX);
                gains(gainZ, keepZ);
                double[][] h = new double[n][n];
                double[] g = new double[n];
                double before = origin.yaw;
                for (int t = 0; t < n; t++) {
                    double d = wrap(at.yaw[t] - before);
                    before = at.yaw[t];
                    double w = softPull(d);
                    h[t][t] += w;
                    g[t] -= w * d;
                    if (t > 0) {
                        h[t - 1][t - 1] += w;
                        h[t][t - 1] -= w;
                        g[t - 1] += w * d;
                    }
                }
                for (int k = 0; k < count; k++) {
                    double v = values[k];
                    if (v <= 0.0) {
                        continue;
                    }
                    int t = tick[k];
                    double pull = 2.0 * stiff * v;
                    for (int j = 0; j < t; j++) {
                        double ax = normalX[k] * (gainX[t][j] - (ofMotion[k] ? gainX[t - 1][j] : 0.0));
                        double az = normalZ[k] * (gainZ[t][j] - (ofMotion[k] ? gainZ[t - 1][j] : 0.0));
                        line[j] = rad * (az * x[j] - ax * z[j]);
                        h[j][j] += Math.max(0.0, -pull * rad * rad * (ax * x[j] + az * z[j]));
                        g[j] -= pull * line[j];
                    }
                    for (int j = 0; j < t; j++) {
                        double u = 2.0 * stiff * line[j];
                        for (int i = 0; i <= j; i++) {
                            h[j][i] += u * line[i];
                        }
                    }
                }
                boolean gained = false;
                double drop = 0.0;
                for (int tries = 0; tries < 5 && !gained; tries++) {
                    double[] move = descent.math.cholesky(h, g, damping);
                    double most = 0.0;
                    for (double m : move) {
                        most = Math.max(most, Math.abs(m));
                    }
                    double scale = most > 40.0 ? 40.0 / most : 1.0;
                    Draft next = new Draft();
                    next.set = at.set;
                    for (int t = 0; t < n; t++) {
                        next.yaw[t] = at.yaw[t] + scale * move[t];
                    }
                    thrusts(next, nx, nz);
                    forward(nx, nz, qx, qz, heldX, heldZ);
                    double[] after = violations(qx, qz);
                    double now = refineCost(next.yaw, after, stiff);
                    if (now < cost - 1.0e-9) {
                        drop = cost - now;
                        cost = now;
                        at.yaw = next.yaw;
                        values = after;
                        System.arraycopy(nx, 0, x, 0, n);
                        System.arraycopy(nz, 0, z, 0, n);
                        System.arraycopy(heldX, 0, keepX, 0, n);
                        System.arraycopy(heldZ, 0, keepZ, 0, n);
                        damping = Math.max(1.0e-6, damping * 0.2);
                        gained = true;
                    } else {
                        damping = Math.max(1.0e-3, damping) * 10.0;
                    }
                }
                if (!gained || drop < 1.0e-3 * cost) {
                    break;
                }
            }
        }
        judge(at);
    }

    private void gains(double[][] out, boolean[] keep) {
        for (int j = 0; j < n; j++) {
            double p = 0.0;
            double v = 1.0;
            for (int t = 0; t <= j; t++) {
                out[t][j] = 0.0;
            }
            for (int t = j; t < n; t++) {
                double d = t == j ? 1.0 : keep[t] ? v : 0.0;
                p += d;
                v = drag[t] * d;
                out[t + 1][j] = p;
            }
        }
    }

    private double refineCost(double[] yaw, double[] values, double stiff) {
        double sum = 0.0;
        double before = origin.yaw;
        for (int t = 0; t < n; t++) {
            sum += softCost(wrap(yaw[t] - before));
            before = yaw[t];
        }
        for (double v : values) {
            sum += v > 0.0 ? stiff * v * v : 0.0;
        }
        return sum;
    }

    private Draft first() {
        Draft out = new Draft();
        for (int t = 0; t < n; t++) {
            int k = routeKeys[t] & (W | A | S | D);
            for (int i = 0; i < SETS.length; i++) {
                if ((SETS[i] & (W | A | S | D)) == k) {
                    out.set[t] = i;
                }
            }
            out.yaw[t] = routeYaws[t];
        }
        judge(out);
        return out;
    }

    private static double worth(Draft at) {
        return at.total + PRICE * Math.min(1.0, at.miss);
    }

    private void anneal(Random random, int seed) {
        Arrays.fill(biasX, 0.0);
        Arrays.fill(biasZ, 0.0);
        Draft now = first();
        refine(now, STIFFS, 20);
        Draft least = now.copy();
        int rounds = config.rounds;
        for (int round = 0; round < rounds && !spent(); round++) {
            double heat = 25.0 * Math.pow(0.02, (double) round / rounds);
            Draft next = now.copy();
            int moves = 1 + random.nextInt(2);
            for (int m = 0; m < moves; m++) {
                int from = random.nextInt(n);
                int until = Math.min(n, from + 1 + (int) (random.nextDouble() * random.nextDouble() * n));
                int set = random.nextInt(4) > 0 ? random.nextInt(3) : random.nextInt(SETS.length);
                double push = random.nextInt(3) == 0 ? random.nextGaussian() * 30.0 : 0.0;
                for (int t = from; t < until; t++) {
                    next.yaw[t] += SIDE[next.set[t]] - SIDE[set] + push;
                    next.set[t] = set;
                }
            }
            if (round % 50 == 49 && now.miss < 1.0e-3) {
                refreeze(now);
            }
            refine(next, QUICK, 12);
            double gain = worth(now) - worth(next);
            if (gain >= 0.0 || random.nextDouble() < Math.exp(gain / heat)) {
                now = next;
                if (worth(now) < worth(least)) {
                    least = now.copy();
                }
            }
        }
        boolean lands = false;
        landed = null;
        for (int turn = 0; turn < 6; turn++) {
            refine(least, LAST, 30);
            double off = settleBias(least);
            if (off < 1.0e-3) {
                landed = null;
                if (replay(rollout)) {
                    lands = true;
                    break;
                }
            }
        }
        if (lands) {
            restore();
        } else {
            lands = settle(least);
        }
        if (!lands || landed == null) {
            return;
        }
        landings++;
        if (tail != null) {
            new PlanCalmTail(world, worlds, goal, this::spent).calm(origin, landed.keys, landed.yaws, to);
        }
        landed.cost = cost(landed);
        if (config.trace) {
            System.out.printf(Locale.ROOT, "seed %d cost %.0f watch %.1f after %.2f s%n", seed, landed.cost, TurnSmooth.watch(origin.yaw, landed.yaws),
                    (System.nanoTime() - end + config.nanos) / 1e9);
        }
        if (landed.cost < best.cost) {
            best = landed;
            best.found = true;
        }
    }

    private boolean settle(Draft at) {
        double[] headings = new double[WindowRollout.MAX_TICKS];
        for (int i = 0; i < headings.length; i++) {
            int t = Math.min(i, n - 1);
            rollout.held[i] = SETS[at.set[t]];
            headings[i] = at.yaw[t] - ((SETS[at.set[t]] & A) != 0 ? 45.0 : 0.0);
        }
        descent.worst = 9.0;
        boolean lands = descent.solve(plan, headings, 40);
        restore();
        return lands;
    }

    private void refreeze(Draft at) {
        double[] x = new double[n];
        double[] z = new double[n];
        double[] px = new double[n + 1];
        double[] pz = new double[n + 1];
        thrusts(at, x, z);
        forward(x, z, px, pz, new boolean[n], new boolean[n]);
        freeze(px, pz);
        judge(at);
    }

    private double settleBias(Draft at) {
        double[] x = new double[n];
        double[] z = new double[n];
        double[] px = new double[n + 1];
        double[] pz = new double[n + 1];
        thrusts(at, x, z);
        forward(x, z, px, pz, new boolean[n], new boolean[n]);
        if (!hold(at)) {
            return NONE;
        }
        double off = 0.0;
        for (int t = 1; t <= n; t++) {
            FastPlayer p = rollout.states[t];
            if (p.collidedHorizontally) {
                break;
            }
            double dx = p.posX - px[t];
            double dz = p.posZ - pz[t];
            off = Math.max(off, Math.max(Math.abs(dx), Math.abs(dz)));
            biasX[t] += dx;
            biasZ[t] += dz;
        }
        return off;
    }

    private boolean hold(Draft at) {
        double[] headings = new double[WindowRollout.MAX_TICKS];
        for (int i = 0; i < headings.length; i++) {
            int t = Math.min(i, n - 1);
            rollout.held[i] = SETS[at.set[t]];
            headings[i] = at.yaw[t] - ((SETS[at.set[t]] & A) != 0 ? 45.0 : 0.0);
        }
        return rollout.play(plan, headings) && rollout.length == n;
    }

    private void restore() {
        double[] headings = new double[WindowRollout.MAX_TICKS];
        for (int i = 0; i < headings.length; i++) {
            int k = Math.min(i, to - 1);
            rollout.held[i] = routeKeys[k] & (W | A | S | D | R);
            headings[i] = routeYaws[k] - ((routeKeys[k] & A) != 0 ? 45.0 : 0.0);
        }
        rollout.ignoreInertia = false;
        rollout.play(plan, headings);
        double[] px = new double[n + 1];
        double[] pz = new double[n + 1];
        for (int t = 0; t <= n; t++) {
            px[t] = rollout.states[t].posX;
            pz[t] = rollout.states[t].posZ;
        }
        freeze(px, pz);
    }
}
