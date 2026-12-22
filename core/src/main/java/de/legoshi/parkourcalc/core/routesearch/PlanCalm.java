package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.TurnSmooth;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

public final class PlanCalm {

    public static final class Config {
        public long nanos = 1_500_000_000L;
        public int threads = 1;
        public int runs = 1000;
        public int rounds = 400;
        public long seed;
        public double warmth = 25.0;
        public BooleanSupplier cancelled = () -> false;
    }

    public static final class Result {
        public int[] keys;
        public float[] yaws;
        public boolean found;
        public double cost;
        public String note = "";
        public double seconds;
        public long drafts;
        public Result before;
        final AtomicBoolean swept = new AtomicBoolean();
    }

    private static final double[] SET_COST = {0, 0, 0, 0.9, 0.9, 1.2, 1.2, 1.2, 0.9};
    private static final double SWAP = 3.0;
    private static final double SOFT = 1.0;
    private static final double[] SHARP = {0.2, 0.04};
    private static final int SHARP_STEPS = 30;
    private static final double KNEE = 45.0;
    private static final double STEEP = 0.1;
    private static final double BAR = 58.0;
    private static final double WILD = 2.0;
    private static final double PRICE = 1.0e4;
    private static final double LAST_PRICE = 1.0e5;
    private static final double TIGHT_PRICE = 1.0e6;
    private static final double WATCH = 4.0;
    private static final double CLOSE = 1.0e-3;
    private static final int LAND_TURNS = 6;
    static final double WARM = 12.0;
    static final int COLD = Integer.getInteger("k.cold", 4);
    static final int QUICK_ROUNDS = Integer.getInteger("k.first", 150);
    private static final double MIX = 0.3;
    private static final double FLIP = 0.1;
    private static final double RUN = 0.15;
    private static final double AT_EDGE = 0.3;
    private static final double AT_TURN = 0.4;
    private static final double HOPE = 1.5;
    private static final double SHORTER = 0.35;
    private static final int WINDOW = 6;
    private static final double WORTH_IT = 0.2;
    private static final double NONE = 1.0e18;
    private static final double[] STIFFS = {1.0e4, 1.0e5, 1.0e6, 1.0e7, 1.0e8, 1.0e9, 1.0e10};
    private static final double[] QUICK = {1.0e5, 1.0e7};
    private static final int ROUGH_STEPS = 6;
    private static final double EARLY = 5.0;
    private static final double[] LAST = {1.0e7, 1.0e8, 1.0e9, 1.0e10};

    private final FastWorld world;
    private final FastWorld[] worlds;
    private final FastPlayer origin;
    private final WaveSearch.Goal goal;
    private final double[] goalRect;
    private final Config config;
    private final long began = System.nanoTime();
    private int[] routeKeys;
    private float[] routeYaws;
    private PlanCalmModel model;
    private int n;
    private Result best = new Result();
    private int landings;
    private List<Result> landed;
    private double lastPrice = LAST_PRICE;
    private long drafts;
    private final StringBuilder misses = new StringBuilder();
    private int tried;
    private boolean quick;
    private double soft = SOFT;
    private boolean[] still;
    private static final double[] PINS = {0.15, 0.4, 1.0, 2.0};
    private static final double VISIBLE = 0.05;
    private static final double PIN = 1.0e3;
    private double patience;
    private static final double PATIENCE = 48.0;
    private static final double MOST_PATIENCE = 3.0;
    private String note = "";

    private PlanCalm(FastWorld world, FastWorld[] worlds, FastPlayer origin, WaveSearch.Goal goal, double[] goalRect, Config config) {
        this.world = world;
        this.worlds = worlds;
        this.origin = origin;
        this.goal = goal;
        this.goalRect = goalRect;
        this.config = config;
    }

