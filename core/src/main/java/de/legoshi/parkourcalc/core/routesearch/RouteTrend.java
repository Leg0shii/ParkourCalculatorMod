package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.solver.BandQp;
import de.legoshi.parkourcalc.core.anglesolver.solver.ForwardPath;
import de.legoshi.parkourcalc.core.anglesolver.solver.HeadingBand;
import de.legoshi.parkourcalc.core.anglesolver.solver.ShapeSmooth.Norm;
import de.legoshi.parkourcalc.core.anglesolver.solver.ShapeSmooth.Weights;
import de.legoshi.parkourcalc.core.anglesolver.solver.WatchScore;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

public final class RouteTrend {

    static final double FLICK = 60.0;

    static final double DRIFT = Double.parseDouble(System.getProperty("pkc.route.drift", "0.1"));
    private static final double JERK_PER_POINT = 90.0;
    private static final double FLICK_PER_POINT = 3.0;
    private static final Weights ENERGY = new Weights(Norm.L2, 0.0, 1.0, 1.0, 0.0);
    private static final Weights EASE = new Weights(Norm.L1, 0.0, 1.0, 1.0, 0.0);
    private static final Weights EASE_LOOK = new Weights(Norm.L1, 0.2, 1.0, 1.0, 1.0);
    private static final Weights SPARSE_LOOK = new Weights(Norm.LOG, 0.2, 1.0, 1.0, 1.0);
    private static final Weights[][] CHAINS = {
            {ENERGY, EASE_LOOK}, {ENERGY, EASE}, {ENERGY, SPARSE_LOOK, EASE_LOOK}, {EASE_LOOK}};
    private static final double TURNED_PER_POINT = 900.0;
    private static final double EPS = 0.5;
    private static final double LOOK_SCALE = 100.0;
    private static final double STEEP = 40.0;
    private static final double AGAINST = 20.0;
    private static final boolean POINT = Boolean.parseBoolean(System.getProperty("pkc.route.trendPoint", "true"));
    private static final double OFF = Double.parseDouble(System.getProperty("pkc.route.trendOff", "2"));
    private static final double TASTE = Double.parseDouble(System.getProperty("pkc.route.trendTaste", "30"));
    private static final double TRAVEL = Double.parseDouble(System.getProperty("pkc.route.trendTravel", "0.7"));
    private static final double REVERSE = Double.parseDouble(System.getProperty("pkc.route.trendReverse", "2.5"));
    private static final double CAP = 1.0e7;
    private static final double NEAR = 0.4;
    private static final double LINE_SHRINK = 0.4;
    private static final int LINE_STEPS = 5;
    private static final int TRIES = 5;
    private static final int STEPS = 40;
    private static final double CLOSE = 1.0e-3;
    private static final double SAME = 1.0e-3;
    private static final int MOST = Integer.getInteger("pkc.route.trendWays", 18);
    private static final double SETTLED = 1.0e-7;
    private static final int LAND_TURNS = 10;
    private static final int MERGES = Integer.getInteger("pkc.route.trendMerges", 3);
    private static final double MERGE_WORTH = 6.0;
    private static final double GAIN = 1.0e-4;
    private static final double HEAT = Double.parseDouble(System.getProperty("pkc.route.trendHeat", "0.5"));
    private static final int IDLE = Integer.getInteger("pkc.route.trendIdle", 40);
    private static final double[] SLACK = {-16.0, -8.0, 0.0, 8.0, 16.0};
    private static final double FREE_STEP = 15.0;
    private static final double[][] STENCILS = {{1.0, -1.0}, {1.0, -2.0, 1.0}, {1.0, -3.0, 3.0, -1.0}};
    private static final double NONE = Double.MAX_VALUE;

    static final class Result {
        int[] keys;
        float[] yaws;
        double score = NONE;
        private int[] set;
        private double[] yaw;
    }

    private static final class Start {
        final Result given;
        final FastPlayer[] trace;
        final AtomicReference<Result> lead;

