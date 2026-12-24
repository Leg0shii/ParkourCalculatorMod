package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.TurnSmooth;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;
import de.legoshi.parkourcalc.core.fastsim.WaveYaw;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

public final class PlanCalm {

    public static final class Config {
        public long nanos = 1_500_000_000L;
        LongSupplier clock = System::nanoTime;
        boolean judged = JUDGED;
        public int threads = 1;
        public int runs = 1000;
        public int rounds = 400;
        public long seed;
        public double warmth = 25.0;
        public boolean joins;
        public boolean tracks = TRACKED;
        public int viaTick;
        public double[] via;
        public Predicate<Result> mend;
        public double worth;
        public double steep = Double.POSITIVE_INFINITY;
        public BooleanSupplier cancelled = () -> false;
        double[] motion;
        double after = Double.NaN;
        int[] draftKeys;
        float[] draftYaws;
        public boolean flickOnly;
        List<Result> hints = Collections.emptyList();
        List<Result> shorts;
        RouteShelf shelf;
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
        final AtomicBoolean combed = new AtomicBoolean();
        boolean[][] keeps;
    }

    private static final double[] SET_COST = {0, 0, 0, 0.9, 0.9, 1.2, 1.2, 1.2, 0.9};
    private static final double SWAP = 3.0;
    private static final double SOFT = 1.0;
    private static final double MOST_HARD = 1.0e3;
    private static final double[] SHARP = {0.2, 0.04};
    private static final int SHARP_STEPS = 30;
    static final double STYLE = 30.0;
    private static final boolean JUDGED = RouteStyle.ON && Boolean.parseBoolean(System.getProperty("pkc.calm.judged", "false"));
    static final double KNEE = 45.0;
    static final double STEEP = 0.1;
    static final double BAR = 58.0;
    static final double CROWD = Double.parseDouble(System.getProperty("pkc.route.crowd", "0.005"));
    static final int CROWD_TICKS = Integer.getInteger("pkc.route.crowdTicks", 5);
    static final double CROWD_EASE = Double.parseDouble(System.getProperty("pkc.route.crowdEase", "60"));
    static final double WILD = 2.0;
    private static final double PRICE = 1.0e4;
    private static final double LAST_PRICE = 1.0e5;
    private static final double TIGHT_PRICE = 1.0e6;
    private static final double WATCH = Double.parseDouble(System.getProperty("pkc.route.watchWorth", "30"));
    private static final double CLOSE = 1.0e-3;
    private static final double KEPT = 1.0e-5;
    private static final double HOPELESS = 1.0e-2;
    private static final int MENDS = 6;
    private static final int LAND_TURNS = 6;
    static final double WARM = 12.0;
    static final double FLICK = 60.0;
    private static final int COLD = 1;
    private static final int SWEEPS = 8;
    private static final double HARD_PRICE = 1.0e7;
    private static final double ENOUGH = 0.35;
    private static final int STALE = 6;
    private static final int JOIN = 3;
    private static final int QUICK_ROUNDS = 100;
    private static final double MIX = 0.3;
    private static final double FLIP = 0.1;
    private static final double STEADY = Double.parseDouble(System.getProperty("pkc.route.calmSteady", "0.2"));
    private static final int LONGEST = 18;
    private static final double RUN = 0.15;
    private static final double AT_EDGE = 0.3;
    private static final double AT_TURN = 0.4;
    private static final int WINDOW = 6;
    private static final double WORTH_IT = 0.2;
    static final double NONE = 1.0e18;
    private static final double[] STIFFS = {1.0e4, 1.0e5, 1.0e6, 1.0e7, 1.0e8, 1.0e9, 1.0e10};
    private static final double[][] QUICKS = {{1.0e5, 1.0e7}, {1.0e6, 1.0e8}, {1.0e7, 1.0e9}};
    private static final int TRUST = 4;
    private static final int ROUGH_STEPS = 6;
    private static final double[] LAST = {1.0e7, 1.0e8, 1.0e9, 1.0e10};
    private static final double[] HARDEST = {1.0e7, 1.0e8, 1.0e9, 1.0e10, 1.0e11, 1.0e12};