    public static Result solve(FastWorld world, FastWorld[] worlds, FastPlayer origin, int[] keys, float[] yaws, WaveSearch.Goal goal,
                               double[] goalRect, Config config) {
        PlanCalm[] crew = new PlanCalm[Math.max(1, config.threads)];
        Thread[] threads = new Thread[crew.length];
        AtomicInteger seeds = new AtomicInteger();
        List<Result> landed = new CopyOnWriteArrayList<Result>();
        AtomicReference<Result> lead = new AtomicReference<Result>();
        for (int i = 0; i < crew.length; i++) {
            PlanCalm calm = new PlanCalm(world, worlds, origin, goal, goalRect, config);
            calm.landed = landed;
            crew[i] = calm;
            if (i > 0) {
                threads[i] = new Thread(() -> calm.run(keys, yaws, seeds, lead), "pkc-route-calm-" + i);
                threads[i].setDaemon(true);
                threads[i].start();
            }
        }
        crew[0].run(keys, yaws, seeds, lead);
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
        Result best = lead.get() == null ? crew[0].best : lead.get();
        int landings = 0;
        long drafts = 0;
        int tried = 0;
        for (PlanCalm calm : crew) {
            landings += calm.landings;
            drafts += calm.drafts;
            tried += calm.tried;
        }
        best.drafts = drafts;
        best.note = crew[0].note + String.format(Locale.ROOT, "%d of %d seeds land%s", landings, tried,
                crew[0].misses.length() == 0 ? "" : ", breaks" + crew[0].misses);
        return best;
    }

    private boolean spent() {
        return System.nanoTime() - began > config.nanos || config.cancelled.getAsBoolean();
    }

    private void run(int[] keys, float[] yaws, AtomicInteger seeds, AtomicReference<Result> lead) {
        best.keys = keys;
        best.yaws = yaws;
        routeKeys = keys;
        routeYaws = yaws;
        n = keys.length;
        FastPlayer[] trace = play(keys, yaws);
        if (trace[n] == null || !goal.reached(trace[n])) {
            note = "route misses, ";
            return;
        }
        model = new PlanCalmModel(world, worlds, trace, keys, yaws, goalRect);
        if (!model.gap.isEmpty()) {
            note = "not covered: " + model.gap + ", ";
            return;
        }
        double[][] place = new double[2][n + 1];
        for (int t = 0; t <= n; t++) {
            place[0][t] = trace[t].posX;
            place[1][t] = trace[t].posZ;
        }
        model.freeze(place);
        Draft check = first();
        judge(check);
        double off = model.learn(trace, check.path);
        judge(check);
        note = String.format(Locale.ROOT, "%d rows, model off %.6f miss %.6f, ", model.count, off, check.path.missed);
        for (int seed = seeds.getAndIncrement(); seed < config.runs && !spent(); seed = seeds.getAndIncrement()) {
            lastPrice = seed >= COLD && lead.get() == null ? TIGHT_PRICE : LAST_PRICE;
            model.forget();
            model.freeze(place);
            tried++;
            boolean again = seed >= COLD && seed % 2 != 0 && lead.get() != null;
            Result known = lead.get();
            if (known != null && known.swept.compareAndSet(false, true)) {
                sweep(known, new Random(31L * (config.seed + seed) + 5L), lead);
                continue;
            }
            quick = seed < config.threads;
            patience = 1.0 + Math.min(MOST_PATIENCE, seed / PATIENCE);
            Random random = new Random(31L * (config.seed + seed) + 5L);
            anneal(random, again ? lead.get() : null, lead);
        }
    }