        Start(Result given, FastPlayer[] trace) {
            this.given = given;
            this.trace = trace;
            lead = new AtomicReference<Result>(given);
        }
    }

    private final FastWorld world;
    private final FastWorld[] worlds;
    private final FastPlayer origin;
    private final WaveSearch.Goal goal;
    private final double[] rect;
    private final BooleanSupplier cancelled;
    private final AtomicInteger tried = new AtomicInteger();
    private final AtomicInteger close = new AtomicInteger();
    private final AtomicInteger landed = new AtomicInteger();
    private final List<Start> starts = new ArrayList<Start>();
    private volatile String note = "";
    private long until;
    private long whole;

    RouteTrend(FastWorld world, FastWorld[] worlds, FastPlayer origin, WaveSearch.Goal goal, double[] rect,
               BooleanSupplier cancelled) {
        this.world = world;
        this.worlds = worlds;
        this.origin = origin;
        this.goal = goal;
        this.rect = rect;
        this.cancelled = cancelled;
    }

    String note() {
        return note;
    }

    void start(int[] keys, float[] yaws) {
        for (Start start : starts) {
            if (Arrays.equals(start.given.keys, keys) && Arrays.equals(start.given.yaws, yaws)) {
                return;
            }
        }
        FastPlayer[] trace = play(keys, yaws);
        if (trace[keys.length] == null || !goal.reached(trace[keys.length])) {
            return;
        }
        Result given = new Result();
        given.keys = keys;
        given.yaws = yaws;
        given.score = score(origin.yaw, yaws, trace);
        starts.add(new Start(given, trace));
    }