    private final FastWorld world;
    private final FastWorld[] worlds;
    private final FastPlayer origin;
    private final WaveSearch.Goal goal;
    private final double[] goalRect;
    private final Config config;
    private final long began;
    private int[] routeKeys;
    private float[] routeYaws;
    private PlanCalmModel model;
    private boolean endsFast;
    private PlanKeysNewton newton;
    private PlanKeysChain chain;
    private PlanKeysRelax relax;
    private int n;
    private Result best = new Result();
    private RouteLook look;
    private int landings;
    private AtomicReference<Island> isles;
    private Island isle;
    private double lastPrice = LAST_PRICE;
    private long drafts;
    private final StringBuilder misses = new StringBuilder();
    private int tried;
    private int corners;
    private int crossed;
    private boolean crosses;
    private boolean quick;
    private double[] stiffs = STIFFS;
    private double[] last = LAST;
    private double[] quicks = QUICKS[0];
    private AtomicIntegerArray fate;
    private AtomicReference<Result> near;
    private List<Result> faces;
    private AtomicLong calmAt;
    private int firm;
    private double soft = SOFT;
    private boolean[] still;
    private static final double[] PINS = {0.15, 0.4, 1.0, 2.0};
    private static final double VISIBLE = 0.05;
    static final double PIN = 1.0e3;
    private double patience;
    private Result given;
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
        began = config.clock.getAsLong();
    }

    public static Result solve(FastWorld world, FastWorld[] worlds, FastPlayer origin, int[] keys, float[] yaws, WaveSearch.Goal goal,
                               double[] goalRect, Config config) {
        PlanCalm[] crew = new PlanCalm[Math.max(1, config.threads)];
        Thread[] threads = new Thread[crew.length];
        AtomicInteger seeds = new AtomicInteger();
        AtomicIntegerArray fate = new AtomicIntegerArray(2 * QUICKS.length);
        AtomicReference<Island> isles = new AtomicReference<Island>(new Island());
        AtomicReference<Result> lead = new AtomicReference<Result>();
        AtomicReference<Result> near = new AtomicReference<Result>();
        List<Result> faces = new ArrayList<Result>();
        AtomicLong calmAt = new AtomicLong();
        Result given = new Result();
        given.keys = keys;
        given.yaws = yaws;
        for (int i = 0; i < crew.length; i++) {
            PlanCalm calm = new PlanCalm(world, worlds, origin, goal, goalRect, config);
            calm.isles = isles;
            calm.fate = fate;
            calm.near = near;
            calm.calmAt = calmAt;
            calm.faces = faces;
            calm.given = given;
            crew[i] = calm;
            if (i > 0) {
                threads[i] = new Thread(() -> calm.run(keys, yaws, seeds, lead), "pkc-route-calm-" + i);
                threads[i].setDaemon(true);
                threads[i].start();
            }
        }
        try {
            crew[0].run(keys, yaws, seeds, lead);
        } finally {
            await(threads);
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
        best.note = crew[0].note + String.format(Locale.ROOT, "%d of %d seeds land, %d of %d corners%s", landings, tried, crew[0].crossed, crew[0].corners,
                crew[0].misses.length() == 0 ? "" : ", breaks" + crew[0].misses);
        return best;
    }

    private static void await(Thread[] threads) {
        boolean interrupted = false;
        for (Thread thread : threads) {
            while (thread != null && thread.isAlive()) {
                try {
                    thread.join();
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static final long SETTLE_NANOS = 2_000_000_000L;

    private boolean spent() {
        long now = config.clock.getAsLong();
        return now - began > config.nanos || config.cancelled.getAsBoolean() || config.flickOnly && calmAt.get() != 0L && now - calmAt.get() > SETTLE_NANOS;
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
        model.motion = config.motion;
        model.viaTick = config.viaTick;
        model.via = config.via;
        look = RouteLook.WORTH > 0.0 ? RouteLook.along(trace) : null;
        if (!model.gap.isEmpty()) {
            note = "not covered: " + model.gap + ", ";
            return;
        }
        model.joins = config.joins;
        endsFast = endsFast();
        newton = new PlanKeysNewton(model, origin.yaw);
        newton.after = config.after;
        newton.styled = styled;
        chain = new PlanKeysChain(model, origin.yaw, SWAP);
        ramp = new PlanKeysRamp(model, true);
        relax = new PlanKeysRelax(model, newton);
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
        double hard = Math.max(1.0, Math.min(MOST_HARD, check.total / config.steep));
        stiffs = harder(STIFFS, hard);
        last = harder(LAST, hard);
        if (config.draftKeys != null) {
            join(lead);
            return;
        }
        for (int seed = seeds.getAndIncrement(); seed < config.runs && !spent(); seed = seeds.getAndIncrement()) {
            isle = isles.get();
            if (isle.stale.get() >= STALE && isles.compareAndSet(isle, isle.next())) {
                isle = isles.get();
            }
            model.forget();
            model.freeze(place);
            tried++;
            startYaws = sided(seed);
            Result known = isle.lead.get();
            boolean again = seed >= COLD && seed % 2 != 0 && known != null;
            if (known != null && seed >= SWEEPS && known.swept.compareAndSet(false, true)) {
                sweep(known, new Random(31L * (config.seed + seed) + 5L), lead);
                continue;
            }
            quick = seed < config.threads;
            crosses = seed % 2 == 0;
            patience = 1.0 + Math.min(MOST_PATIENCE, seed / PATIENCE);
            Random random = new Random(31L * (config.seed + seed) + 5L);
            boolean faced = FACED && config.nanos >= FACE_NANOS && seed % 4 != 3 && flicks(seed, lead.get());
            keeping = false;
            hinted = faced || !config.hints.isEmpty() && seed % 4 != 3;
            firm = hinted ? 1 + random.nextInt(2) : firmness(seed);
            quicks = harder(QUICKS[firm], hard);
            boolean stern = hinted || firm == QUICKS.length - 1;
            lastPrice = Math.max(config.worth * check.total, stern ? HARD_PRICE : seed >= COLD && lead.get() == null ? TIGHT_PRICE : LAST_PRICE);
            fate.incrementAndGet(firm);
            Result route = null;
            if (hinted) {
                Result close = near.get();
                Result top = lead.get() == null ? given : lead.get();
                if (COMBED && top.combed.compareAndSet(false, true)) {
                    keeping = true;
                    lastPrice = Math.max(config.worth * check.total, KEEP_PRICE);
                    Draft now = resume(top);
                    refine(now, KEEPING, 20, NONE);
                    double was = now.worth(lastPrice);
                    now = comb(now, random, KEEPING, 12);
                    if (now.worth(lastPrice) < was - WORTH_IT) {
                        land(now, lead);
                    }
                    continue;
                }
                lastPrice = Math.max(config.worth * check.total, HARD_PRICE);
                if (close != null && close.swept.compareAndSet(false, true)) {
                    sweep(close, random, lead);
                    continue;
                }
                route = close != null && random.nextDouble() < NEARLY ? close : faced ? face(random) : config.hints.get(seed % config.hints.size());
                again = false;
                keeping = top != given && random.nextDouble() < KEEP_SHARE;
                if (keeping) {
                    route = top;
                    quicks = KEEPING;
                    lastPrice = Math.max(config.worth * check.total, KEEP_PRICE);
                }
            }
            if (route == null && stern && seed % 2 != 0 && known == null) {
                route = new Result();
                route.keys = routeKeys;
                route.yaws = startYaws;
            }
            if (route == null && PLAIN > 0 && seed % PLAIN == 1) {
                plain(random, place);
                again = false;
            }
            anneal(random, again ? known : route, lead);
        }
    }

    private static final double LANDS = 2.0e-4;
    private static final double DUAL_BENT = 0.5;
    private static final double DUAL_ROOM = 0.05;
    private static final double[] DUAL_START = {1.0e7, 1.0e8, 1.0e9, 1.0e10};
    private static final double DUAL_NEARLY = 0.003;
    private static final double[][] DUAL_EASES = {{1.0e6, 1.0e7, 1.0e8, 1.0e9, 1.0e10}, {1.0e5, 1.0e6, 1.0e7, 1.0e8, 1.0e9, 1.0e10}, STIFFS};
    private boolean styled;

    private String worst(Draft at) {
        StringBuilder out = new StringBuilder();
        for (int k = 0; k < model.count; k++) {
            if (at.path.miss[k] > 1.0e-3) {
                out.append(String.format(Locale.ROOT, " [%d t%d %s %+.0f %.3f]", model.kind[k], model.tick[k], model.axis[k] == 0 ? "x" : "z", model.sign[k], at.path.miss[k]));
            }
        }
        return out.toString();
    }

    private static final double PROMISING = Double.parseDouble(System.getProperty("pkc.dual.promising", "1.4"));

    private Draft firmed(Draft from, double known) {
        Draft best = from.copy();
        refine(best, DUAL_START, 20, NONE);
        if (best.worth(lastPrice) > PROMISING * known) {
            return best;
        }
        for (int i = 0; i < DUAL_EASES.length && best.path.missed < DUAL_NEARLY; i++) {
            Draft next = best.copy();
            refine(next, DUAL_EASES[i], 20, NONE);
            if (next.worth(lastPrice) < best.worth(lastPrice) - 1.0) {
                best = next;
            }
        }
        return best;
    }

    private static final int POOL = Integer.getInteger("pkc.dual.pool", 12);
    private static final double NOISE = Double.parseDouble(System.getProperty("pkc.dual.noise", "30"));
    private static final double LEANS = Double.parseDouble(System.getProperty("pkc.dual.leans", "0.4"));
    private static final int FLIPS = Integer.getInteger("pkc.dual.flipTicks", 6);
    private static final int WORN = 4;
    private static final double LOST = 0.04;
    private static final double AGES = 0.05;
    private static final double WILDER = Double.parseDouble(System.getProperty("pkc.dual.wilder", "3"));
    private static final double UNLANDED = 1.0e6;
    private static final int LONG_POOL = Integer.getInteger("pkc.dual.longPool", 3);
    private static final int MARGIN = Integer.getInteger("pkc.dual.margin", 8);
    private static final double[] HELD = java.util.Arrays.stream(System.getProperty("pkc.dual.held", "1e8,1e9,1e10,1e11").split(",")).mapToDouble(Double::parseDouble).toArray();
    private static final double[][] HARDER = {{1.0e9, 1.0e10, 1.0e11}, {1.0e11, 1.0e12}};
    private static final int LIMITED = Integer.getInteger("pkc.dual.limited", 90);
    private static final double WIDE = Double.parseDouble(System.getProperty("pkc.dual.wide", "30"));
    private static final int FROM_ONE = Integer.getInteger("pkc.dual.fromOne", 4);

    private PlanKeysDual dual;
    private Random random;

    final class Site {
        private final double[][] place;
        private final PlanCalmModel.Rows rows;
        private final List<Draft> pool = new ArrayList<Draft>();
        private final java.util.Set<List<Integer>> met = new java.util.HashSet<List<Integer>>();
        private double[] sure;
        private boolean limited;
        private Draft calmest;
        private Draft landedFrom;
        final String name;
        int steps;
        int repeats;
        double stale;
        int landed;
        double room;
        String told = "";

        private Site(String name, double[][] place) {
            this.name = name;
            this.place = place;
            rows = model.rows();
        }

        private void add(Draft next) {
            pool.add(next);
            if (next.path.missed < LANDS && (calmest == null || next.total < calmest.total)) {
                calmest = next;
            }
        }

        String look() {
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < Math.min(3, pool.size()); i++) {
                Draft one = pool.get(i);
                model.rows(rows);
                judge(one);
                out.append(String.format(Locale.ROOT, " {%.1f + %.5f%s}", one.total / STYLE, one.path.missed, worst(one)));
            }
            return out.toString();
        }

        double hope() {
            double out = Double.MAX_VALUE;
            for (Draft one : pool) {
                out = Math.min(out, rank(one));
            }
            return out / STYLE;
        }

        boolean lost() {
            double least = Double.MAX_VALUE;
            for (Draft one : pool) {
                least = Math.min(least, one.path.missed);
            }
            return least > LOST;
        }

        double calmest() {
            return calmest == null || calmest == landedFrom ? Double.MAX_VALUE : calmest.total / STYLE;
        }

        Result land() {
            landedFrom = calmest;
            model.rows(rows);
            AtomicReference<Result> out = new AtomicReference<Result>();
            soft = SOFT;
            fixed = true;
            boolean lands = PlanCalm.this.land(calmest.copy(), out);
            fixed = false;
            if (!lands) {
                model.forget();
                model.rows(rows);
                PlanCalm.this.land(calmest.copy(), out);
            }
            soft = SOFT;
            still = null;
            model.forget();
            model.freeze(place);
            landed += out.get() == null ? 0 : 1;
            told = misses.length() > 200 ? misses.substring(misses.length() - 200) : misses.toString();
            return out.get();
        }

        void wander(int rounds) {
            model.rows(rows);
            java.util.Comparator<Draft> order = (a, b) -> Double.compare(rank(a), rank(b));
            for (int round = 0; round < rounds && !config.cancelled.getAsBoolean(); round++) {
                java.util.Collections.sort(pool, order);
                while (pool.size() > (n > LIMITED ? LONG_POOL : POOL)) {
                    pool.remove(pool.size() - 1);
                }
                Draft from = pool.get((int) (pool.size() * random.nextDouble() * random.nextDouble()));
                boolean whole = random.nextDouble() * n < WIDE;
                if (whole) {
                    dual.whole();
                } else {
                    window(from);
                }
                Draft firm = from.copy();
                refine(firm, new double[]{1.0e6}, 20, NONE);
                dual.around(firm.path);
                dual.prices(firm.path, 1.0e6);
                double[] own = dual.prices();
                if (!limited) {
                    limited = true;
                    if (n <= LIMITED) {
                        dual.begin(firm.path);
                        dual.limit(DUAL_ROOM);
                        room = dual.room;
                        sure = dual.sure;
                    }
                }
                dual.sure = sure;
                if (from.path.missed > LANDS) {
                    double sum = 0.0;
                    double[] local = new double[model.count];
                    for (int k = 0; k < model.count; k++) {
                        local[k] = Math.max(0.0, from.path.miss[k]);
                        sum += local[k];
                    }
                    for (int k = 0; k < model.count; k++) {
                        local[k] = local[k] / sum + (sure == null ? 0.0 : 0.3 * sure[k]);
                    }
                    dual.sure = local;
                }
                for (int i = 0; i < FROM_ONE && !config.cancelled.getAsBoolean(); i++) {
                    steps++;
                    dual.begin(firm.path);
                    dual.prices(own);
                    if (whole) {
                        dual.whole();
                    } else {
                        dual.window(windowFrom, windowUntil, firm.yaw, firm.set);
                    }
                    dual.noise(random, NOISE * (1.0 + WILDER * stale) * random.nextDouble() * random.nextDouble());
                    if (random.nextDouble() < LEANS) {
                        dual.leans(random);
                    } else {
                        dual.upright();
                    }
                    dual.around(Math.pow(10.0, 1.0 + 3.0 * random.nextDouble()), DUAL_BENT, 0.0, 0.0, Math.pow(10.0, 3.5 + 2.0 * random.nextDouble()));
                    List<Integer> sets = new ArrayList<Integer>();
                    for (int s : dual.set) {
                        sets.add(s);
                    }
                    boolean known = !met.add(sets);
                    stale += AGES * ((known ? 1.0 : 0.0) - stale);
                    if (known) {
                        repeats++;
                        continue;
                    }
                    Draft next = new Draft();
                    System.arraycopy(dual.yaw, 0, next.yaw, 0, n);
                    System.arraycopy(dual.set, 0, next.set, 0, n);
                    next.way = dual.way.clone();
                    drafts++;
                    add(firmed(next, pool.get(0).worth(lastPrice)));
                }
                newton.window(0, n);
            }
        }

        private double rank(Draft one) {
            return one.worth(lastPrice) + (n > LIMITED && one.path.missed >= LANDS ? UNLANDED * (1.0 + one.path.missed) : 0.0);
        }

        private void window(Draft at) {
            double sum = 0.0;
            int spot = 0;
            double before = origin.yaw;
            double last = 0.0;
            for (int t = 0; t < n; t++) {
                double d = wrap(at.yaw[t] - before);
                before = at.yaw[t];
                double now = 0.3 + Math.abs(d) + Math.abs(d - last);
                last = d;
                sum += now;
                spot = random.nextDouble() * sum < now ? t : spot;
            }
            int wide = 8 + random.nextInt(32);
            int first = Math.max(0, spot - random.nextInt(wide));
            windowFrom = first;
            windowUntil = Math.min(n, first + wide);
            newton.window(n <= LIMITED ? 0 : Math.max(0, first - MARGIN), n <= LIMITED ? n : Math.min(n, windowUntil + MARGIN));
        }

        private int windowFrom;
        private int windowUntil;

        Site flip() {
            model.rows(rows);
            Draft from = pool.get((int) (pool.size() * random.nextDouble() * random.nextDouble())).copy();
            refine(from, new double[]{1.0e6}, 20, NONE);
            double sum = 0.0;
            int spot = -1;
            for (int k = 0; k < model.count; k++) {
                double now = from.path.miss[k];
                if (now > 0.0 && model.kind[k] == PlanCalmModel.PLACE && !Double.isNaN(model.rest[k])) {
                    sum += now;
                    spot = random.nextDouble() * sum < now ? k : spot;
                }
            }
            if (spot < 0) {
                return null;
            }
            model.ban = new double[]{model.axis[spot], model.sign[spot], model.rest[spot], model.tick[spot], FLIPS};
            Site out = site(name + "/" + model.tick[spot], from.path.place, from);
            model.ban = null;
            return out;
        }

        Site spread() {
            model.rows(rows);
            if (n > LIMITED) {
                Draft best = calmest == null ? pool.get(0) : calmest;
                judge(best);
                return site(name + "+", best.path.place, best);
            }
            Draft from = pool.get(random.nextInt(pool.size())).copy();
            refine(from, new double[]{Math.pow(10.0, 3.5 + 3.0 * random.nextDouble())}, 20, NONE);
            return site(name + "+", from.path.place, from);
        }
    }

    private final List<PlanCalmModel.Rows> seen = new ArrayList<PlanCalmModel.Rows>();

    private Site site(String name, double[][] at, Draft from) {
        double[][] place = {at[0].clone(), at[1].clone()};
        model.freeze(place);
        if (model.trapped) {
            return null;
        }
        for (PlanCalmModel.Rows known : seen) {
            if (model.same(known)) {
                return null;
            }
        }
        Site out = new Site(name, place);
        seen.add(out.rows);
        Draft next = from.copy();
        next.way = null;
        if (n > LIMITED) {
            Draft held = next.copy();
            double enough = newton.enough;
            newton.enough = 1.0e-4;
            for (double stiff : HELD) {
                Draft more = held.copy();
                refine(more, new double[]{stiff}, 40, NONE);
                held = more;
                if (more.path.missed < LANDS) {
                    out.add(more);
                }
            }
            newton.enough = enough;
        }
        Draft firm = firmed(next, Double.MAX_VALUE);
        for (double[] harder : HARDER) {
            if (firm.path.missed < LANDS) {
                break;
            }
            out.add(firm);
            firm = next.copy();
            refine(firm, harder, 20, NONE);
        }
        out.add(firm);
        if (firm.path.missed >= LANDS) {
            judge(next);
            out.add(next);
        }
        return out;
    }

    static PlanCalm walker(FastWorld world, FastWorld[] worlds, FastPlayer origin, WaveSearch.Goal goal, double[] goalRect, Config config,
                           FastPlayer[] trace, int[] keys, float[] yaws, boolean loose) {
        PlanCalm out = new PlanCalm(world, worlds, origin, goal, goalRect, config);
        return out.sets(trace, keys, yaws, loose) ? out : null;
    }

    private boolean sets(FastPlayer[] trace, int[] keys, float[] yaws, boolean loose) {
        routeKeys = keys;
        routeYaws = yaws;
        n = keys.length;
        fate = new AtomicIntegerArray(2 * QUICKS.length);
        isle = new Island();
        near = new AtomicReference<Result>();
        calmAt = new AtomicLong();
        model = new PlanCalmModel(world, worlds, trace, keys, yaws, goalRect, null, loose);
        model.motion = config.motion;
        model.viaTick = config.viaTick;
        model.via = config.via;
        if (!model.gap.isEmpty()) {
            return false;
        }
        newton = new PlanKeysNewton(model, origin.yaw);
        styled = true;
        newton.styled = true;
        chain = new PlanKeysChain(model, origin.yaw, SWAP);
        ramp = new PlanKeysRamp(model, true);
        relax = new PlanKeysRelax(model, newton);
        stiffs = STIFFS;
        last = LAST;
        lastPrice = LAST_PRICE;
        quicks = QUICKS[0];
        random = new Random(config.seed + 17);
        placed = new double[2][n + 1];
        for (int t = 0; t <= n; t++) {
            placed[0][t] = trace[t].posX;
            placed[1][t] = trace[t].posZ;
        }
        model.freeze(placed);
        if (!loose) {
            Draft check = first();
            judge(check);
            model.learn(trace, check.path);
        }
        dual = new PlanKeysDual(model, origin.yaw, SWAP, SET_COST, SOFT);
        return true;
    }

    private double[][] placed;
    private boolean fixed;

    Site site(String name) {
        return site(name, placed, first());
    }

    private static double[] harder(double[] stiffs, double hard) {
        double[] out = stiffs.clone();
        for (int i = 0; i < out.length; i++) {
            out[i] *= hard;
        }
        return out;
    }

    private static final boolean FACED = !"false".equals(System.getProperty("pkc.calm.faced"));
    private static final long FACE_NANOS = 1_000_000_000L;
    private static final int FACE_ROUNDS = 30;
    private static final double[] FACE_TURNS = {60.0, 60.0, 60.0, 75.0};
    private PlanFacings facings;

    private static final double SHAKEN = 2.0e-4;
    private static final int SHAKES = 200;
    private static final double SHAKE = 0.008;

    private Result tracked(Draft least, Result missed) {
        Result out = new Result();
        float[] yaws = missed.yaws.clone();
        model.track(yaws, least.set, least.path, 0);
        judged(least, missed.keys, yaws, out);
        return out.found ? out : missed;
    }

    private Result shake(Draft least, Result missed) {
        for (int i = 0; i < SHAKES; i++) {
            Draft next = least.copy();
            double wide = SHAKE * (1 + i % 3);
            for (int t = 0; t < n; t++) {
                next.yaw[t] += wide * (shaker.nextDouble() - 0.5);
            }
            Result out = new Result();
            play(next, out);
            if (out.found) {
                return out;
            }
        }
        return missed;
    }

    private final Random shaker = new Random(11L);
    private static final boolean TRACKED = !"false".equals(System.getProperty("pkc.route.calmTracked"));
    private static final double NEARLY = 0.5;
    private static final boolean SIDES = !"false".equals(System.getProperty("pkc.calm.sides"));
    private static final float BACKWARD = 179.5F;
    private float[] startYaws;
    private static final double FRESH = 0.97;

    private void nearly(Draft least) {
        double value = value(least);
        for (Result known = near.get(); known == null || value < known.cost - WORTH_IT; known = near.get()) {
            Result next = result(least);
            next.cost = value;
            next.swept.set(known != null && value > FRESH * known.cost && known.swept.get());
            if (near.compareAndSet(known, next)) {
                return;
            }
        }
    }

    private Draft resume(Result from) {
        Draft now = draft(from.keys, from.yaws);
        if (!hinted || from.keeps == null) {
            settle(now);
            return now;
        }
        model.held = from.keeps;
        judge(now);
        model.freeze(now.path.place);
        model.firm();
        model.hold(now.path, from.keeps);
        judge(now);
        return now;
    }

    private Result result(Draft from) {
        Result out = new Result();
        out.keeps = from.path == null ? null : new boolean[][]{from.path.keeps[0].clone(), from.path.keeps[1].clone()};
        out.keys = new int[n];
        out.yaws = new float[n];
        for (int t = 0; t < n; t++) {
            out.keys[t] = PlanCalmModel.SETS[from.set[t]];
            out.yaws[t] = (float) from.yaw[t];
        }
        return out;
    }

    private static final int FACE_AFTER = 8;
    private static final int PLAIN = Integer.getInteger("pkc.route.calmPlain", 4);
    private static final int PLAIN_LOOKS = Integer.getInteger("pkc.route.calmPlainLooks", 24);
    private static final int PLAIN_TURNS = Integer.getInteger("pkc.route.calmPlainTurns", 4);
    private Draft plain;

    private void plain(Random random, double[][] place) {
        plain = null;
        double least = NONE;
        for (int look = 0; look < PLAIN_LOOKS && !spent(); look++) {
            Draft next = draft(routeKeys, startYaws);
            int set = 0;
            for (int t = 0; t < n; t++) {
                boolean leaps = (routeKeys[t] & FastMovement.JUMP) != 0;
                if (t == 0 || (routeKeys[t - 1] & FastMovement.JUMP) != 0) {
                    set = Math.max(0, random.nextInt(4) - 1);
                }
                if (next.set[t] != PlanCalmModel.STILL) {
                    next.yaw[t] += PlanCalmModel.SIDE[next.set[t]] - (leaps ? 0.0 : PlanCalmModel.SIDE[set]);
                    next.set[t] = leaps ? 0 : set;
                }
            }
            model.freeze(place);
            if (look % 2 == 0) {
                model.loosen();
                refine(next, STIFFS, 20, NONE);
                model.freeze(next.path.place);
            }
            refine(next, STIFFS, 20, NONE);
            for (int turn = 0; turn < PLAIN_TURNS && next.path.missed >= CLOSE; turn++) {
                model.freeze(next.path.place);
                refine(next, STIFFS, 20, NONE);
            }
            if (next.worth(PRICE) < least) {
                least = next.worth(PRICE);
                plain = next;
            }
        }
        model.freeze(plain == null ? place : plain.path.place);
        if (plain != null) {
            judge(plain);
        }
    }

    private boolean hinted;

    private boolean flicks(int seed, Result known) {
        return seed >= (config.flickOnly ? 1 : FACE_AFTER) * config.threads && largest(origin.yaw, known == null ? routeYaws : known.yaws) > FLICK;
    }

    private Result face(Random random) {
        if (facings == null) {
            facings = new PlanFacings(model, origin.yaw);
        }
        int looks = 0;
        do {
            look(random);
            looks++;
        } while (!spent() && looks < FACE_LOOKS && faces.size() < FACE_POOL);
        Result best = null;
        synchronized (faces) {
            for (Result one : faces) {
                best = best == null || one.cost < best.cost ? one : best;
            }
            final Result taken = best;
            faces.removeIf(one -> one == taken || taken != null && Arrays.equals(one.keys, taken.keys));
        }
        return best;
    }

    private void look(Random random) {
        Draft own = first();
        PlanFacings.Follow follow = facings.follow(random, facings.thrusts(own.yaw, own.set), FACE_TURNS[random.nextInt(FACE_TURNS.length)]);
        int[] known = null;
        for (int round = 0; round < FACE_ROUNDS && !spent(); round++) {
            Draft next = new Draft();
            if (follow.step(next.yaw, next.set) > FACE_NEAR || Arrays.equals(known, next.set)) {
                continue;
            }
            known = next.set;
            refine(next, STIFFS, 20, NONE);
            Result out = result(next);
            out.cost = next.worth(PRICE);
            synchronized (faces) {
                faces.add(out);
            }
        }
    }

    private static final double LOW_PRICE = 1.0e6;
    private static final int FACE_LOOKS = 6;
    private static final int FACE_POOL = 60;
    private static final double FACE_NEAR = 1.0;

    private int firmness(int seed) {
        if (seed < config.threads) {
            return 0;
        }
        int best = 0;
        double most = 0.0;
        boolean none = true;
        for (int k = 0; k < QUICKS.length; k++) {
            none &= fate.get(QUICKS.length + k) == 0;
            double rate = (fate.get(QUICKS.length + k) + 1.0) / (fate.get(k) + 1.0);
            if (fate.get(k) < (k == 0 ? TRUST : TRUST / 2) || rate > ENOUGH) {
                return k;
            }
            if (rate > most) {
                most = rate;
                best = k;
            }
        }
        if (none) {
            best = QUICKS.length - 1;
        }
        return seed % 4 == 3 ? (seed / 4) % QUICKS.length : best;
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
            if (i + 1 < keys.length && goal.reached(p)) {
                return out;
            }
        }
        return out;
    }

    private static final class Island {
        final List<Result> landed = new CopyOnWriteArrayList<Result>();
        final AtomicReference<Result> lead = new AtomicReference<Result>();
        final AtomicInteger stale = new AtomicInteger();
        final List<Result> leads = new CopyOnWriteArrayList<Result>();

        Island next() {
            Island out = new Island();
            out.leads.addAll(leads);
            out.leads.add(lead.get());
            if (out.leads.size() >= JOIN) {
                for (Result old : out.leads) {
                    out.take(old);
                }
                out.leads.clear();
            }
            return out;
        }

        void take(Result result) {
            landed.add(result);
            for (Result known = lead.get(); known == null || result.cost < known.cost; known = lead.get()) {
                if (lead.compareAndSet(known, result)) {
                    stale.set(0);
                    return;
                }
            }
            stale.incrementAndGet();
        }
    }

    private final class Draft {
        double[] yaw = new double[n];
        int[] set = new int[n];
        PlanCalmModel.Path path;
        PlanCalmModel.Path spare;
        boolean[][] gates;
        double[] way;
        double total;

        Draft copy() {
            Draft out = spared == 0 ? new Draft() : spares[--spared];
            System.arraycopy(yaw, 0, out.yaw, 0, n);
            System.arraycopy(set, 0, out.set, 0, n);
            out.gates = gates;
            out.way = way;
            return out;
        }

        double worth(double price) {
            return total + price * Math.min(1.0, path.missed);
        }
    }

    private static final int SPARES = Integer.getInteger("pkc.calm.spares", 16);
    private final Draft[] spares = new Draft[SPARES];
    private int spared;
    private double[] turned = new double[0];

    private void drop(Draft out) {
        if (spared == SPARES) {
            return;
        }
        if (out.path != null) {
            out.spare = out.path;
            out.path = null;
        }
        out.gates = null;
        out.total = 0.0;
        spares[spared++] = out;
    }

    private void drop(Draft old, Draft now, Draft least, Draft safe, Draft kept) {
        if (old != least && old != safe && old != kept && (now.gates == null || now.gates != old.path.keeps)) {
            drop(old);
        }
    }

    private PlanCalmModel.Path path(Draft at) {
        PlanCalmModel.Path out = at.spare;
        if (out == null) {
            return model.new Path();
        }
        at.spare = null;
        Arrays.fill(out.miss, 0.0);
        return out;
    }

    private Draft first() {
        return draft(routeKeys, routeYaws);
    }

    private float[] sided(int seed) {
        float[] out = routeYaws.clone();
        float before = origin.yaw;
        for (int t = 0; t < n; t++) {
            if (SIDES && Math.abs(wrap(routeYaws[t] - before)) > BACKWARD) {
                out[t] = before + ((seed / 2 + seed / 4) % 2 == 0 ? -BACKWARD : BACKWARD);
            }
            before = routeYaws[t];
        }
        return out;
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

    static double steep(double d) {
        double over = Math.max(0.0, Math.abs(d) - KNEE);
        double wild = Math.max(0.0, Math.abs(d) - BAR);
        return STEEP * over * over + WILD * wild * wild;
    }

    static double crowd(double[] turns, int n) {
        double sum = 0.0;
        double out = 0.0;
        for (int t = 0; t < n + CROWD_TICKS - 1; t++) {
            sum += t < n ? Math.abs(turns[t]) : 0.0;
            sum -= t >= CROWD_TICKS ? Math.abs(turns[t - CROWD_TICKS]) : 0.0;
            double over = Math.max(0.0, sum - CROWD_EASE);
            out += over * over;
        }
        return CROWD * out;
    }

    private double softCost(double d) {
        return Math.sqrt(d * d + soft * soft) - soft + steep(d);
    }

    private double turns(double[] yaw) {
        double before = origin.yaw;
        double[] turned = scratch();
        double out = 0.0;
        for (int t = 0; t < n; t++) {
            double d = wrap(yaw[t] - before);
            out += still != null && still[t] ? PIN * d * d : softCost(d);
            turned[t] = d;
            before = yaw[t];
        }
        return out + crowd(turned, n) + EvenTurn.cost(turned, n) + (Double.isNaN(config.after) ? 0.0 : softCost(wrap(config.after - before)));
    }

    private double[] scratch() {
        if (turned.length != n) {
            turned = new double[n];
        }
        return turned;
    }

    private double watch(double[] yaw) {
        double[] turned = scratch();
        double before = origin.yaw;
        for (int t = 0; t < n; t++) {
            float now = (float) yaw[t];
            turned[t] = TurnSmooth.wrap(now - before);
            before = now;
        }
        return EvenTurn.watchOnce(turned);
    }

    private void judge(Draft at) {
        if (at.path == null) {
            at.path = path(at);
        }
        if (at.gates == null) {
            model.run(at.yaw, at.set, at.path);
        } else {
            relax.run(at.yaw, at.set, at.path, at.gates);
        }
        at.total = styled ? STYLE * RouteStyle.whole(origin.yaw, origin.turnRate, at.yaw, keysOf(at), at.path.place) : config.judged ? STYLE * RouteStyle.cost(origin.yaw, origin.turnRate, at.yaw, keysOf(at), at.path.place) + (model.joins && model.sprints(at.set) != endsFast ? PRICE : 0.0) : turns(at.yaw) + held(at) + WATCH * watch(at.yaw) + (look == null ? 0.0 : look.cost(at.yaw));
    }

    private int[] keysOf(Draft at) {
        int[] out = new int[n];
        for (int t = 0; t < n; t++) {
            out[t] = routeKeys[t] & ~PlanCalmModel.MOVES | PlanCalmModel.SETS[at.set[t]];
        }
        return out;
    }

    private boolean endsFast() {
        int[] set = new int[n];
        for (int t = 0; t < n; t++) {
            set[t] = PlanCalmModel.setOf(routeKeys[t]);
        }
        return model.sprints(set);
    }

    private double held(Draft at) {
        double out = model.joins && model.sprints(at.set) != endsFast ? PRICE : 0.0;
        for (int t = 0; t < n; t++) {
            out += SET_COST[at.set[t]] + (t > 0 && at.set[t] != at.set[t - 1] ? SWAP : 0.0);
        }
        return out;
    }

    private boolean refine(Draft at, double[] stiffs, int steps, double bar) {
        if (config.cancelled.getAsBoolean()) {
            judge(at);
            return false;
        }
        newton.way = at.way;
        if (!(at.gates == null ? newton.refine(at.yaw, at.set, stiffs, steps, bar, soft, still)
                : relax.refine(at.yaw, at.set, stiffs, steps, bar, soft, still, at.gates))) {
            if (at.path == null) {
                judge(at);
            }
            return false;
        }
        judge(at);
        return true;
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
        Draft now = resume(from);
        refine(now, hinted ? HARDEST : stiffs, 20, NONE);
        double begin = now.worth(lastPrice);
        if (hinted && COMBED) {
            now = comb(now, random, quicks, ROUGH_STEPS);
        }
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
                if (set == PlanCalmModel.STILL && model.leans(t)) {
                    continue;
                }
                next.yaw[t] += PlanCalmModel.SIDE[next.set[t]] - PlanCalmModel.SIDE[set];
                next.set[t] = set;
            }
            double bar = now.worth(lastPrice) - WORTH_IT;
            if (refine(next, quicks, ROUGH_STEPS, bar - held(next)) && next.worth(lastPrice) < bar) {
                now = next;
                since = 0;
            } else {
                drop(next);
            }
        }
        if (now.worth(lastPrice) < begin - 0.5 * WORTH_IT) {
            land(now, lead);
        }
    }

    private static final boolean COMBED = !"false".equals(System.getProperty("pkc.calm.comb"));
    private boolean keeping;
    private static final double KEEP_SHARE = 0.25;
    private static final double KEEP_WARM = 50.0;
    private static final double KEEP_SPAN = 1.5;
    private static final double ALMOST = 1.0e-4;
    private static final double MET = 5.0e-6;
    private static final double[] FIRMEST = {1.0e9, 1.0e10, 1.0e11, 1.0e12};
    private static final double[] KEEPING = {1.0e9, 1.0e11};
    private static final double KEEP_PRICE = 1.0e9;
    private static final int COMB = 3;
    private static final int PASSES = 8;
    private static final double COMB_TURN = 45.0;

    private Draft comb(Draft from, Random random, double[] stiffs, int steps) {
        Draft now = from;
        int sets = PlanCalmModel.SETS.length;
        int size = 1;
        for (int i = 0; i < COMB; i++) {
            size *= sets;
        }
        int[] order = new int[size];
        for (int i = 0; i < size; i++) {
            int j = random.nextInt(i + 1);
            order[i] = order[j];
            order[j] = i;
        }
        boolean gained = true;
        for (int pass = 0; pass < PASSES && gained && !spent(); pass++) {
            gained = false;
            List<Integer> firsts = new ArrayList<Integer>();
            for (int t = 0; t < n; t++) {
                if (Math.abs(wrap(now.yaw[t] - (t == 0 ? origin.yaw : now.yaw[t - 1]))) < COMB_TURN) {
                    continue;
                }
                for (int first = Math.max(0, t - COMB); first <= Math.min(n - COMB, t + 1); first++) {
                    if (!firsts.contains(first)) {
                        firsts.add(first);
                    }
                }
            }
            Collections.shuffle(firsts, random);
            for (int first : firsts) {
                for (int i = 0; i < size && !spent(); i++) {
                    Draft next = now.copy();
                    int code = order[i];
                    boolean differs = false;
                    for (int t = first; t < first + COMB; t++, code /= sets) {
                        int set = code % sets;
                        if (set == now.set[t] || set == PlanCalmModel.STILL && model.leans(t)) {
                            continue;
                        }
                        differs = true;
                        next.yaw[t] += PlanCalmModel.SIDE[now.set[t]] - PlanCalmModel.SIDE[set];
                        next.set[t] = set;
                    }
                    if (!differs) {
                        drop(next);
                        continue;
                    }
                    drafts++;
                    double bar = now.worth(lastPrice) - WORTH_IT;
                    if (refine(next, stiffs, steps, bar - held(next)) && next.worth(lastPrice) < bar) {
                        now = next;
                        gained = true;
                    } else {
                        drop(next);
                    }
                }
            }
        }
        return now;
    }

    private void settle(Draft at) {
        judge(at);
        model.freeze(at.path.place);
    }

    private Draft across(Draft now, double bar, double price, Random random) {
        double[][] place = PlanCalmCorner.across(model, now.path.place, random);
        if (place == null) {
            return null;
        }
        PlanCalmModel.Rows rows = model.rows();
        model.freeze(place);
        if (model.same(rows)) {
            model.rows(rows);
            return null;
        }
        corners++;
        Draft next = now.copy();
        drafts++;
        if (refine(next, quicks, PlanCalmCorner.STEPS, bar - held(next)) && next.worth(price) < bar) {
            return next;
        }
        drop(next);
        model.rows(rows);
        return null;
    }

    private void join(AtomicReference<Result> lead) {
        isle = isles.get();
        quicks = QUICKS[0];
        lastPrice = LAST_PRICE;
        Draft now = draft(config.draftKeys, config.draftYaws);
        settle(now);
        Draft kept = now.copy();
        for (int k = STIFFS.length; k >= 0; k -= 3) {
            now = kept.copy();
            if (k < STIFFS.length) {
                refine(now, Arrays.copyOfRange(STIFFS, k, STIFFS.length), 20, NONE);
            }
            if (now.path == null) {
                judge(now);
            }
            tried++;
            if (now.path.missed < CLOSE && land(now, lead) || spent()) {
                return;
            }
        }
    }

    private void moves(Draft now, Draft next, Random random) {
        int moves = 1 + random.nextInt(2);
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
                if (set == PlanCalmModel.STILL && model.leans(t)) {
                    continue;
                }
                next.yaw[t] += PlanCalmModel.SIDE[next.set[t]] - PlanCalmModel.SIDE[set] + push;
                next.set[t] = set;
            }
        }
    }

    private static final double RAMPS = Double.parseDouble(System.getProperty("pkc.calm.ramps", "0.03"));
    private static final int RAMP_LOOKS = Integer.getInteger("pkc.calm.rampLooks", 10);
    private PlanKeysRamp ramp;

    private boolean evened(Draft now, Draft next, double price, Random random) {
        Draft best = null;
        for (int look = 0; look < RAMP_LOOKS; look++) {
            Draft turned = now.copy();
            if (!ramp.lay(origin.yaw, PlanKeysRamp.roughest(origin.yaw, 0.0, now.yaw, 0, n, random), 0, n, turned.yaw, turned.set, now.path.thrust, random)) {
                drop(turned);
                continue;
            }
            judge(turned);
            boolean better = best == null || turned.worth(price) < best.worth(price);
            Draft worse = better ? best : turned;
            best = better ? turned : best;
            if (worse != null) {
                drop(worse);
            }
        }
        if (best == null) {
            return false;
        }
        double[] yaw = next.yaw;
        int[] set = next.set;
        next.yaw = best.yaw;
        next.set = best.set;
        best.yaw = yaw;
        best.set = set;
        drop(best);
        return true;
    }

    private boolean mixes(Draft now, Draft next, double price, Random random) {
        if (random.nextDouble() < RAMPS && evened(now, next, price, random)) {
            return true;
        }
        boolean mixed = random.nextDouble() < MIX && mix(next, random);
        if (!mixed && random.nextDouble() < HOLD) {
            if (random.nextDouble() < CHAIN) {
                rekey(next, random);
            } else {
                straighten(next, random);
            }
            mixed = true;
        }
        if (!mixed && random.nextDouble() < STEADY) {
            steady(next, random);
            mixed = true;
        }
        if (!mixed && random.nextDouble() < FLIP) {
            flip(next, random);
            mixed = true;
        }
        return mixed;
    }

    private void anneal(Random random, Result from, AtomicReference<Result> lead) {
        Draft now = from == null ? plain == null ? draft(routeKeys, startYaws) : plain : resume(from);
        plain = null;
        if (model.held != null) {
            model.held = null;
            judge(now);
        }
        double warmth = keeping ? KEEP_WARM * Math.pow(10.0, KEEP_SPAN * random.nextDouble()) : from == null ? config.warmth : Math.min(config.warmth, WARM);
        int rounds = quick ? Math.min(QUICK_ROUNDS, config.rounds) : (int) (config.rounds * patience * (from == null ? 1.0 : 2.0 / 3.0));
        Draft kept = now.copy();
        for (int k = keeping ? 5 : hinted ? 3 : 0; k < STIFFS.length; k += 3) {
            now = kept.copy();
            refine(now, Arrays.copyOfRange(stiffs, k, STIFFS.length), 20, NONE);
            if (now.path.missed < CLOSE) {
                break;
            }
        }
        if (now.path.missed >= CLOSE) {
            now = kept;
            judge(now);
        }
        if (!keeping && random.nextDouble() < KICK) {
            Draft kicked = now.copy();
            if (unwind(kicked, random)) {
                refine(kicked, quicks, 20, NONE);
                if (kicked.path.missed < KICKED) {
                    now = kicked;
                }
            }
        }
        Draft least = now;
        Draft safe = now.path.missed < CLOSE ? now : null;
        double low = keeping ? 0.1 * KEEP_PRICE : hinted ? LOW_PRICE : PRICE;
        for (int round = 0; round < rounds && !spent(); round++) {
            double done = (double) round / rounds;
            double heat = warmth * Math.pow(0.02, done);
            double price = low * Math.pow(lastPrice / low, done);
            if (crosses && random.nextDouble() < PlanCalmCorner.SHARE) {
                Draft over = across(now, now.worth(price) - heat * Math.log(1.0 - random.nextDouble()), price, random);
                if (over != null) {
                    crossed++;
                    now = over;
                    least = now.worth(lastPrice) < least.worth(lastPrice) ? now : least;
                    safe = now.path.missed < CLOSE && (safe == null || now.total < safe.total) ? now : safe;
                    continue;
                }
            }
            Draft next = now.copy();
            drafts++;
            if (!mixes(now, next, price, random)) {
                moves(now, next, random);
            }
            if (round % 50 == 49 && now.path.missed < CLOSE && !keeping) {
                model.freeze(now.path.place);
                judge(now);
            }
            next.gates = !quick && random.nextDouble() < PlanKeysRelax.SHARE ? now.path.keeps : null;
            double bar = now.worth(price) - heat * Math.log(1.0 - random.nextDouble());
            if (refine(next, quicks, ROUGH_STEPS, bar - held(next)) && next.worth(price) < bar) {
                Draft old = now;
                now = next;
                if (now.worth(lastPrice) < least.worth(lastPrice)) {
                    least = now;
                }
                if (now.path.missed < CLOSE && (safe == null || now.total < safe.total)) {
                    safe = now;
                }
                drop(old, now, least, safe, kept);
            } else {
                drop(next);
            }
        }
        if (!land(least.copy(), lead) && safe != null && safe != least) {
            land(safe.copy(), lead);
        }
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

    private void rekey(Draft next, Random random) {
        int size = 3 + (int) (random.nextDouble() * n * SPAN);
        int at = turnAt(next, random);
        int first = Math.max(0, at - random.nextInt(size));
        int until = Math.min(n, first + size);
        int sets = PlanCalmModel.STILL;
        double lean = 2.0 + 20.0 * random.nextDouble();
        double worth = Math.pow(10.0, 0.5 + 2.0 * random.nextDouble());
        double[] taste = new double[sets];
        for (int set = 0; set < sets; set++) {
            taste[set] = SET_COST[set] - Math.log(1.0 - random.nextDouble());
        }
        chain.rekey(next.yaw, next.set, first, until, lean, worth, taste, soft);
    }

    private static final double SPAN = 1.0;

    private void steady(Draft next, Random random) {
        int size = 2 + (int) (random.nextDouble() * random.nextDouble() * LONGEST);
        int first = random.nextInt(3) == 0 ? random.nextInt(n) : Math.max(0, turnAt(next, random) - random.nextInt(size));
        int until = Math.min(n, first + size);
        int set = random.nextInt(4) - 1;
        double before = first == 0 ? origin.yaw : next.yaw[first - 1];
        double after = until < n ? next.yaw[until] : before;
        int split = random.nextInt(3) > 0 ? until : first + random.nextInt(until - first + 1);
        for (int t = first; t < until; t++) {
            if (next.set[t] == PlanCalmModel.STILL) {
                continue;
            }
            next.set[t] = set < 0 ? next.set[t] : set;
            next.yaw[t] = t < split ? before : after;
        }
    }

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
        int size = isle.landed.size();
        if (size < 2) {
            return false;
        }
        Result other = isle.landed.get(random.nextInt(size));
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

    private boolean land(Draft least, AtomicReference<Result> lead) {
        judge(least);
        double came = least.path.missed;
        least.gates = null;
        if (least.path.missed < CLOSE) {
            if (!fixed) {
                model.freeze(least.path.place);
            }
            model.firm();
            model.hold(least.path);
        }
        int far = 0;
        int stale = 0;
        for (int turn = 0; turn < (n > LIMITED ? 4 * LAND_TURNS : LAND_TURNS) && !config.cancelled.getAsBoolean(); turn++) {
            refine(least, keeping || hinted && came < ALMOST ? FIRMEST : hinted ? HARDEST : last, 30, NONE);
            if (least.way != null && least.path.missed > MET) {
                least.way = null;
                refine(least, FIRMEST, 30, NONE);
            }
            if (turn == 0) {
                mend(least);
                if (hinted) {
                    hop(least);
                    nearly(least);
                }
                if (config.shorts != null) {
                    Result one = result(least);
                    one.cost = least.path.missed;
                    config.shorts.add(one);
                }
                if (least.path.missed > HOPELESS) {
                    misses.append(" x");
                    return false;
                }
            }
            Result landed = new Result();
            FastPlayer[] played = play(least, landed);
            if (!landed.found && hinted && least.path.missed < SHAKEN) {
                landed = shake(least, landed);
            }
            if (!landed.found && config.tracks && least.path.missed < CLOSE) {
                landed = tracked(least, landed);
            }
            if (landed.found) {
                landings++;
                fate.incrementAndGet(QUICKS.length + firm);
                offer(sharpen(least, landed), lead);
                return true;
            }
            if (n > LIMITED) {
                int broke = model.breaks(played);
                stale = broke == 0 || broke > far ? 0 : stale + 1;
                far = Math.max(far, broke);
                if (stale >= WORN) {
                    misses.append(' ').append(broke).append('s');
                    return false;
                }
            }
            model.learn(played, least.path);
            model.tighten(played, least.path);
            if (turn == (n > LIMITED ? 4 * LAND_TURNS : LAND_TURNS) - 1) {
                misses.append(' ').append(model.breaks(played)).append(least.path.missed < CLOSE ? "" : "x");
            }
        }
        return false;
    }

    private static final int HOPS = 4;
    private static final double HOP_FROM = 0.02;
    private static final double HOP_SPEED = 0.05;
    private static final double HOP_GAIN = 0.9;

    private double wild(Draft at) {
        return largest(origin.yaw, result(at).yaws);
    }

    static double largest(float from, float[] yaws) {
        double before = from;
        double out = 0.0;
        for (float yaw : yaws) {
            out = Math.max(out, Math.abs(wrap(yaw - before)));
            before = yaw;
        }
        return out;
    }

    private double value(Draft at) {
        return at.total + HARD_PRICE * Math.max(0.0, at.path.missed - KEPT);
    }

    private double hopped(Draft at) {
        return keeping ? at.total + KEEP_PRICE * Math.max(0.0, at.path.missed - KEPT) : value(at);
    }

    private void hop(Draft least) {
        if (least.path.missed > HOP_FROM || least.path.missed <= KEPT && wild(least) < BAR) {
            return;
        }
        boolean moved = false;
        for (int round = 0; round < HOPS && !spent(); round++) {
            Draft best = null;
            boolean[][] keeps = {least.path.keeps[0].clone(), least.path.keeps[1].clone()};
            for (int i = 0; i < 2; i++) {
                for (int t = 1; t < n && !spent(); t++) {
                    if (model.hit[i][t - 1] != 0 || Math.abs(model.speed(least.path, i, t)) > HOP_SPEED) {
                        continue;
                    }
                    Draft next = least.copy();
                    settle(least, keeps, i, t);
                    refine(next, keeping ? FIRMEST : HARDEST, 20, NONE);
                    if (hopped(next) < (best == null ? HOP_GAIN * hopped(least) : hopped(best))) {
                        best = next;
                    }
                }
            }
            if (best == null) {
                break;
            }
            moved = true;
            least.yaw = best.yaw;
            least.set = best.set;
            least.path = best.path;
            least.total = best.total;
            if (least.path.missed <= KEPT && wild(least) < BAR) {
                break;
            }
        }
        if (moved || model.held != null) {
            settle(least, new boolean[][]{least.path.keeps[0].clone(), least.path.keeps[1].clone()}, 0, -1);
            judge(least);
        }
    }

    private void settle(Draft at, boolean[][] keeps, int i, int t) {
        model.held = null;
        model.freeze(at.path.place);
        model.firm();
        if (t >= 0) {
            keeps[i][t] ^= true;
        }
        model.hold(at.path, keeps);
        if (t >= 0) {
            keeps[i][t] ^= true;
        }
    }

    private Result sharpen(Draft least, Result landed) {
        Draft at = least.copy();
        Result out = landed;
        for (double edge : SHARP) {
            soft = edge;
            refine(at, hinted ? FIRMEST : last, SHARP_STEPS, NONE);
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
            refine(pinned, hinted ? FIRMEST : last, SHARP_STEPS, NONE);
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

    private void mend(Draft least) {
        if (least.path.missed <= KEPT || least.path.missed > CLOSE) {
            return;
        }
        int worst = 0;
        for (int k = 1; k < model.count; k++) {
            worst = least.path.miss[k] > least.path.miss[worst] ? k : worst;
        }
        int tries = 0;
        for (int t = Math.min(n - 1, model.tick[worst]); t >= 0 && tries < MENDS; t--) {
            if (least.set[t] != PlanCalmModel.STILL) {
                continue;
            }
            tries++;
            double[] thrust = new double[2];
            double most = 0.0;
            Draft next = least.copy();
            for (int set = 0; set < PlanCalmModel.STILL; set++) {
                model.thrust(t, least.yaw[t], set, false, thrust);
                double helps = -model.sign[worst] * thrust[model.axis[worst]];
                if (helps > most) {
                    most = helps;
                    next.set[t] = set;
                }
            }
            refine(next, last, 30, NONE);
            if (next.path.missed <= KEPT) {
                least.yaw = next.yaw;
                least.set = next.set;
                judge(least);
                return;
            }
        }
    }

    private FastPlayer[] play(Draft at, Result out) {
        int[] keys = new int[n];
        float[] yaws = new float[n];
        for (int t = 0; t < n; t++) {
            keys[t] = routeKeys[t] & ~PlanCalmModel.MOVES | model.keysOf(t, at.set[t]);
            yaws[t] = (float) at.yaw[t];
        }
        return judged(at, keys, yaws, out);
    }

    private FastPlayer[] judged(Draft at, int[] keys, float[] yaws, Result out) {
        out.keys = keys;
        out.yaws = yaws;
        out.keeps = at.path == null ? null : new boolean[][]{at.path.keeps[0].clone(), at.path.keeps[1].clone()};
        FastPlayer[] played = play(out.keys, out.yaws);
        boolean whole = played[n] != null && model.breaks(played) == 0;
        out.found = whole && model.passesVia(played) && (goal.reached(played[n]) || config.mend != null && config.mend.test(out));
        out.cost = out.found ? (RouteStyle.ON ? STYLE * RouteTrend.score(origin, out.yaws, out.keys, played) : rate(origin.yaw, out.yaws, played)) + (Double.isNaN(config.after) ? 0.0 : wholeTurn(wrap(config.after - out.yaws[n - 1]))) : NONE;
        return played;
    }

    private void offer(Result result, AtomicReference<Result> lead) {
        if (!best.found || result.cost < best.cost) {
            best = result;
        }
        isle.take(result);
        if (config.shelf != null) {
            FastPlayer[] played = play(result.keys, result.yaws);
            config.shelf.put(result.keys, result.yaws, RouteTrend.score(origin, result.yaws, result.keys, played), RouteTrend.other(origin, result.yaws, result.keys, played), RouteShelf.way(played));
        }
        result.seconds = (config.clock.getAsLong() - began) / 1.0e9;
        for (Result known = lead.get(); known == null || result.cost < known.cost; known = lead.get()) {
            result.before = known;
            result.combed.set(known != null && result.cost > FRESH * known.cost && known.combed.get());
            if (lead.compareAndSet(known, result)) {
                if (config.flickOnly && largest(origin.yaw, result.yaws) <= FLICK) {
                    calmAt.set(config.clock.getAsLong());
                }
                break;
            }
        }
    }

    private static double wholeTurn(double d) {
        return Math.abs(d) + steep(Math.abs(d));
    }

    static double rate(FastWorld world, FastWorld[] worlds, FastPlayer origin, int[] keys, float[] yaws) {
        return RouteStyle.ON ? STYLE * RouteTrend.worth(world, worlds, origin, keys, yaws) : rate(origin.yaw, yaws, WaveYaw.trace(world, worlds, origin, keys, yaws));
    }

    static double rate(float from, float[] yaws, FastPlayer[] played) {
        return rate(from, yaws) + (RouteLook.WORTH > 0.0 ? RouteLook.along(played).cost(yaws) : 0.0);
    }

    public static double rate(float from, float[] yaws) {
        double before = from;
        double[] turned = new double[yaws.length];
        int at = 0;
        double out = WATCH * TurnSmooth.watch(from, yaws);
        for (float yaw : yaws) {
            double d = wrap(yaw - before);
            out += wholeTurn(d);
            turned[at++] = d;
            before = yaw;
        }
        return out + crowd(turned, at) + EvenTurn.cost(turned, at);
    }
}