    private FastPlayer[] play(int[] keys, float[] yaws) {
        Movement189 movement = new Movement189(world);
        FastPlayer p = origin.copy();
        FastPlayer[] out = new FastPlayer[keys.length + 1];
        out[0] = p.copy();
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.world(worlds == null ? world : worlds[Math.min(i, worlds.length - 1)]);
            movement.tick(p, keys[i]);
            out[i + 1] = p.copy();
            if (i + 1 < keys.length && goal.reached(p)) {
                return out;
            }
        }
        return out;
    }

    private final class Draft {
        double[] yaw = new double[n];
        int[] set = new int[n];
        PlanCalmModel.Path path = model.new Path();
        double total;

        Draft copy() {
            Draft out = new Draft();
            out.yaw = yaw.clone();
            out.set = set.clone();
            return out;
        }

        double worth(double price) {
            return total + price * Math.min(1.0, path.missed);
        }
    }

    private Draft first() {
        return draft(routeKeys, routeYaws);
    }

    private Draft draft(int[] keys, float[] yaws) {
        Draft out = new Draft();
        for (int t = 0; t < n; t++) {
            out.set[t] = PlanCalmModel.setOf(keys[t]);
            out.yaw[t] = yaws[t];
        }
        return out;
    }

    static double wrap(double v) {
        return v - 360.0 * Math.floor((v + 180.0) / 360.0);
    }

    private static double steep(double d) {
        double over = Math.max(0.0, Math.abs(d) - KNEE);
        double wild = Math.max(0.0, Math.abs(d) - BAR);
        return STEEP * over * over + WILD * wild * wild;
    }

    private double softCost(double d) {
        return Math.sqrt(d * d + soft * soft) - soft + steep(d);
    }

    private double softPull(double d) {
        double over = Math.max(0.0, Math.abs(d) - KNEE);
        double wild = Math.max(0.0, Math.abs(d) - BAR);
        return 1.0 / Math.sqrt(d * d + soft * soft) + (over > 0.0 ? 2.0 * (STEEP * over + WILD * wild) / Math.abs(d) : 0.0);
    }

    private double turns(double[] yaw) {
        double before = origin.yaw;
        double out = 0.0;
        for (int t = 0; t < n; t++) {
            double d = wrap(yaw[t] - before);
            out += still != null && still[t] ? PIN * d * d : softCost(d);
            before = yaw[t];
        }
        return out;
    }

    private double watch(double[] yaw) {
        float[] now = new float[n];
        for (int t = 0; t < n; t++) {
            now[t] = (float) yaw[t];
        }
        return TurnSmooth.watch(origin.yaw, now);
    }

    private void judge(Draft at) {
        model.run(at.yaw, at.set, at.path);
        at.total = turns(at.yaw) + held(at) + WATCH * watch(at.yaw);
    }

    private double held(Draft at) {
        double out = 0.0;
        for (int t = 0; t < n; t++) {
            out += SET_COST[at.set[t]] + (t > 0 && at.set[t] != at.set[t - 1] ? SWAP : 0.0);
        }
        return out;
    }

    private double price(double[] yaw, PlanCalmModel.Path path, double stiff) {
        double sum = turns(yaw);
        for (int k = 0; k < model.count; k++) {
            sum += path.miss[k] > 0.0 ? stiff * path.miss[k] * path.miss[k] : 0.0;
        }
        return sum;
    }

    private boolean refine(Draft at, double[] stiffs, int steps, double bar) {
        PlanCalmModel.Path next = model.new Path();
        double[] yaw = new double[n];
        double[] diagonal = new double[n];
        double[] beside = new double[n];
        double[] pullOn = new double[n];
        double[] stiffOn = new double[n];
        double[] curve = new double[n];
        double damping = 1.0e-3;
        for (double stiff : stiffs) {
            model.run(at.yaw, at.set, at.path);
            double cost = price(at.yaw, at.path, stiff);
            for (int step = 0; step < steps; step++) {
                Arrays.fill(diagonal, 0.0);
                Arrays.fill(beside, 0.0);
                Arrays.fill(pullOn, 0.0);
                Arrays.fill(stiffOn, 0.0);
                double before = origin.yaw;
                for (int t = 0; t < n; t++) {
                    double d = wrap(at.yaw[t] - before);
                    before = at.yaw[t];
                    double w = still != null && still[t] ? 2.0 * PIN : softPull(d);
                    diagonal[t] += w;
                    pullOn[t] -= w * d;
                    if (t > 0) {
                        diagonal[t - 1] += w;
                        beside[t] = -w;
                        pullOn[t - 1] += w * d;
                    }
                }
                int active = 0;
                for (int k = 0; k < model.count; k++) {
                    active += at.path.miss[k] > 0.0 ? 1 : 0;
                }
                room(active);
                int rows = active;
                active = 0;
                for (int k = 0; k < model.count; k++) {
                    double miss = at.path.miss[k];
                    if (miss <= 0.0) {
                        continue;
                    }
                    double[] line = lines[active];
                    int end = model.end(k);
                    ends[active++] = end;
                    model.slope(k, at.path, line, curve);
                    double pull = 2.0 * stiff * miss;
                    for (int t = 0; t < end; t++) {
                        pullOn[t] -= pull * line[t];
                        diagonal[t] += Math.max(0.0, pull * curve[t]);
                        stiffOn[t] += 2.0 * stiff * line[t] * line[t];
                    }
                }
                boolean gained = false;
                double shrink = 1.0;
                double drop = 0.0;
                for (int tries = 0; tries < 5 && !gained; tries++) {
                    if (tries == 0 || tries > 2) {
                        if (tries > 0) {
                            slopes(at.path, curve);
                        }
                        solve(diagonal, stiffOn, beside, rows, 2.0 * stiff, pullOn, damping);
                        shrink = 1.0;
                    } else {
                        shrink *= SHORTER;
                    }
                    double most = 0.0;
                    for (double m : move) {
                        most = Math.max(most, Math.abs(m));
                    }
                    double scale = shrink * (most > 40.0 ? 40.0 / most : 1.0);
                    if (tries == 0 && most <= 40.0 && bar < NONE && cost - HOPE * dot(pullOn, move) > bar) {
                        return false;
                    }
                    for (int t = 0; t < n; t++) {
                        yaw[t] = at.yaw[t] + scale * move[t];
                    }
                    model.run(yaw, at.set, next);
                    double now = price(yaw, next, stiff);
                    if (now < cost - 1.0e-9) {
                        drop = cost - now;
                        cost = now;
                        double[] freed = at.yaw;
                        at.yaw = yaw;
                        yaw = freed;
                        PlanCalmModel.Path old = at.path;
                        at.path = next;
                        next = old;
                        damping = Math.max(1.0e-6, damping * 0.2);
                        gained = true;
                    } else {
                        damping = tries < 2 ? damping : Math.max(1.0e-3, damping) * 10.0;
                    }
                }
                if (!gained || drop < 1.0e-3 * cost) {
                    break;
                }
            }
            if (cost > bar) {
                return false;
            }
        }
        judge(at);
        return true;
    }

    private void slopes(PlanCalmModel.Path path, double[] curve) {
        int active = 0;
        for (int k = 0; k < model.count; k++) {
            if (path.miss[k] > 0.0) {
                model.slope(k, path, lines[active++], curve);
            }
        }
    }

    private double[] move = new double[0];
    private double[] pivot;
    private double[] factor;
    private double[] weight = new double[0];
    private double[][] lines = new double[0][];
    private double[][] through = new double[0][];
    private double[][] small = new double[0][];
    private int[] ends = new int[0];

    private void room(int active) {
        if (move.length != n) {
            move = new double[n];
            pivot = new double[n];
            factor = new double[n];
        }
        if (lines.length < active) {
            int size = active + 8;
            lines = new double[size][n];
            through = new double[size][n];
            small = new double[size][size];
            weight = new double[size];
            ends = new int[size];
        }
    }

    private void solve(double[] diagonal, double[] stiffOn, double[] beside, int k, double stiff, double[] pullOn, double damping) {
        double[] out = move;
        for (int t = n - 1; t >= 0; t--) {
            double p = diagonal[t] * (1.0 + damping) + damping * stiffOn[t];
            double v = pullOn[t];
            if (t < n - 1) {
                double f = beside[t + 1] / pivot[t + 1];
                factor[t] = f;
                p -= f * beside[t + 1];
                v -= f * out[t + 1];
            }
            pivot[t] = p;
            out[t] = v;
        }
        for (int i = 0; i < k; i++) {
            double[] line = lines[i];
            double[] to = through[i];
            int end = ends[i];
            double v = 0.0;
            for (int t = end - 1; t >= 0; t--) {
                v = t == end - 1 ? line[t] : line[t] - factor[t] * v;
                to[t] = v;
            }
            double sum = 0.0;
            for (int t = 0; t < end; t++) {
                double w = to[t] / pivot[t];
                line[t] = w;
                sum += w * out[t];
            }
            weight[i] = sum;
            for (int j = 0; j <= i; j++) {
                small[i][j] = dot(line, through[j], Math.min(end, ends[j]));
            }
            small[i][i] += 1.0 / stiff + 1.0e-14 * small[i][i];
        }
        for (int i = 0; i < k; i++) {
            double[] row = small[i];
            for (int j = 0; j <= i; j++) {
                double sum = row[j] - dot(row, small[j], j);
                row[j] = i == j ? Math.sqrt(Math.max(sum, 1.0e-3 / stiff)) : sum / small[j][j];
            }
            weight[i] = (weight[i] - dot(row, weight, i)) / row[i];
        }
        for (int i = k - 1; i >= 0; i--) {
            for (int q = i + 1; q < k; q++) {
                weight[i] -= small[q][i] * weight[q];
            }
            weight[i] /= small[i][i];
            double w = weight[i];
            double[] from = through[i];
            for (int t = 0; t < ends[i]; t++) {
                out[t] -= from[t] * w;
            }
        }
        for (int t = 0; t < n; t++) {
            out[t] = out[t] / pivot[t] - (t > 0 ? factor[t - 1] * out[t - 1] : 0.0);
        }
    }

    private static double dot(double[] a, double[] b, int size) {
        double sum = 0.0;
        for (int i = 0; i < size; i++) {
            sum += a[i] * b[i];
        }
        return sum;
    }

    private static double dot(double[] a, double[] b) {
        double sum = 0.0;
        for (int i = 0; i < a.length; i++) {
            sum += a[i] * b[i];
        }
        return sum;
    }

    private int edge(Draft now, Random random) {
        int count = 0;
        int out = random.nextInt(n);
        for (int t = 1; t < n; t++) {
            if (now.set[t] != now.set[t - 1] && random.nextInt(++count) == 0) {
                out = t;
            }
        }
        return out;
    }

    private int turnAt(Draft now, Random random) {
        double sum = 0.0;
        int out = 0;
        double before = origin.yaw;
        for (int t = 0; t < n; t++) {
            double d = 1.0 + softCost(wrap(now.yaw[t] - before));
            before = now.yaw[t];
            sum += d;
            if (random.nextDouble() * sum < d) {
                out = t;
            }
        }
        return out;
    }

    private void sweep(Result from, Random random, AtomicReference<Result> lead) {
        Draft now = draft(from.keys, from.yaws);
        refine(now, STIFFS, 20, NONE);
        double begin = now.worth(lastPrice);
        int sets = PlanCalmModel.SETS.length;
        int[] order = new int[n * WINDOW * sets];
        for (int i = 0; i < order.length; i++) {
            int j = random.nextInt(i + 1);
            order[i] = order[j];
            order[j] = i;
        }
        int since = 0;
        for (int i = 0; since < order.length && !spent(); i = (i + 1) % order.length, since++) {
            int set = order[i] % sets;
            int first = order[i] / sets % n;
            int until = first + 1 + order[i] / sets / n;
            boolean differs = false;
            for (int t = first; t < until && t < n; t++) {
                differs |= now.set[t] != set;
            }
            if (until > n || !differs) {
                continue;
            }
            Draft next = now.copy();
            drafts++;
            for (int t = first; t < until; t++) {
                next.yaw[t] += PlanCalmModel.SIDE[next.set[t]] - PlanCalmModel.SIDE[set];
                next.set[t] = set;
            }
            double bar = now.worth(lastPrice) - WORTH_IT;
            if (refine(next, QUICK, ROUGH_STEPS, bar - held(next)) && next.worth(lastPrice) < bar) {
                now = next;
                since = 0;
            }
        }
        if (now.worth(lastPrice) < begin - 0.5 * WORTH_IT) {
            land(now, lead);
        }
    }

    private void anneal(Random random, Result from, AtomicReference<Result> lead) {
        Draft now = from == null ? first() : draft(from.keys, from.yaws);
        double warmth = from == null ? config.warmth : Math.min(config.warmth, WARM);
        int rounds = quick ? Math.min(QUICK_ROUNDS, config.rounds) : (int) (config.rounds * patience * (from == null ? 1.0 : 2.0 / 3.0));
        Draft kept = now.copy();
        for (int k = 0; k < STIFFS.length; k += 3) {
            now = kept.copy();
            refine(now, Arrays.copyOfRange(STIFFS, k, STIFFS.length), 20, NONE);
            if (now.path.missed < CLOSE) {
                break;
            }
        }
        if (now.path.missed >= CLOSE) {
            now = kept;
            judge(now);
        }
        if (random.nextDouble() < KICK) {
            Draft kicked = now.copy();
            if (unwind(kicked, random)) {
                refine(kicked, QUICK, 20, NONE);
                if (kicked.path.missed < KICKED) {
                    now = kicked;
                }
            }
        }
        Draft least = now;
        for (int round = 0; round < rounds && !spent(); round++) {
            double heat = warmth * Math.pow(0.02, (double) round / rounds);
            double price = PRICE * Math.pow(lastPrice / PRICE, (double) round / rounds);
            Draft next = now.copy();
            drafts++;
            boolean mixed = random.nextDouble() < MIX && mix(next, random);
            if (!mixed && random.nextDouble() < HOLD) {
                if (random.nextDouble() < CHAIN) {
                    rekey(next, random);
                } else {
                    straighten(next, random);
                }
                mixed = true;
            }
            if (!mixed && random.nextDouble() < FLIP) {
                flip(next, random);
                mixed = true;
            }
            int moves = mixed ? 0 : 1 + random.nextInt(2);
            for (int m = 0; m < moves; m++) {
                double dice = random.nextDouble();
                int first;
                int until;
                int set;
                double push = 0.0;
                if (random.nextDouble() < RUN) {
                    first = random.nextInt(n);
                    until = first + 1;
                    int held = now.set[first];
                    while (first > 0 && now.set[first - 1] == held) {
                        first--;
                    }
                    while (until < n && now.set[until] == held) {
                        until++;
                    }
                    set = random.nextInt(3);
                } else if (dice < AT_EDGE) {
                    int at = edge(now, random);
                    int size = 1 + (int) (random.nextDouble() * random.nextDouble() * 5);
                    if (random.nextBoolean()) {
                        first = Math.max(0, at - size);
                        until = at;
                        set = now.set[Math.min(n - 1, at)];
                    } else {
                        first = at;
                        until = Math.min(n, at + size);
                        set = now.set[Math.max(0, at - 1)];
                    }
                } else if (dice < AT_EDGE + AT_TURN) {
                    int at = turnAt(now, random);
                    int size = 1 + (int) (random.nextDouble() * random.nextDouble() * 10);
                    first = random.nextBoolean() ? at : Math.max(0, at - size);
                    until = first == at ? Math.min(n, at + size) : at;
                    set = random.nextInt(4) > 0 ? random.nextInt(3) : random.nextInt(PlanCalmModel.SETS.length);
                } else {
                    first = random.nextInt(n);
                    until = Math.min(n, first + 1 + (int) (random.nextDouble() * random.nextDouble() * n));
                    set = random.nextInt(4) > 0 ? random.nextInt(3) : random.nextInt(PlanCalmModel.SETS.length);
                    push = random.nextInt(3) == 0 ? random.nextGaussian() * 30.0 : 0.0;
                }
                for (int t = first; t < until; t++) {
                    next.yaw[t] += PlanCalmModel.SIDE[next.set[t]] - PlanCalmModel.SIDE[set] + push;
                    next.set[t] = set;
                }
            }
            if (round % 50 == 49 && now.path.missed < CLOSE) {
                model.freeze(now.path.place);
                judge(now);
            }
            if (!refine(next, QUICK, ROUGH_STEPS, now.worth(price) + EARLY * heat - held(next))) {
                continue;
            }
            double gain = now.worth(price) - next.worth(price);
            if (gain >= 0.0 || random.nextDouble() < Math.exp(gain / heat)) {
                now = next;
                if (now.worth(lastPrice) < least.worth(lastPrice)) {
                    least = now;
                }
            }
        }
        land(least.copy(), lead);
    }

    private static final double HOLD = 0.5;

    private boolean unwind(Draft next, Random random) {
        double[] sum = new double[n + 1];
        for (int t = 0; t < n; t++) {
            sum[t + 1] = sum[t] + wrap(next.yaw[t] - (t == 0 ? origin.yaw : next.yaw[t - 1]));
        }
        int first = -1;
        int until = -1;
        double most = SPINS * (0.8 + 0.7 * random.nextDouble());
        int found = 0;
        for (int a = 0; a < n; a++) {
            for (int b = a + 1; b <= n; b++) {
                if (Math.abs(sum[b] - sum[a]) > most && random.nextInt(++found) == 0) {
                    first = a;
                    until = b;
                }
            }
        }
        if (first < 0) {
            return false;
        }
        straighten(next, first, until);
        return true;
    }

    private static final double SPINS = 180.0;
    private static final double KICK = 0.7;
    private static final double KICKED = 1.0;
    private static final double CHAIN = 0.4;
    private static final int LEANS = 3;

    private void rekey(Draft next, Random random) {
        int size = 3 + (int) (random.nextDouble() * n * SPAN);
        int at = turnAt(next, random);
        int first = Math.max(0, at - random.nextInt(size));
        int until = Math.min(n, first + size);
        int sets = PlanCalmModel.STILL;
        int states = sets * LEANS;
        double lean = 2.0 + 20.0 * random.nextDouble();
        double worth = Math.pow(10.0, 0.5 + 2.0 * random.nextDouble());
        double[] taste = new double[sets];
        for (int set = 0; set < sets; set++) {
            taste[set] = SET_COST[set] - Math.log(1.0 - random.nextDouble());
        }
        double[] cost = new double[states];
        double[] facing = new double[states];
        double[] cost2 = new double[states];
        double[] facing2 = new double[states];
        int[][] from = new int[until - first][states];
        double[] want = new double[2];
        double[] get = new double[2];
        double start = first == 0 ? origin.yaw : next.yaw[first - 1];
        int before = first == 0 ? 0 : next.set[first - 1];
        Arrays.fill(facing, start);
        for (int t = first; t < until; t++) {
            int now = next.set[t];
            if (now == PlanCalmModel.STILL) {
                for (int k = 0; k < states; k++) {
                    from[t - first][k] = k;
                }
                continue;
            }
            boolean fast = t == 0 ? model.sprintsAtStart : (PlanCalmModel.SETS[next.set[t - 1]] & PlanCalmModel.W) != 0;
            double push = next.yaw[t] + PlanCalmModel.SIDE[now];
            model.thrust(t, next.yaw[t], now, fast, want);
            double full = want[0] * want[0] + want[1] * want[1];
            for (int k = 0; k < states; k++) {
                int set = k / LEANS;
                double yaw = push - PlanCalmModel.SIDE[set] + lean * (k % LEANS - 1);
                model.thrust(t, yaw, set, fast, get);
                double x = get[0] - want[0];
                double z = get[1] - want[1];
                double least = cost[k] + softCost(wrap(yaw - facing[k])) + ((t == first ? before : set) == set ? 0.0 : SWAP);
                int best = k;
                for (int q = 0; q < states; q++) {
                    if (cost[q] >= least) {
                        continue;
                    }
                    int old = t == first ? before : q / LEANS;
                    double c = cost[q] + (old == set ? 0.0 : SWAP);
                    if (c >= least) {
                        continue;
                    }
                    c += softCost(wrap(yaw - facing[q]));
                    if (c < least) {
                        least = c;
                        best = q;
                    }
                }
                from[t - first][k] = best;
                facing2[k] = yaw;
                cost2[k] = least + taste[set] + worth * (x * x + z * z) / full;
            }
            double[] swap = cost;
            cost = cost2;
            cost2 = swap;
            swap = facing;
            facing = facing2;
            facing2 = swap;
        }
        int best = 0;
        double least = NONE;
        for (int k = 0; k < states; k++) {
            double c = cost[k] + (until < n ? softCost(wrap(next.yaw[until] - facing[k])) + (next.set[until] == k / LEANS ? 0.0 : SWAP) : 0.0);
            if (c < least) {
                least = c;
                best = k;
            }
        }
        for (int t = until - 1; t >= first; t--) {
            int now = next.set[t];
            if (now != PlanCalmModel.STILL) {
                int set = best / LEANS;
                next.yaw[t] = next.yaw[t] + PlanCalmModel.SIDE[now] - PlanCalmModel.SIDE[set] + lean * (best % LEANS - 1);
                next.set[t] = set;
            }
            best = from[t - first][best];
        }
    }

    private static final double SPAN = 1.0;

    private void straighten(Draft next, Random random) {
        int size = 2 + (int) (random.nextDouble() * random.nextDouble() * n * SPAN);
        int at = turnAt(next, random);
        int first = Math.max(0, at - random.nextInt(size));
        straighten(next, first, Math.min(n, first + size));
    }

    private void straighten(Draft next, int first, int until) {
        double from = first == 0 ? origin.yaw : next.yaw[first - 1];
        double over = until < n ? wrap(next.yaw[until] - from) / (until - first + 1) : 0.0;
        for (int t = first; t < until; t++) {
            if (next.set[t] == PlanCalmModel.STILL) {
                continue;
            }
            double push = next.yaw[t] + PlanCalmModel.SIDE[next.set[t]];
            double yaw = from + over * (t - first + 1);
            int best = 0;
            double least = NONE;
            for (int set = 0; set < PlanCalmModel.STILL; set++) {
                double off = Math.abs(wrap(push - PlanCalmModel.SIDE[set] - yaw)) + SET_COST[set];
                if (off < least) {
                    least = off;
                    best = set;
                }
            }
            next.yaw[t] = push - PlanCalmModel.SIDE[best];
            next.set[t] = best;
        }
    }

    private static final int[] FLIPPED = {0, 2, 1, 4, 3, 5, 7, 6, 8};

    private void flip(Draft next, Random random) {
        int at = turnAt(next, random);
        int first = Math.max(0, at - random.nextInt(5));
        int until = Math.min(n, at + 1 + random.nextInt(5));
        for (int t = first; t < until; t++) {
            int set = FLIPPED[next.set[t]];
            next.yaw[t] += PlanCalmModel.SIDE[next.set[t]] - PlanCalmModel.SIDE[set];
            next.set[t] = set;
        }
    }

    private boolean mix(Draft next, Random random) {
        int size = landed.size();
        if (size < 2) {
            return false;
        }
        Result other = landed.get(random.nextInt(size));
        int span = 2 + random.nextInt(Math.max(1, n / 2));
        int first = random.nextInt(n);
        boolean differs = false;
        for (int t = first; t < Math.min(n, first + span); t++) {
            int set = PlanCalmModel.setOf(other.keys[t]);
            differs |= set != next.set[t];
            next.set[t] = set;
            next.yaw[t] = other.yaws[t];
        }
        return differs;
    }

    private void land(Draft least, AtomicReference<Result> lead) {
        judge(least);
        if (least.path.missed < CLOSE) {
            model.freeze(least.path.place);
            model.hold(least.path);
        }
        for (int turn = 0; turn < LAND_TURNS; turn++) {
            refine(least, LAST, 30, NONE);
            Result landed = new Result();
            FastPlayer[] played = play(least, landed);
            if (landed.found) {
                landings++;
                offer(sharpen(least, landed), lead);
                return;
            }
            model.learn(played, least.path);
            model.tighten(played);
            if (turn == LAND_TURNS - 1) {
                misses.append(' ').append(model.breaks(played)).append(least.path.missed < CLOSE ? "" : "x");
            }
        }
    }

    private Result sharpen(Draft least, Result landed) {
        Draft at = least.copy();
        Result out = landed;
        for (double edge : SHARP) {
            soft = edge;
            refine(at, LAST, SHARP_STEPS, NONE);
            Result next = new Result();
            play(at, next);
            if (next.found && next.cost < out.cost) {
                out = next;
            }
        }
        still = new boolean[n];
        for (double edge : PINS) {
            Draft pinned = at.copy();
            int count = 0;
            for (int t = 0; t < n; t++) {
                double d = Math.abs(wrap(at.yaw[t] - (t == 0 ? origin.yaw : at.yaw[t - 1])));
                still[t] = d < edge;
                count += still[t] && d > VISIBLE ? 1 : 0;
            }
            if (count == 0) {
                continue;
            }
            refine(pinned, LAST, SHARP_STEPS, NONE);
            Result next = new Result();
            play(pinned, next);
            if (next.found && next.cost < out.cost) {
                out = next;
                at = pinned;
            }
        }
        still = null;
        soft = SOFT;
        return out;
    }

    private FastPlayer[] play(Draft at, Result out) {
        out.keys = new int[n];
        out.yaws = new float[n];
        for (int t = 0; t < n; t++) {
            out.keys[t] = routeKeys[t] & ~PlanCalmModel.MOVES | PlanCalmModel.SETS[at.set[t]];
            out.yaws[t] = (float) at.yaw[t];
        }
        FastPlayer[] played = play(out.keys, out.yaws);
        out.found = played[n] != null && goal.reached(played[n]) && model.breaks(played) == 0;
        out.cost = out.found ? rate(origin.yaw, out.yaws) : NONE;
        return played;
    }

    private void offer(Result result, AtomicReference<Result> lead) {
        if (!best.found || result.cost < best.cost) {
            best = result;
        }
        landed.add(result);
        result.seconds = (System.nanoTime() - began) / 1.0e9;
        for (Result known = lead.get(); known == null || result.cost < known.cost; known = lead.get()) {
            result.before = known;
            if (lead.compareAndSet(known, result)) {
                break;
            }
        }
    }

    public static double rate(float from, float[] yaws) {
        double before = from;
        double out = WATCH * TurnSmooth.watch(from, yaws);
        for (float yaw : yaws) {
            double d = Math.abs(wrap(yaw - before));
            out += d + steep(d);
            before = yaw;
        }
        return out;
    }
}