    Result smooth(long nanos, int threads) {
        until = System.nanoTime() + nanos;
        whole = nanos;
        if (starts.isEmpty()) {
            note = "no route lands";
            return null;
        }
        AtomicInteger seeds = new AtomicInteger();
        List<Thread> helpers = new ArrayList<Thread>();
        for (int i = 1; i < threads; i++) {
            Thread helper = new Thread(() -> work(seeds), "route-trend-" + i);
            helper.setDaemon(true);
            helper.start();
            helpers.add(helper);
        }
        boolean interrupted = false;
        try {
            work(seeds);
        } finally {
            for (Thread helper : helpers) {
                while (helper.isAlive()) {
                    try {
                        helper.join();
                    } catch (InterruptedException e) {
                        interrupted = true;
                    }
                }
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        Result out = null;
        StringBuilder told = new StringBuilder(note);
        for (Start start : starts) {
            Result best = start.lead.get();
            told.append(String.format(Locale.ROOT, "score %.2f to %.2f, ", start.given.score, best.score));
            out = out == null || best.score < out.score ? best : out;
        }
        note = told.append(String.format(Locale.ROOT, "tries %d, close %d, landed %d", tried.get(), close.get(), landed.get())).toString();
        return out;
    }

    private boolean spent() {
        return System.nanoTime() >= until || cancelled.getAsBoolean();
    }

    private void work(AtomicInteger seeds) {
        List<Worker> workers = new ArrayList<Worker>();
        for (Start start : starts) {
            PlanCalmModel model = new PlanCalmModel(world, worlds, start.trace, start.given.keys, start.given.yaws, rect);
            if (model.gap.isEmpty()) {
                workers.add(new Worker(model, start));
            } else {
                note = "not covered: " + model.gap + ", ";
            }
        }
        while (!workers.isEmpty() && !spent()) {
            int seed = seeds.getAndIncrement();
            workers.get(seed % workers.size()).run(seed / workers.size());
        }
    }

    static double worth(FastWorld world, FastWorld[] worlds, FastPlayer origin, int[] keys, float[] yaws) {
        RouteTrend trend = new RouteTrend(world, worlds, origin, null, null, null);
        return score(origin.yaw, yaws, trend.play(keys, yaws));
    }

    private FastPlayer[] play(int[] keys, float[] yaws) {
        Movement189 movement = Movement189.on(world);
        FastPlayer p = origin.copy();
        FastPlayer[] out = new FastPlayer[keys.length + 1];
        out[0] = p.copy();
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.world(worlds == null ? world : worlds[Math.min(i, worlds.length - 1)]);
            movement.tick(p, keys[i]);
            out[i + 1] = p.copy();
            if (goal != null && i + 1 < keys.length && goal.reached(p)) {
                return out;
            }
        }
        return out;
    }

    static double score(float from, float[] yaws, FastPlayer[] played) {
        double[] wrapped = new double[yaws.length];
        double[][] place = new double[2][yaws.length + 1];
        for (int t = 0; t <= yaws.length; t++) {
            if (t < yaws.length) {
                wrapped[t] = PlanCalm.wrap(yaws[t]);
            }
            place[0][t] = played[t].posX;
            place[1][t] = played[t].posZ;
        }
        return score(from, wrapped, place);
    }

    static double score(double from, double[] yaw, double[][] place) {
        double[] turns = new double[yaw.length];
        double before = from;
        for (int t = 0; t < yaw.length; t++) {
            turns[t] = PlanCalm.wrap(yaw[t] - before);
            before = yaw[t];
        }
        double[] seen = EvenTurn.seen(turns);
        double[] facing = new double[yaw.length];
        before = from;
        for (int t = 0; t < yaw.length; t++) {
            before += seen[t];
            facing[t] = before;
        }
        WatchScore watch = WatchScore.of(from, facing, path(place));
        double out = watch.cost;
        for (int t = 0; t < yaw.length; t++) {
            out += Math.max(0.0, Math.abs(turns[t]) - FLICK) / FLICK_PER_POINT;
            out += Math.abs(turns[t]) / TURNED_PER_POINT;
            out += t == 0 ? 0.0 : Math.abs(turns[t] - turns[t - 1]) / JERK_PER_POINT;
        }
        return out + WatchScore.W_WOBBLE * Math.max(0, EvenTurn.stutters(seen) - watch.wobbles);
    }

    static ForwardPath path(double[][] place) {
        double[] none = new double[place[0].length];
        double[][] walked = new double[2][place[0].length];
        walked[0][0] = place[0][0];
        walked[1][0] = place[1][0];
        for (int t = 1; t < place[0].length; t++) {
            double x = place[0][t] - place[0][t - 1];
            double z = place[1][t] - place[1][t - 1];
            boolean goes = Math.hypot(x, z) >= DRIFT;
            walked[0][t] = walked[0][t - 1] + (goes ? x : 0.0);
            walked[1][t] = walked[1][t - 1] + (goes ? z : 0.0);
        }
        return new ForwardPath(walked[0], none, walked[1], none, none, none);
    }

    private static double psi(double v, Norm norm) {
        double a = Math.abs(v);
        return norm == Norm.L2 ? 0.5 * a * a : norm == Norm.L1 ? a - EPS * Math.log1p(a / EPS) : Math.log1p(a / EPS) + EPS / (a + EPS) - 1.0;
    }

    private static double bend(double v, Norm norm) {
        double a = Math.abs(v) + EPS;
        return norm == Norm.L2 ? 1.0 : norm == Norm.L1 ? 1.0 / a : 1.0 / (a * a);
    }

    private final class Worker {
        final PlanCalmModel model;
        final Result given;
        final AtomicReference<Result> lead;
        final int n;
        final double[][] start;
        final double[] v = new double[2];
        double[] yaw;
        int[] set;
        PlanCalmModel.Path path;
        PlanCalmModel.Path next;
        Result now;
        double[][] place;
        int[] way;
        int idle;
        double dared = NONE;

        Worker(PlanCalmModel model, Start from) {
            this.model = model;
            n = model.n;
            start = new double[2][n + 1];
            for (int t = 0; t <= n; t++) {
                start[0][t] = from.trace[t].posX;
                start[1][t] = from.trace[t].posZ;
            }
            lead = from.lead;
            Result own = new Result();
            own.keys = from.given.keys;
            own.score = from.given.score;
            own.set = new int[n];
            own.yaw = unwrapped(from.given.yaws);
            for (int t = 0; t < n; t++) {
                own.set[t] = PlanCalmModel.setOf(own.keys[t]);
            }
            given = own;
            way = new int[n];
            path = model.new Path();
            next = model.new Path();
        }

        void run(int seed) {
            Random random = new Random(97L * seed + 13L);
            Result known = lead.get();
            if (now == null || idle > IDLE) {
                now = known.set == null || random.nextInt(3) == 0 ? given : known;
                place = start;
                idle = 0;
                dared = NONE;
            }
            Result from = seed < CHAINS.length ? given : now;
            double[][] around = from == now && random.nextBoolean() ? place : start;
            yaw = from.yaw.clone();
            set = from.set.clone();
            model.forget();
            model.freeze(around);
            model.run(yaw, set, path);
            if (seed >= CHAINS.length) {
                rekey(random);
            }
            tried.incrementAndGet();
            way = new int[n];
            Weights[] chain = CHAINS[seed < CHAINS.length ? seed : random.nextInt(CHAINS.length)];
            for (Weights w : chain) {
                solve(w, STEPS);
            }
            idle++;
            if (path.missed >= CLOSE) {
                return;
            }
            close.incrementAndGet();
            double score = score(origin.yaw, yaw, path.place);
            for (int round = 0; round < MERGES && score < now.score + MERGE_WORTH; round++) {
                double[] was = yaw;
                int[] ways = way;
                if (!merge(random)) {
                    break;
                }
                solve(chain[chain.length - 1], STEPS);
                double merged = path.missed < CLOSE ? score(origin.yaw, yaw, path.place) : NONE;
                if (merged >= score) {
                    yaw = was;
                    way = ways;
                    model.run(yaw, set, path);
                    continue;
                }
                score = merged;
            }
            double heat = HEAT * Math.max(0.0, (until - System.nanoTime()) / (double) whole);
            if (score < now.score - heat * Math.log(1.0 - random.nextDouble())) {
                idle = score < now.score - SAME ? 0 : idle;
                now = new Result();
                now.score = score;
                now.yaw = yaw.clone();
                now.set = set.clone();
                place = new double[][]{path.place[0].clone(), path.place[1].clone()};
            }
            if (score < Math.min(known.score, dared) - SAME) {
                dared = score;
                land(chain[chain.length - 1]);
            }
        }

        private boolean merge(Random random) {
            int[] sign = new int[n];
            int last = 0;
            for (int t = 0; t < n; t++) {
                double d = yaw[t] - (t == 0 ? origin.yaw : yaw[t - 1]);
                sign[t] = Math.abs(d) > WatchScore.VISIBLE_DEG ? d > 0.0 ? 1 : -1 : last;
                last = sign[t];
            }
            int at = -1;
            int until = -1;
            double least = NONE;
            for (int from = 0; from < n; ) {
                int to = from + 1;
                while (to < n && sign[to] == sign[from]) {
                    to++;
                }
                double mass = Math.abs(yaw[to - 1] - (from == 0 ? origin.yaw : yaw[from - 1])) * (0.3 + random.nextDouble());
                if (sign[from] != 0 && mass < least) {
                    least = mass;
                    at = from;
                    until = to;
                }
                from = to;
            }
            if (at < 0 || at == 0 && until == n) {
                return false;
            }
            way = sign;
            Arrays.fill(way, at, until, -sign[at]);
            return true;
        }

        private void land(Weights w) {
            model.freeze(path.place);
            model.firm();
            model.hold(path);
            for (int turn = 0; turn < LAND_TURNS && !spent(); turn++) {
                solve(w, 12);
                if (path.missed > CLOSE) {
                    return;
                }
                Result out = new Result();
                out.keys = new int[n];
                out.yaws = new float[n];
                for (int t = 0; t < n; t++) {
                    out.keys[t] = given.keys[t] & ~PlanCalmModel.MOVES | model.keysOf(t, set[t]);
                    out.yaws[t] = (float) yaw[t];
                }
                FastPlayer[] played = play(out.keys, out.yaws);
                if (played[n] != null && goal.reached(played[n]) && model.breaks(played) == 0) {
                    landed.incrementAndGet();
                    out.score = score(origin.yaw, out.yaws, played);
                    out.yaw = yaw.clone();
                    out.set = set.clone();
                    for (Result known = lead.get(); out.score < known.score; known = lead.get()) {
                        if (lead.compareAndSet(known, out)) {
                            break;
                        }
                    }
                    return;
                }
                model.learn(played, path);
                model.tighten(played, path);
            }
        }

        private double[] unwrapped(float[] yaws) {
            double[] out = new double[n];
            double at = origin.yaw;
            for (int t = 0; t < n; t++) {
                at += PlanCalm.wrap(yaws[t] - at);
                out[t] = at;
            }
            return out;
        }

        private HeadingBand look(double[] u, PlanCalmModel.Path along) {
            return HeadingBand.of(RouteTrend.path(along.place), u);
        }

        private double cost(double[] u, Weights w, HeadingBand band) {
            double sum = 0.0;
            double d1 = 0.0;
            double d2 = 0.0;
            for (int t = 0; t < n; t++) {
                double d = u[t] - (t == 0 ? origin.yaw : u[t - 1]);
                sum += w.travel * psi(d, w.norm);
                sum += t >= 1 ? w.accel * psi(d - d1, w.norm) : 0.0;
                sum += t >= 2 ? w.jerk * psi(d - 2.0 * d1 + d2, w.norm) : 0.0;
                double over = Math.max(0.0, Math.abs(d) - FLICK);
                sum += 0.5 * STEEP * over * over;
                sum += way[t] * d < 0.0 ? 0.5 * AGAINST * d * d : 0.0;
                if (band != null) {
                    double off = band.excess(t, u[t]);
                    sum += w.heading * band.weight(t) * off * off / LOOK_SCALE;
                }
                d2 = d1;
                d1 = d;
            }
            return sum;
        }

        private void assemble(double[] u, Weights w, HeadingBand band, double[][] h, double[] g) {
            double d1 = 0.0;
            double d2 = 0.0;
            for (int t = 0; t < n; t++) {
                double d = u[t] - (t == 0 ? origin.yaw : u[t - 1]);
                term(h, g, t, STENCILS[0], d, w.travel * bend(d, w.norm));
                if (t >= 1) {
                    term(h, g, t, STENCILS[1], d - d1, w.accel * bend(d - d1, w.norm));
                }
                if (t >= 2) {
                    term(h, g, t, STENCILS[2], d - 2.0 * d1 + d2, w.jerk * bend(d - 2.0 * d1 + d2, w.norm));
                }
                if (Math.abs(d) > FLICK) {
                    term(h, g, t, STENCILS[0], d - Math.signum(d) * FLICK, STEEP);
                }
                if (way[t] * d < 0.0) {
                    term(h, g, t, STENCILS[0], d, AGAINST);
                }
                if (band != null) {
                    double off = band.excess(t, u[t]);
                    if (off != 0.0) {
                        double q = 2.0 * w.heading * band.weight(t) / LOOK_SCALE;
                        h[t][0] += q;
                        g[t] += q * off;
                    }
                }
                d2 = d1;
                d1 = d;
            }
        }

        private void term(double[][] h, double[] g, int t, double[] stencil, double value, double q) {
            for (int x = 0; x < stencil.length && x <= t; x++) {
                g[t - x] += q * value * stencil[x];
                for (int y = x; y < stencil.length && y <= t; y++) {
                    h[t - x][y - x] += q * stencil[x] * stencil[y];
                }
            }
        }

        private void solve(Weights w, int steps) {
            double damping = 1.0e-3;
            model.run(yaw, set, path);
            HeadingBand band = w.heading > 0.0 ? look(yaw, path) : null;
            double now = cost(yaw, w, band);
            double[] pull = new double[n];
            for (int step = 0; step < steps && !spent(); step++) {
                double[][] h = new double[n][BandQp.BAND + 1];
                double[] g = new double[n];
                assemble(yaw, w, band, h, g);
                List<double[]> rows = new ArrayList<double[]>();
                List<Double> bounds = new ArrayList<Double>();
                for (int k = 0; k < model.count; k++) {
                    if (path.miss[k] < -NEAR) {
                        continue;
                    }
                    double[] line = new double[n];
                    model.slope(k, path, line, pull);
                    for (int t = 0; t < n; t++) {
                        line[t] = -line[t];
                    }
                    rows.add(line);
                    bounds.add(path.miss[k]);
                }
                boolean moved = false;
                double before = now;
                double missed = path.missed;
                for (int tries = 0; tries < TRIES && !moved; tries++, damping *= 6.0) {
                    double[] move = BandQp.solve(BandQp.factor(h, damping), g, rows, bounds, CAP);
                    double alpha = 1.0;
                    for (int line = 0; line < LINE_STEPS && !moved; line++, alpha *= LINE_SHRINK) {
                        double[] u = yaw.clone();
                        for (int t = 0; t < n; t++) {
                            u[t] += alpha * move[t];
                        }
                        model.run(u, set, next);
                        HeadingBand to = w.heading > 0.0 ? look(u, next) : null;
                        double cost = cost(u, w, to);
                        boolean lands = next.missed < SETTLED && missed < SETTLED && cost < now - 1.0e-9;
                        if (lands || missed >= SETTLED && next.missed < (1.0 - 0.3 * alpha) * missed) {
                            moved = true;
                            yaw = u;
                            now = cost;
                            band = to;
                            PlanCalmModel.Path was = path;
                            path = next;
                            next = was;
                        }
                    }
                }
                damping = Math.max(1.0e-6, damping / 18.0);
                if (!moved || missed < SETTLED && before - now < GAIN * Math.max(1.0, now)) {
                    return;
                }
            }
        }

        private void rekey(Random random) {
            int size = Math.max(4, (int) (n * (0.2 + 0.9 * random.nextDouble())));
            int first = random.nextInt(n + size / 2) - size / 2;
            int last = Math.min(n, first + size);
            first = Math.max(0, first);
            double taste = TASTE * random.nextDouble();
            double strict = POINT ? Math.pow(10.0, 1.2 * random.nextDouble() - 0.7) : 0.05 + 0.4 * random.nextDouble();
            double weak = POINT ? Math.pow(10.0, 1.5 + 1.5 * random.nextDouble()) : 40.0 + 160.0 * random.nextDouble();
            double reverse = Math.pow(10.0, REVERSE * random.nextDouble());
            HeadingBand band = look(yaw, path);
            double[][] at = new double[n][];
            double[][] price = new double[n][];
            int[][] sets = new int[n][];
            for (int t = 0; t < n; t++) {
                options(t, t >= first && t < last, random, taste, strict, weak, band, at, price, sets);
                cheapest(t, at, price, sets);
            }
            choose(at, price, sets, reverse);
        }

        private void options(int t, boolean open, Random random, double taste, double strict, double weak, HeadingBand band,
                             double[][] at, double[][] price, int[][] sets) {
            boolean fast = t == 0 ? model.sprintsAtStart : (PlanCalmModel.SETS[set[t - 1]] & PlanCalmModel.W) != 0;
            double size = Math.hypot(path.thrust[0][t], path.thrust[1][t]);
            if (!open) {
                at[t] = new double[]{yaw[t]};
                price[t] = new double[1];
                sets[t] = new int[]{set[t]};
                return;
            }
            if (size == 0.0) {
                int count = (int) (360.0 / FREE_STEP);
                at[t] = new double[count];
                price[t] = new double[count];
                sets[t] = new int[count];
                Arrays.fill(sets[t], set[t]);
                for (int i = 0; i < count; i++) {
                    at[t][i] = yaw[t] + i * FREE_STEP;
                }
                return;
            }
            double heads = Math.toDegrees(Math.atan2(-path.thrust[0][t], path.thrust[1][t]));
            int count = PlanCalmModel.STILL * SLACK.length;
            at[t] = new double[count];
            price[t] = new double[count];
            sets[t] = new int[count];
            for (int s = 0; s < PlanCalmModel.STILL; s++) {
                model.thrust(t, 0.0, s, fast, v);
                double own = Math.hypot(v[0], v[1]);
                double side = Math.toDegrees(Math.atan2(-v[0], v[1]));
                double cost = taste * random.nextDouble() + weak * Math.abs(own - size) / size;
                for (int i = 0; i < SLACK.length; i++) {
                    int slot = s * SLACK.length + i;
                    at[t][slot] = heads - side + SLACK[i];
                    double look = yaw[t] + PlanCalm.wrap(at[t][slot] - yaw[t]);
                    double off = band.excess(t, look);
                    price[t][slot] = cost + strict * Math.abs(SLACK[i]) + (POINT ? OFF * Math.abs(off) : band.weight(t) * off * off / LOOK_SCALE);
                    sets[t][slot] = s;
                }
            }
        }

        private void cheapest(int t, double[][] at, double[][] price, int[][] sets) {
            int count = price[t].length;
            if (count <= MOST) {
                return;
            }
            double[] sorted = price[t].clone();
            Arrays.sort(sorted);
            double bar = sorted[MOST];
            if (bar == sorted[0]) {
                return;
            }
            int kept = 0;
            for (int i = 0; i < count && kept < MOST; i++) {
                if (price[t][i] < bar) {
                    at[t][kept] = at[t][i];
                    price[t][kept] = price[t][i];
                    sets[t][kept++] = sets[t][i];
                }
            }
            kept = Math.max(1, kept);
            at[t] = Arrays.copyOf(at[t], kept);
            price[t] = Arrays.copyOf(price[t], kept);
            sets[t] = Arrays.copyOf(sets[t], kept);
        }

        private void choose(double[][] at, double[][] price, int[][] sets, double reverse) {
            double[][] worth = new double[1][at[0].length];
            double[][] turn = new double[1][at[0].length];
            int[][][] back = new int[n][][];
            for (int j = 0; j < at[0].length; j++) {
                turn[0][j] = PlanCalm.wrap(at[0][j] - origin.yaw);
                worth[0][j] = price[0][j] + TRAVEL * Math.abs(turn[0][j]) + STEEP * Math.max(0.0, Math.abs(turn[0][j]) - FLICK);
            }
            for (int t = 1; t < n; t++) {
                int from = at[t - 1].length;
                int to = at[t].length;
                double[][] sum = new double[from][to];
                double[][] turned = new double[from][to];
                back[t] = new int[from][to];
                for (int i = 0; i < from; i++) {
                    for (int j = 0; j < to; j++) {
                        double d = PlanCalm.wrap(at[t][j] - at[t - 1][i]);
                        double least = NONE;
                        int best = 0;
                        for (int k = 0; k < worth.length; k++) {
                            double was = turn[k][i];
                            double cost = worth[k][i] + Math.abs(d - was) + (d * was < 0.0 ? reverse : 0.0);
                            if (cost < least) {
                                least = cost;
                                best = k;
                            }
                        }
                        turned[i][j] = d;
                        back[t][i][j] = best;
                        sum[i][j] = least + price[t][j] + TRAVEL * Math.abs(d) + STEEP * Math.max(0.0, Math.abs(d) - FLICK);
                    }
                }
                worth = sum;
                turn = turned;
            }
            int i = 0;
            int j = 0;
            for (int a = 0; a < worth.length; a++) {
                for (int b = 0; b < worth[a].length; b++) {
                    if (worth[a][b] < worth[i][j]) {
                        i = a;
                        j = b;
                    }
                }
            }
            int[] pick = new int[n];
            for (int t = n - 1; t >= 0; t--) {
                pick[t] = j;
                if (t > 0) {
                    int before = back[t][i][j];
                    j = i;
                    i = before;
                }
            }
            double running = origin.yaw;
            for (int t = 0; t < n; t++) {
                running += PlanCalm.wrap(at[t][pick[t]] - running);
                yaw[t] = running;
                set[t] = sets[t][pick[t]];
            }
        }
    }
}
