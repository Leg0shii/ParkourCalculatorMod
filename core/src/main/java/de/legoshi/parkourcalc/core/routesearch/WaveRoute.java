package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.fastsim.EvenTurns;
import de.legoshi.parkourcalc.core.fastsim.FacingTurn;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.LandRepair;
import de.legoshi.parkourcalc.core.fastsim.StandPatch;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.TurnSmooth;
import de.legoshi.parkourcalc.core.fastsim.TurnTrack;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;
import de.legoshi.parkourcalc.core.fastsim.WaveYaw;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

public final class WaveRoute {

    private static final int HOLD = 0;
    private static final int TURN = 1;
    private static final int LOCKED = 2;
    private static final long TURN_SEED = 7L;
    private static final int TURN_TRIES = 12000;
    private static final int TURN_RESTART = 500;
    private static final int TURN_MOVES = 3;
    private static final int TURN_PAIR = 3;
    private static final int[] TURN_STEPS = {1, 1, 2, 3, 5, 8, 20, 60, 150};
    private static final int TURN_CELLS = 300;
    private static final double TURN_DRIFT = 1.0e-3;
    private static final int LONG_TURNS = 72;
    private static final long LONG_TURN_WORK = 3_000_000L;
    private static final int MOVE_KEYS = FastMovement.W | FastMovement.S | FastMovement.A | FastMovement.D;
    private static final double EDGE = 1.0e-6;
    private static final double HEIGHT_SLACK = 0.01;
    private static final double UNRANKED = 1.0e6;
    private static final double[][] GUIDES = {
            {0.75, 8, 40_000, 1.0 / 64.0, 1.0 / 128.0},
            {1.0, 10, 80_000, 1.0 / 256.0, 1.0 / 512.0},
            {3.0, 16, 80_000, 1.0 / 64.0, 1.0 / 128.0}};
    private static final double GUIDE_CELL = 1.0 / 16.0;
    private static final long EVEN_NANOS = 2000L * 1_000_000L;
    private static final int EVEN_STEPS = 5;
    private static final double EVEN_WORTH = 0.98;
    private static final double EVEN_ENOUGH = 6.0;
    private static final long AGAIN_NANOS = 3000L * 1_000_000L;
    private static final int AGAIN_FROM = 10;
    private static final double AGAIN_ROUGH = 8.0;
    private static final long AGAIN_TICK_NANOS = 30_000_000L;
    private static final long BESIDE_STEADY_NANOS = 1_500_000_000L;
    private static final int LONGER_FROM = 4;
    private static final int SHELF = 5;
    private static final long TREND_NANOS = 1500L * 1_000_000L;
    private static final long SETTLE_NANOS = 500_000_000L;
    private static final long TRACK_NANOS = 12_000_000_000L;
    private static final long TRACK_QUICK_NANOS = 1500L * 1_000_000L;
    private static final long QUICK_NANOS = 2_000_000_000L;
    private static final int QUICK_CAP = 4000;
    private static final double GUIDE_SPECIAL_CELL = 1.0 / 32.0;
    private static final int LOOP_GAP = 4;
    private static final double LOOP_RADIUS = 0.5;
    private static final double LOOP_SPEED = 0.15;
    private static final int LOOP_TRIES = 48;
    private static final int LOOP_ROUNDS = 4;
    private static final long LOOP_TRY_NANOS = 2_000_000_000L;
    private static final long LOOP_NANOS = 6_000_000_000L;
    private static final double LOOP_SHARE = 0.3;

    private final FastWorld world;
    private final Checkpoint start;
    private final RouteGoal goal;
    private final InputRow template;
    private FastWorld[] worlds;
    private volatile WaveSearch search;
    private volatile TurnTrack.Config tracking;
    private double[][] guides = GUIDES;
    private int threads = Math.max(1, Runtime.getRuntime().availableProcessors());
    private int started = threads;
    private volatile int wide;
    private float came;
    private volatile boolean cancelled;
    private volatile long wrapUntil;
    private volatile long writeUntil;
    private static final long LAST_WRITE_NANOS = 400L * 1_000_000L;
    private volatile int depth;

    public WaveRoute(FastWorld world, Checkpoint start, RouteGoal goal, DistanceField field, InputRow template) {
        this.world = world;
        this.start = start;
        this.goal = goal;
        this.template = template;
    }

    public WaveRoute via(int tick, AABB region) {
        viaTick = tick;
        via = new double[]{region.min.x, region.max.x, region.min.z, region.max.z};
        return this;
    }

    public WaveRoute timeline(FastWorld[] worlds) {
        this.worlds = worlds;
        standKnown = false;
        return this;
    }

    public WaveRoute planned(PlanSearch search) {
        planned = search;
        return this;
    }

    private FastWorld worldAt(int tick) {
        if (worlds == null) {
            return world;
        }
        return worlds[Math.min(tick, worlds.length - 1)];
    }

    public void cancel() {
        wrapUp(0L);
    }

    private boolean wrappedUp() {
        return cancelled && System.nanoTime() - wrapUntil > 0L;
    }

    private boolean writtenOut() {
        return cancelled && System.nanoTime() - writeUntil > 0L;
    }

    public void wrapUp(long nanos) {
        long until = System.nanoTime() + nanos;
        long written = nanos > 0L ? until + LAST_WRITE_NANOS : until;
        writeUntil = cancelled ? Math.min(writeUntil, written) : written;
        wrapUntil = cancelled ? Math.min(wrapUntil, until) : until;
        cancelled = true;
        WaveSearch s = search;
        if (s != null) {
            s.cancel();
        }
        TurnTrack.Config t = tracking;
        if (t != null) {
            t.stop = true;
        }
    }

    public WaveRoute came(float turn) {
        came = turn;
        return this;
    }

    public WaveRoute threads(int count) {
        this.threads = count;
        return this;
    }

    public int depth() {
        return depth;
    }

    public List<InputRow> guided(List<InputRow> incumbent, int threads, long budgetNanos) throws Exception {
        if (cancelled || budgetNanos <= 0L || incumbent == null || incumbent.size() <= 1) {
            return null;
        }
        long end = System.nanoTime() + budgetNanos;
        FastPlayer origin = origin();
        List<InputRow> cut = unloop(incumbent, threads, Math.min(LOOP_NANOS, (long) (budgetNanos * LOOP_SHARE)));
        if (cut != null) {
            incumbent = cut;
        }
        double[][] tube = trace(incumbent);
        int bound = incumbent.size();
        int[] keys = null;
        float[] yaws = null;
        int guide = 0;
        StringBuilder note = new StringBuilder(cut != null ? loopNote : "");
        guideNote = note.toString();
        guideProfile = "";
        List<InputRow> settledRows = null;
        while (guide < guides.length && !cancelled) {
            long left = end - System.nanoTime();
            if (left <= 0L) {
                break;
            }
            WaveSearch.Config config = new WaveSearch.Config();
            config.threads = Math.max(1, threads);
            config.bound = bound;
            config.records = true;
            config.recordCell = GUIDE_CELL;
            config.recordSpecialCell = GUIDE_SPECIAL_CELL;
            config.recordPositionGain = guides[guide][3];
            config.recordVelocityGain = guides[guide][4];
            config.tube = tube;
            config.tubeRadius = guides[guide][0];
            config.tubeAhead = (int) guides[guide][1];
            config.layerCap = (int) guides[guide][2];
            config.listener = new WaveSearch.Listener() {
                @Override
                public void layer(int layerDepth, int size) {
                    depth = layerDepth;
                }
            };
            config.worlds = worlds;
            WaveSearch s = new WaveSearch(world, origin, reach(), box(origin), config);
            search = s;
            if (cancelled) {
                break;
            }
            long began = System.nanoTime();
            WaveSearch.Result result = s.run(left);
            note.append(String.format(Locale.ROOT, "%sg%d %d to %s in %.1fs %.0fM", note.length() == 0 ? "" : ", ", guide,
                    bound, result.found ? String.valueOf(result.ticks) : "none", (System.nanoTime() - began) / 1e9,
                    result.sims / 1e6));
            guideNote = note.toString();
            guideProfile = guideProfile + (guideProfile.isEmpty() ? "" : " | ") + "g" + guide + " " + result.profile();
            if (!result.found) {
                guide++;
                continue;
            }
            keys = result.keys;
            yaws = result.yaws;
            bound = result.ticks;
            settledRows = null;
            tube = trace(origin, keys, yaws);
        }
        if (keys == null) {
            return cut;
        }
        return settledRows != null ? settledRows : settle(origin, keys, yaws);
    }

    private List<InputRow> settle(FastPlayer origin, int[] keys, float[] yaws) throws Exception {
        WaveYaw.Result smooth = WaveYaw.smooth(world, worlds, origin, keys, yaws, reach());
        if (smooth.reached) {
            TurnSmooth.Result settled = TurnSmooth.smooth(world, worlds, origin, smooth.keys, smooth.yaws, reach(),
                    SETTLE_NANOS);
            if (settled.watchAfter < settled.watchBefore) {
                List<InputRow> rows = rows(settled.keys, settled.yaws);
                if (rows != null) {
                    return rows;
                }
            }
            List<InputRow> rows = rows(smooth.keys, smooth.yaws);
            if (rows != null) {
                return rows;
            }
        }
        return rows(keys, yaws);
    }

    public final java.util.concurrent.atomic.AtomicLong repairTicks = new java.util.concurrent.atomic.AtomicLong();
    public volatile String loopNote = "";

    public ModelLander modelLander() {
        AABB r = goal.region();
        boolean covered = goal.needsGround() && !Double.isInfinite(r.min.y) && r.min.x <= r.max.x && r.min.z <= r.max.z;
        if (goal instanceof ColumnGoal) return new ModelLander(world, worlds, (ColumnGoal) goal, reach());
        if (goal instanceof WaterGoal) return new ModelLander(world, worlds, (WaterGoal) goal, reach());
        return covered ? new ModelLander(world, worlds, r.min.x, r.max.x, r.min.z, r.max.z, r.min.y) : null;
    }

    public boolean landsOnGround() {
        return goal.needsGround();
    }

    public FastPlayer startPlayer() {
        return origin();
    }

    LandRepair.Result repairRound(int[] keys, float[] yaws, long budgetNanos, long maxReplays, final BooleanSupplier stop) {
        if (cancelled || keys == null || keys.length == 0 || budgetNanos <= 0L || maxReplays <= 0L) {
            return null;
        }
        LandRepair.Config config = landing(budgetNanos);
        config.maxReplays = maxReplays;
        if (stop != null) {
            config.cancelled = new BooleanSupplier() {
                @Override
                public boolean getAsBoolean() {
                    return cancelled || stop.getAsBoolean();
                }
            };
        }
        LandRepair.Result fixed = LandRepair.repair(world, worlds, origin(), keys, yaws, reach(), config);
        repairTicks.addAndGet(fixed.ticksRun);
        String.format(Locale.ROOT, "miss %.4f to %.4f, %d replays", fixed.missBefore, fixed.missAfter, fixed.replays);
        return fixed;
    }


    public List<InputRow> unloop(List<InputRow> rows, int threads, long budgetNanos) throws Exception {
        loopNote = "";
        if (cancelled || rows == null || rows.size() <= LOOP_GAP || budgetNanos <= 0L
                || Double.isInfinite(goal.region().min.y)) {
            return null;
        }
        long began = System.nanoTime();
        long end = began + budgetNanos;
        List<InputRow> best = null;
        List<InputRow> current = rows;
        StringBuilder note = new StringBuilder();
        for (int round = 0; round < LOOP_ROUNDS && !cancelled && System.nanoTime() < end; round++) {
            List<InputRow> shorter = cutOnce(current, threads, end);
            if (shorter == null) {
                break;
            }
            note.append(String.format(Locale.ROOT, "%scut %d to %d", note.length() == 0 ? "" : ", ", current.size(),
                    shorter.size()));
            best = shorter;
            current = shorter;
        }
        if (best != null) {
            note.append(String.format(Locale.ROOT, " in %.1fs", (System.nanoTime() - began) / 1e9));
        }
        loopNote = note.toString();
        return best;
    }

    private List<InputRow> cutOnce(List<InputRow> rows, int threads, final long end) throws Exception {
        return cutOnce(rows, threads, end, false);
    }

    private List<InputRow> cutOnce(List<InputRow> rows, int threads, final long end, boolean single) throws Exception {
        final int n = rows.size();
        final int[] keys = new int[n];
        final float[] yaws = new float[n];
        played(rows, keys, yaws);
        final FastPlayer origin = origin();
        FastPlayer[] states = new FastPlayer[n + 1];
        FastPlayer p = origin.copy();
        Movement189 movement = Movement189.on(world);
        states[0] = p.copy();
        for (int i = 0; i < n; i++) {
            p.yaw = yaws[i];
            movement.world(worldAt(i));
            movement.tick(p, keys[i]);
            states[i + 1] = p.copy();
        }
        final List<double[]> joins = new ArrayList<double[]>();
        for (int i = 0; i < n; i++) {
            if (single) {
                joins.add(new double[]{i, i + 1, i});
                continue;
            }
            for (int j = i + LOOP_GAP; j < n; j++) {
                double apart = mismatch(states[i], states[j]);
                if (!Double.isInfinite(apart)) {
                    joins.add(new double[]{i, j, apart});
                }
            }
        }
        if (joins.isEmpty()) {
            return null;
        }
        Collections.sort(joins, new Comparator<double[]>() {
            @Override
            public int compare(double[] a, double[] b) {
                int saved = Double.compare(b[1] - b[0], a[1] - a[0]);
                return saved != 0 ? saved : Double.compare(a[2], b[2]);
            }
        });
        final int tries = single ? joins.size() : Math.min(LOOP_TRIES, joins.size());
        final WaveSearch.Goal reach = reach();
        final AtomicInteger cursor = new AtomicInteger();
        final AtomicInteger shortest = new AtomicInteger(n);
        final LandRepair.Result[] landed = new LandRepair.Result[tries];
        int workers = Math.max(1, Math.min(threads, tries));
        ExecutorService pool = Executors.newFixedThreadPool(workers);
        try {
            List<Future<?>> running = new ArrayList<Future<?>>();
            for (int t = 0; t < workers; t++) {
                running.add(pool.submit(new Runnable() {
                    @Override
                    public void run() {
                        for (int c = cursor.getAndIncrement(); c < tries; c = cursor.getAndIncrement()) {
                            long left = end - System.nanoTime();
                            int from = (int) joins.get(c)[0];
                            int to = (int) joins.get(c)[1];
                            int length = n - (to - from);
                            if (cancelled || left <= 0L || length >= shortest.get()) {
                                continue;
                            }
                            int[] k = new int[length];
                            float[] y = new float[length];
                            System.arraycopy(keys, 0, k, 0, from);
                            System.arraycopy(yaws, 0, y, 0, from);
                            System.arraycopy(keys, to, k, from, n - to);
                            System.arraycopy(yaws, to, y, from, n - to);
                            LandRepair.Result fixed = LandRepair.repair(world, worlds, origin, k, y, reach,
                                    landing(Math.min(left, LOOP_TRY_NANOS)));
                            if (!fixed.landed) {
                                continue;
                            }
                            landed[c] = fixed;
                            int seen = shortest.get();
                            while (fixed.ticks < seen && !shortest.compareAndSet(seen, fixed.ticks)) {
                                seen = shortest.get();
                            }
                        }
                    }
                }));
            }
            for (Future<?> f : running) {
                f.get();
            }
        } finally {
            pool.shutdownNow();
        }
        LandRepair.Result best = null;
        for (LandRepair.Result r : landed) {
            if (r != null && r.ticks < n && (best == null || r.ticks < best.ticks)) {
                best = r;
            }
        }
        return best == null ? null : rows(best.keys, best.yaws);
    }

    private static double mismatch(FastPlayer a, FastPlayer b) {
        if (a.onGround != b.onGround || a.medium != b.medium || a.inWater != b.inWater) {
            return Double.POSITIVE_INFINITY;
        }
        double dx = a.posX - b.posX;
        double dy = a.posY - b.posY;
        double dz = a.posZ - b.posZ;
        double apart = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double vx = a.motionX - b.motionX;
        double vy = a.motionY - b.motionY;
        double vz = a.motionZ - b.motionZ;
        double speed = Math.sqrt(vx * vx + vy * vy + vz * vz);
        if (apart > LOOP_RADIUS || speed > LOOP_SPEED) {
            return Double.POSITIVE_INFINITY;
        }
        return apart + speed;
    }

    private volatile StandPatch stand;
    private volatile boolean standKnown;

    private StandPatch standPatch() {
        if (!standKnown) {
            AABB r = goal.region();
            stand = goal.needsGround() && r.max.y - r.min.y <= 1.0e-6
                    ? StandPatch.of(world, worlds, r.min.x, r.max.x, r.min.z, r.max.z, r.min.y) : null;
            standKnown = true;
        }
        return stand;
    }

    private LandRepair.Config landing(long budgetNanos) {
        AABB r = goal.region();
        LandRepair.Config config = new LandRepair.Config();
        config.x0 = r.min.x - EDGE;
        config.x1 = r.max.x + EDGE;
        config.z0 = r.min.z - EDGE;
        config.z1 = r.max.z + EDGE;
        config.height = r.min.y;
        config.stand = standPatch();
        config.budgetNanos = budgetNanos;
        config.cancelled = new java.util.function.BooleanSupplier() {
            @Override
            public boolean getAsBoolean() {
                return cancelled;
            }
        };
        return config;
    }

    public volatile int quickCap = QUICK_CAP;
    public volatile long quickNanos = QUICK_NANOS;
    public volatile long lastNanos;
    public volatile List<InputRow> near;
    private static final long PLAN_CALM_NANOS = 1500L * 1_000_000L;
    private static final long FLICK_NANOS = 8000L * 1_000_000L;
    private static final int ROUNDS = 4;
    private static final int STARTS = 1;
    private static final long SEEDS_APART = 1000L;
    private static final long TRACK_BESIDE_NANOS = 0L * 1_000_000L;
    private static final double SETTLED = 0.97;
    private static final long PLAN_CALM_QUICK_NANOS = 600L * 1_000_000L;
    private static final long SECTION_NANOS = 6000L * 1_000_000L;
    private static final long SIBLING_NANOS = 10000L * 1_000_000L;
    private static final long SIBLING_EXTRA_NANOS = 5000L * 1_000_000L;
    public volatile String calmNote = "";
    public volatile String evenNote = "";
    private int viaTick;
    private double[] via;
    public volatile List<List<InputRow>> calmChoices = new ArrayList<List<InputRow>>();
    public volatile CalmerLength.Result calmerLength;
    public volatile boolean seeksCalmerLength = true;
    public volatile List<InputRow> slower;
    public volatile Runnable onCalmed = () -> {};
    private PlanForward lately;
    private PlanSearch planned;
    public volatile String guideNote = "";
    public volatile String guideProfile = "";

    public List<InputRow> calm(List<InputRow> rows) {
        return calm(rows, false);
    }

    private PlanCalm.Result plannedCalm(int[] keys, float[] yaws, long nanos, boolean warm, int start, int workers, StringBuilder note) {
        return plannedCalm(keys, yaws, nanos, warm, start, workers, note, false);
    }

    private PlanCalm.Result plannedCalm(int[] keys, float[] yaws, long nanos, boolean warm, int start, int workers, StringBuilder note, boolean flick) {
        PlanCalm.Config config = new PlanCalm.Config();
        config.flickOnly = flick;
        config.threads = Math.max(1, workers);
        config.nanos = nanos;
        config.seed = SEEDS_APART * start;
        config.warmth = warm ? PlanCalm.WARM : config.warmth;
        config.cancelled = stopped(STOP_PLAN);
        long began = System.nanoTime();
        PlanCalm.Result plan = planCalm(keys, yaws, config);
        float from = origin().yaw;
        note.append(String.format(Locale.ROOT, " | plan found=%b rate=%.0f to %.0f %s in %.1fs | ", plan.found, PlanCalm.rate(from, yaws),
                PlanCalm.rate(from, plan.yaws), plan.note, (System.nanoTime() - began) / 1e9));
        return plan.found ? plan : null;
    }

    private PlanCalm.Result windowCalm(int[] keys, float[] yaws, boolean quick, StringBuilder note) {
        RouteChainCalm.Config config = new RouteChainCalm.Config();
        config.threads = crew();
        config.nanos = lastNanos > 0L ? lastNanos * 2 / 5 : quick ? Math.min(quickNanos, RouteChainCalm.QUICK_NANOS) : slim ? Math.min(RouteChainCalm.FULL_NANOS, shared(LEAN_WINDOWS)) : RouteChainCalm.FULL_NANOS;
        config.quietNanos = slim ? Math.min(config.quietNanos, shared(LEAN_WINDOWS / 4)) : config.quietNanos;
        if (longLean() && !quick && lastNanos <= 0L) {
            config.threads = Math.max(config.threads, Math.min(LEAN_LONG_CREW, Runtime.getRuntime().availableProcessors() / 2));
            config.crew = this::crew;
            config.nanos = LEAN_LONG_NANOS;
            config.most = (int) (LEAN_LONG_TRIES * keys.length);
            config.quietTries = LEAN_LONG_QUIET;
            config.rough = LEAN_LONG_ROUGH;
            shownAt = System.nanoTime() - LEAN_SHOW_NANOS / 2;
            config.onCalmer = this::showWindows;
        }
        config.cancelled = () -> cancelled;
        PlanCalm.Result plan = new RouteChainCalm(world, worlds, origin(), goal, config).calm(keys, yaws);
        note.append(" | ").append(plan.note).append(" | ");
        return plan.found ? plan : null;
    }

    private final AtomicBoolean showing = new AtomicBoolean();
    private volatile long shownAt;

    private void showWindows(int[] keys, float[] yaws) {
        if (cancelled || System.nanoTime() - shownAt < LEAN_SHOW_NANOS || !showing.compareAndSet(false, true)) {
            return;
        }
        try {
            List<InputRow> calm = calmRows(keys, yaws);
            if (calm != null && !cancelled) {
                calmChoices = new ArrayList<List<InputRow>>(Collections.singletonList(calm));
                onCalmed.run();
            }
        } finally {
            shownAt = System.nanoTime();
            showing.set(false);
        }
    }

    private PlanCalm.Result sectioned(PlanCalm.Result plan, StringBuilder note) {
        RouteSections sections = new RouteSections(world, worlds, origin(), reach(), calmRect(), SECTION_NANOS, () -> cancelled);
        PlanCalm.Result out = sections.calm(plan, crew());
        note.append(String.format(Locale.ROOT, " | sections rate %.0f to %.0f: %s", plan.cost, out.cost, sections.note()));
        return out;
    }

    private PlanCalm.Result settled(PlanCalm.Result first, long nanos, int rounds, int seed, StringBuilder note) {
        PlanCalm.Result best = first;
        for (int round = 0; best != null && !cancelled && round < rounds; round++) {
            PlanCalm.Result calmer = plannedCalm(best.keys, best.yaws, nanos, true, seed, crew(), note);
            boolean settled = calmer == null || calmer.cost > SETTLED * best.cost;
            best = calmer != null && calmer.cost < best.cost ? calmer : best;
            if (settled) {
                break;
            }
        }
        return best;
    }

    private PlanCalm.Result known(FastPlayer origin, int ticks) {
        PlanCalm.Result best = null;
        for (RouteShelf.Route route : shelf == null ? Collections.<RouteShelf.Route>emptyList() : calmedBefore) {
            if (route.keys.length != ticks || !WaveYaw.replay(world, worlds, origin, route.keys, route.yaws, reach())) {
                continue;
            }
            shelf.put(route.keys, route.yaws, route.score, route.other, route.way);
            PlanCalm.Result next = new PlanCalm.Result();
            next.keys = route.keys.clone();
            next.yaws = route.yaws.clone();
            next.found = true;
            next.cost = PlanCalm.rate(world, worlds, origin, next.keys, next.yaws);
            best = best == null || next.cost < best.cost ? next : best;
        }
        return best;
    }

    private RouteTrend.Result later(int[] keys, float[] yaws, PlanCalm.Result plan, RouteTrend.Result even, WaveSearch.Goal reach, StringBuilder note) {
        shelf = new RouteShelf(SHELF);
        shelf.put(even.keys, even.yaws, even.score);
        again(keys, yaws, plan, note);
        RouteTrend trend = new RouteTrend(world, worlds, origin(), reach, calmRect(), () -> cancelled);
        trend.via(viaTick, via);
        for (RouteShelf.Route route : shelf.all()) {
            trend.start(route.keys, route.yaws);
        }
        shelf = null;
        trend.quiet(LEAN_STILL, crew());
        RouteTrend.Result next = trend.smooth(shared(LEAN_TREND), crew());
        note.append(" | later ").append(trend.note());
        return next != null && next.score < even.score ? next : null;
    }

    private PlanCalm.Result pushed(int[] keys, float[] yaws, PlanCalm.Result known, StringBuilder note) {
        double before = shelf.least();
        PlanCalm.Result next = plannedCalm(keys, yaws, shared(LEAN_HARD), false, 1, crew(), note, true);
        note.append(String.format(Locale.ROOT, "hard score %.2f to %.2f", before, shelf.least()));
        return next != null && next.cost < known.cost ? next : known;
    }

    private PlanCalm.Result again(int[] keys, float[] yaws, PlanCalm.Result known, StringBuilder note) {
        if (slim && shelf != null && shelf.least() > LEAN_HARD_TICK * keys.length && !cancelled) {
            return pushed(keys, yaws, known, note);
        }
        PlanCalm.Result best = known;
        long end = System.nanoTime() + (slim ? atMost(LEAN_AGAIN) : AGAIN_NANOS);
        long look = Math.min(PLAN_CALM_NANOS, AGAIN_TICK_NANOS * keys.length);
        int still = 0;
        for (int run = AGAIN_FROM; shelf != null && (!slim || run < AGAIN_FROM + LEAN_AGAIN_RUNS) && still < (shelf.least() > AGAIN_ROUGH ? 2 : 1) && !cancelled && System.nanoTime() < end && !CalmerLength.calm(shelf.least()); run++) {
            double before = shelf.least();
            List<RouteShelf.Route> kept = shelf.best();
            boolean on = (run - AGAIN_FROM) % 2 == 0 && !kept.isEmpty();
            int[] fromKeys = on ? kept.get(0).keys : keys;
            float[] fromYaws = on ? kept.get(0).yaws : yaws;
            PlanCalm.Result next = plannedCalm(fromKeys, fromYaws, Math.min(look, end - System.nanoTime()), on, run, crew(), note);
            note.append(String.format(Locale.ROOT, "again score %.2f to %.2f", before, shelf.least()));
            best = next != null && next.cost < best.cost ? next : best;
            still = shelf.least() < SETTLED * before ? 0 : still + 1;
        }
        steady = still > 0 && shelf.least() <= AGAIN_ROUGH;
        return best;
    }

    private PlanCalm.Result calmest(int[] keys, float[] yaws, PlanCalm.Result plan, StringBuilder note) {
        RouteSiblings.Config config = new RouteSiblings.Config();
        config.threads = crew();
        long most = keys.length >= RouteSections.WORTH_TICKS ? SIBLING_NANOS / 2 : SIBLING_NANOS;
        config.nanos = Math.max(most / 2, most - AGAIN_NANOS);
        config.extraNanos = SIBLING_EXTRA_NANOS;
        config.crew = this::crew;
        if (slim) {
            config.nanos = atMost(LEAN_SIBLINGS);
            config.extraNanos = atMost(LEAN_ROUGH);
            config.loneNanos = atMost(LEAN_LONE);
            config.quietNanos = atMost(LEAN_QUIET);
            config.roundNanos = atMost(LEAN_ROUND);
            config.dryNanos = atMost(LEAN_ROUND);
            config.roughNanos = atMost(LEAN_ROUGH_QUIET);
            config.touchesLast = true;
            config.calm = first <= LEAN_CALM;
            config.rough = PlanCalm.STYLE * LEAN_ROUGH_TICK * length;
        }
        config.cancelled = stopped(first > STOP_ROUGH_TICK * length ? STOP_ROUGH : STOP_SIBLINGS);
        config.ways = planned == null ? null : planned.waysFor(world, worlds, origin(), goal, keys.length);
        RouteSiblings siblings = new RouteSiblings(world, worlds, origin(), goal, this::planCalm, config);
        long began = System.nanoTime();
        PlanCalm.Result best = siblings.calmest(keys, yaws, plan);
        lately = siblings.ways();
        note.append(String.format(Locale.ROOT, " | siblings rate %.0f to %.0f in %.1fs: %s", plan == null ? -1.0 : plan.cost, best == null ? -1.0 : best.cost,
                (System.nanoTime() - began) / 1e9, siblings.note()));
        return best;
    }

    private final class LongerBeside {
        private final CalmerLength longer;
        private final Thread worker;
        private volatile boolean dropped;
        private PlanCalm.Result calm;
        private RouteTrend.Result even;
        private Throwable thrown;

        LongerBeside(PlanCalm.Result plan, int[] keys, float[] yaws) {
            List<PlanSearch.Given> routes = new ArrayList<PlanSearch.Given>();
            if (plan != null) {
                routes.add(new PlanSearch.Given(plan.keys, plan.yaws));
            }
            List<RouteShelf.Route> calmest = shelf.best();
            for (RouteShelf.Route route : calmest.subList(0, Math.min(LONGER_FROM, calmest.size()))) {
                routes.add(new PlanSearch.Given(route.keys, route.yaws));
            }
            routes.add(new PlanSearch.Given(keys, yaws));
            addSlower(routes);
            PlanForward known = lately;
            lately = null;
            int crew = Math.max(1, crew() / 2);
            threads -= crew;
            CalmerLength.Config config = new CalmerLength.Config();
            config.threads = crew;
            config.steadyNanos = slim ? config.steadyNanos : BESIDE_STEADY_NANOS;
            config.nanos = slim ? shared(LEAN_LONGER) * crew() / crew : config.nanos;
            config.cancelled = () -> cancelled || dropped;
            longer = new CalmerLength(world, worlds, origin(), goal, WaveRoute.this::planCalmAlone, config);
            worker = new Thread(() -> seek(routes, known, crew), "route-longer");
            worker.setDaemon(true);
            worker.start();
        }

        private void seek(List<PlanSearch.Given> routes, PlanForward known, int crew) {
            try {
                calm = longer.seek(routes, known);
                if (calm != null && !cancelled && !dropped) {
                    RouteTrend trend = new RouteTrend(world, worlds, origin(), reach(), calmRect(), () -> cancelled || dropped);
                    trend.start(calm.keys, calm.yaws);
                    even = trend.smooth(slim ? shared(LEAN_TREND / 2) * crew() / crew : TREND_NANOS, crew);
                }
            } catch (RuntimeException | Error e) {
                thrown = e;
            }
        }

        boolean over() {
            return !worker.isAlive();
        }

        void drop() {
            dropped = true;
            await();
        }

        void await() {
            boolean interrupted = false;
            while (worker.isAlive()) {
                try {
                    worker.join();
                } catch (InterruptedException e) {
                    interrupted = true;
                }
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }

        List<InputRow> rows() {
            await();
            if (thrown != null) {
                calmNote += " | longer threw " + thrown;
                return null;
            }
            List<InputRow> plain = calm == null ? null : calmRows(calm.keys, calm.yaws);
            List<InputRow> turned = even == null ? null : calmRows(even.keys, even.yaws);
            if (turned == null || plain == null) {
                return turned == null ? plain : turned;
            }
            boolean wild = turns(turned)[2] > CalmerLength.MOST_TURN;
            boolean alike = turns(plain)[2] > CalmerLength.MOST_TURN == wild;
            return alike ? worth(plain) <= worth(turned) ? plain : turned : wild ? plain : turned;
        }
    }

    private static boolean flicks(FastPlayer origin, float[] yaws) {
        return CalmerLength.largest(origin.yaw, yaws) > CalmerLength.MOST_TURN;
    }

    private void regain(int all) {
        if (beside != null && beside.over()) {
            threads = all;
        }
    }

    private boolean slowerCalm() {
        List<InputRow> known = slower;
        return known != null && CalmerLength.calm(turns(known), known.size()) && lands(known);
    }

    private void addSlower(List<PlanSearch.Given> routes) {
        List<InputRow> known = slower;
        if (known != null && lands(known)) {
            int[] keys = new int[known.size()];
            float[] yaws = new float[known.size()];
            played(known, keys, yaws);
            routes.add(new PlanSearch.Given(keys, yaws));
        }
    }

    private List<InputRow> calmer(List<InputRow> rows) {
        List<InputRow> known = slower;
        if (known == null || !lands(known) || turns(known)[2] > CalmerLength.MOST_TURN) {
            return rows;
        }
        return rows == null || turns(rows)[2] > CalmerLength.MOST_TURN || worth(known) < worth(rows) ? known : rows;
    }

    private void offer(CalmerLength longer, List<InputRow> made, List<InputRow> shown, double[] shortest) {
        List<InputRow> rows = still(calmer(made), false);
        double[] turns = rows == null ? null : turns(rows);
        if (rows != null && CalmerLength.worthATick(turns, shortest)) {
            calmerLength = new CalmerLength.Result(rows, turns, shown, shortest);
        }
        longer.told(turns, shortest);
        calmNote += " | longer " + longer.note();
    }

    private void lengthen(List<List<InputRow>> found) {
        List<InputRow> shown = found.get(0);
        LongerBeside running = beside;
        if (running != null) {
            double[] turned = turns(shown);
            if (!CalmerLength.calm(turned, shown.size())) {
                offer(running.longer, running.rows(), shown, turned);
            }
            return;
        }
        PlanForward known = lately;
        lately = null;
        if (!seeksCalmerLength) {
            return;
        }
        double[] shortest = turns(shown);
        if (CalmerLength.calm(shortest, shown.size())) {
            return;
        }
        if (cancelled || slowerCalm()) {
            offer(new CalmerLength(world, worlds, origin(), goal, this::planCalm, new CalmerLength.Config()), null, shown, shortest);
            return;
        }
        List<PlanSearch.Given> routes = new ArrayList<PlanSearch.Given>();
        for (List<InputRow> route : found) {
            int[] keys = new int[route.size()];
            float[] yaws = new float[route.size()];
            played(route, keys, yaws);
            routes.add(new PlanSearch.Given(keys, yaws));
        }
        addSlower(routes);
        CalmerLength.Config config = new CalmerLength.Config();
        config.threads = crew();
        config.nanos = slim ? shared(stops ? LEAN_LONGER / 2 : LEAN_LONGER) : config.nanos;
        config.cancelled = () -> cancelled;
        if (RouteSmoothing.ON || RouteSmoothing.LAST_ON) {
            config.threads = RouteSmoothing.THREADS;
            config.nanos = RouteSmoothing.longerNanos(shown.size() + 1);
            config.cancelled = this::wrappedUp;
        }
        CalmerLength longer = new CalmerLength(world, worlds, origin(), goal, RouteSmoothing.ON || RouteSmoothing.LAST_ON ? this::smootherCalm : this::planCalm, config);
        PlanCalm.Result calm = longer.seek(routes, known);
        List<InputRow> rows = calm == null ? null : RouteSmoothing.ON || RouteSmoothing.LAST_ON ? calmRows(calm.keys, calm.yaws) : even(calm.keys, calm.yaws);
        offer(longer, rows, shown, shortest);
    }

    private List<InputRow> even(int[] keys, float[] yaws) {
        List<InputRow> plain = calmRows(keys, yaws);
        RouteTrend trend = new RouteTrend(world, worlds, origin(), reach(), calmRect(), () -> cancelled);
        trend.start(keys, yaws);
        RouteTrend.Result out = !cancelled ? trend.smooth(slim ? shared(LEAN_TREND / 2) : TREND_NANOS, crew()) : null;
        List<InputRow> even = out == null ? null : calmRows(out.keys, out.yaws);
        return even == null || plain != null && worth(plain) <= worth(even) ? plain : even;
    }

    private RouteShelf shelf;
    private List<RouteShelf.Route> calmedBefore = Collections.emptyList();
    private List<RouteShelf.Route> calmedNow = Collections.emptyList();
    private List<InputRow> shownBefore;
    private boolean steady;
    private LongerBeside beside;

    public void continues(WaveRoute earlier) {
        calmedBefore = earlier.calmedNow;
        if (shownBefore == null && !earlier.calmChoices.isEmpty()) shownBefore = earlier.calmChoices.get(0);
        List<List<InputRow>> choices = earlier.calmChoices;
        shownBefore = choices.isEmpty() ? null : choices.get(0);
    }

    public PlanCalm.Result planCalm(int[] keys, float[] yaws, PlanCalm.Config config) {
        config.shelf = shelf;
        return planCalmAlone(keys, yaws, config);
    }

    private PlanCalm.Result planCalmAlone(int[] keys, float[] yaws, PlanCalm.Config config) {
        config.viaTick = viaTick;
        config.via = via;
        return PlanCalm.solve(world, worlds, origin(), keys, yaws, reach(), calmRect(), config);
    }

    private List<List<InputRow>> evened(List<List<InputRow>> choices, List<InputRow> rows) {
        List<InputRow> best = choices.isEmpty() ? rows : choices.get(0);
        double first = worth(best);
        double least = first;
        long evenNanos = slim ? shared(LEAN_EVEN) : EVEN_NANOS;
        long trendNanos = slim ? shared(LEAN_EVEN) : TREND_NANOS;
        int still = 0;
        for (int step = 0; step < EVEN_STEPS && !cancelled; step++) {
            int[] keys = new int[best.size()];
            float[] yaws = new float[best.size()];
            played(best, keys, yaws);
            float[] calmer = step % 2 == 0 ? evenTurns(keys, yaws, evenNanos) : trended(keys, yaws, trendNanos);
            step(step % 2 == 0 ? "even" : "trended", calmer == null ? least : RouteTrend.worth(world, worlds, origin(), keys, calmer));
            List<InputRow> next = calmer == null ? null : calmRows(keys, calmer);
            double worth = next == null ? least : worth(next);
            if (worth < least) {
                boolean clear = worth < EVEN_WORTH * least;
                best = next;
                least = worth;
                choices = new ArrayList<List<InputRow>>(choices);
                choices.add(0, best);
                calmChoices = choices;
                onCalmed.run();
                if (clear) {
                    still = 0;
                    continue;
                }
            }
            if (++still > 1 || least < EVEN_ENOUGH) {
                break;
            }
        }
        calmNote += String.format(Locale.ROOT, " | even %.2f to %.2f", first, least);
        return choices;
    }

    private float[] trended(int[] keys, float[] yaws, long nanos) {
        if (nanos <= 0L) {
            return null;
        }
        RouteTrend trend = new RouteTrend(world, worlds, origin(), reach(), calmRect(), () -> cancelled);
        trend.start(keys, yaws);
        RouteTrend.Result out = trend.smooth(nanos, crew());
        if (out == null) {
            return null;
        }
        System.arraycopy(out.keys, 0, keys, 0, keys.length);
        return out.yaws;
    }

    private static final long STILL_NANOS = 400_000_000L;
    private static final long STILL_TICK_NANOS = 12_000_000L;
    private static final long STILL_QUICK_NANOS = 400_000_000L;

    public String stillNote = "";

    private List<InputRow> still(List<InputRow> rows, boolean quick) {
        if (rows == null) {
            return rows;
        }
        boolean cut = cancelled;
        int[] keys = new int[rows.size()];
        float[] yaws = new float[rows.size()];
        played(rows, keys, yaws);
        float[] out = stilled(keys, yaws, lastNanos > 0L ? lastNanos / 4 : cut ? STILL_QUICK_NANOS / 2 : quick ? STILL_QUICK_NANOS : STILL_NANOS + STILL_TICK_NANOS * keys.length);
        calmNote += " | " + stillNote;
        List<InputRow> calm = out == null ? null : calmRows(keys, out);
        return calm == null || rank(calm) > rank(rows) ? rows : calm;
    }

    private List<List<InputRow>> stillest(List<List<InputRow>> choices, List<InputRow> rows, boolean quick) {
        List<InputRow> best = choices.isEmpty() ? rows : choices.get(0);
        List<InputRow> calm = still(best, quick);
        if (calm == best) {
            return choices;
        }
        List<List<InputRow>> out = new ArrayList<List<InputRow>>(choices);
        out.add(0, calm);
        calmChoices = out;
        return out;
    }

    public double rank(List<InputRow> rows) {
        int[] keys = new int[rows.size()];
        float[] yaws = new float[rows.size()];
        played(rows, keys, yaws);
        return RouteTrend.worth(world, worlds, origin(), keys, yaws) + (RouteStill.extra(origin().yaw, yaws));
    }

    public float[] stilled(int[] keys, float[] yaws, long nanos) {
        boolean cut = cancelled;
        RouteStill.Result out = nanos <= 0L ? null : RouteStill.still(world, worlds, origin(), reach(), calmRect(), keys, yaws, viaTick, via, nanos, () -> cancelled && !cut);
        stillNote = RouteStill.told(out);
        return out == null ? null : out.yaws;
    }

    public float[] evenTurns(int[] keys, float[] yaws, long nanos) {
        FastPlayer origin = origin();
        double before = RouteTrend.worth(world, worlds, origin, keys, yaws);
        EvenTurns.Result out = EvenTurns.calm(world, worlds, origin, keys, yaws, reach(), nanos, crew(), () -> cancelled);
        double after = out == null ? before : RouteTrend.worth(world, worlds, origin, out.keys, out.yaws);
        evenNote = out == null ? "no gain" : String.format(Locale.ROOT, "watch %.2f to %.2f, own %.0f to %.0f, tried %d, taken %d",
                before, after, out.before, out.after, out.tried, out.taken);
        if (after >= before) {
            return null;
        }
        System.arraycopy(out.keys, 0, keys, 0, keys.length);
        return out.yaws;
    }

    public double worth(List<InputRow> rows) {
        int[] keys = new int[rows.size()];
        float[] yaws = new float[rows.size()];
        played(rows, keys, yaws);
        return RouteTrend.worth(world, worlds, origin(), keys, yaws);
    }

    private double[] calmRect() {
        return calmRect(goal, origin());
    }

    static double[] calmRect(RouteGoal goal, FastPlayer origin) {
        AABB r = goal.region();
        return new double[]{finite(r.min.x, origin.posX - UNRANKED), finite(r.max.x, origin.posX + UNRANKED),
                finite(r.min.z, origin.posZ - UNRANKED), finite(r.max.z, origin.posZ + UNRANKED)};
    }

    public List<InputRow> tidy(List<InputRow> rows) {
        if (rows == null || rows.isEmpty()) {
            return null;
        }
        int[] keys = new int[rows.size()];
        float[] yaws = new float[rows.size()];
        played(rows, keys, yaws);
        if (WaveYaw.dropIdleJumps(world, worlds, origin(), keys, yaws) == 0) {
            return null;
        }
        return rows(keys, yaws);
    }

    public void played(List<InputRow> rows, int[] keys, float[] yaws) {
        Movement189 movement = Movement189.on(world);
        FastSimulator sim = new FastSimulator(movement);
        sim.restoreCheckpoint(start);
        for (int i = 0; i < rows.size(); i++) {
            InputRow row = rows.get(i);
            sim.applyInput(row);
            keys[i] = pressed(row);
            yaws[i] = sim.player().yaw;
            movement.world(worldAt(i));
            sim.tick();
        }
    }

    public double[] turns(List<InputRow> rows) {
        int[] keys = new int[rows.size()];
        float[] yaws = new float[rows.size()];
        played(rows, keys, yaws);
        float from = origin().yaw;
        double largest = 0.0;
        float before = from;
        for (float yaw : yaws) {
            largest = Math.max(largest, Math.abs(Math.IEEEremainder(yaw - before, 360.0)));
            before = yaw;
        }
        return new double[]{TurnSmooth.watch(from, yaws), WaveYaw.travel(from, yaws), largest, worth(rows)};
    }

    public double[] path(List<InputRow> rows) {
        Movement189 movement = Movement189.on(world);
        FastSimulator sim = new FastSimulator(movement);
        sim.restoreCheckpoint(start);
        double[] path = new double[3 * rows.size()];
        for (int i = 0; i < rows.size(); i++) {
            sim.applyInput(rows.get(i));
            movement.world(worldAt(i));
            sim.tick();
            FastPlayer p = sim.player();
            path[3 * i] = p.posX;
            path[3 * i + 1] = p.posY;
            path[3 * i + 2] = p.posZ;
        }
        return path;
    }

    public static double gap(double[] a, double[] b) {
        double widest = 0.0;
        for (int i = 0; i + 2 < Math.min(a.length, b.length); i += 3) {
            double dx = a[i] - b[i];
            double dy = a[i + 1] - b[i + 1];
            double dz = a[i + 2] - b[i + 2];
            widest = Math.max(widest, dx * dx + dy * dy + dz * dz);
        }
        return Math.sqrt(widest);
    }

    public void widen(int count) {
        wide = count;
    }

    private boolean longLean() {
        return slim && RouteChainCalm.covers(length);
    }

    private int crew() {
        int free = Math.max(1, threads + Math.max(0, wide - started));
        if (longLean() && wide > 0) {
            return Math.max(Math.min(LEAN_LONG_CREW, Runtime.getRuntime().availableProcessors() / 2), Math.min(LEAN_CREW, free));
        }
        return slim ? Math.min(length < RouteTrend.WHOLE ? LEAN_CREW : LEAN_CREW * 3 / 2, free) : free;
    }

    public List<InputRow> calm(List<InputRow> rows, boolean quick) {
        int all = threads;
        started = all;
        try {
            return calmed(rows, quick, all);
        } finally {
            threads = all;
            LongerBeside running = beside;
            beside = null;
            if (running != null) {
                running.drop();
            }
        }
    }

    private static final long LEAN_PLAN = 2000L * 1_000_000L;
    private static final double LEAN_LEAST = 1.0;
    private static final long LEAN_FLICK = 16_000L * 1_000_000L;
    private static final long LEAN_QUICK = 1000L * 1_000_000L;
    private static final long LEAN_FIRST = 1000L * 1_000_000L;
    private static final double LEAN_ENOUGH = 1.2;
    private static final double LEAN_ENOUGH_SHORT = 0.17;
    private static final double LEAN_CALM = 5.0;
    private static final long LEAN_SIBLINGS = 8000L * 1_000_000L;
    private static final long LEAN_TREND = 4000L * 1_000_000L;
    private static final double LEAN_EVEN_TICK = 1.0;
    private static final long LEAN_EVEN = 1000L * 1_000_000L;
    private static final long LEAN_LONGER = 4000L * 1_000_000L;
    private static final long LEAN_QUIET = 1600L * 1_000_000L;

    private static final long LEAN_ROUGH = 8000L * 1_000_000L;
    private static final long LEAN_LONE = 24_000L * 1_000_000L;
    private static final long LEAN_ROUGH_QUIET = 3000L * 1_000_000L;
    private static final long LEAN_AGAIN = 10000L * 1_000_000L;
    private static final long LEAN_HARD = 24_000L * 1_000_000L;
    private static final double LEAN_LATER_TICK = 0.1;
    private static final double LEAN_HARD_TICK = 0.6;
    private static final int LEAN_AGAIN_RUNS = 2;
    private static final double LEAN_AGAIN_ROUGH = 5.0;
    private static final double LEAN_AGAIN_TICK = 0.6;
    private static final long LEAN_ROUND = 1600L * 1_000_000L;
    private static final double LEAN_ROUGH_TICK = 0.1;
    private static final double LEAN_LATE = 1.25;
    private static final int LEAN_CREW = 4;
    private static final int LEAN_LONG_CREW = 8;
    private static final long LEAN_SHOW_NANOS = 4000L * 1_000_000L;
    private static final long LEAN_LONG_NANOS = 26000L * 1_000_000L;
    private static final double LEAN_LONG_TRIES = 0.45;
    private static final double LEAN_LONG_ROUGH = 20.0;
    private static final int LEAN_LONG_QUIET = 36;
    private static final long LEAN_WINDOWS = 8000L * 1_000_000L;
    private static final long LEAN_STILL = 1000L * 1_000_000L;
    private static final double LEAN_TICKS = 40.0;
    private static final long STOP_PLAN = 1300L * 1_000_000L;
    private static final long STOP_SIBLINGS = 2000L * 1_000_000L;
    private static final long STOP_TREND = 600L * 1_000_000L;
    private static final long STOP_ROUGH = 4000L * 1_000_000L;
    private static final double STOP_ROUGH_TICK = 0.3;
    private static final int STOP_LOOSE_TRIES = 15;
    private static final double STOP_TICK = 0.1;
    private static final int STOP_TICKS = 60;
    private boolean stops;
    private boolean slim;
    private final StringBuilder steps = new StringBuilder();
    private long stepsFrom;
    private double first = Double.MAX_VALUE;
    private int length;

    private long atMost(long coreNanos) {
        return Math.min(shared(coreNanos), (long) (coreNanos * Math.max(LEAN_LEAST, length / LEAN_TICKS) * LEAN_LATE / LEAN_CREW));
    }

    private long shared(long coreNanos) {
        return (long) (coreNanos * Math.max(LEAN_LEAST, length / LEAN_TICKS) / Math.max(1, crew()));
    }


    private void step(String name, double score) {
        steps.append(String.format(Locale.ROOT, "%s %.1f x%d, ", name, (System.nanoTime() - stepsFrom) / 1e9, crew()));
    }

    private void step(String name) {
        step(name, shelf == null ? -1.0 : Math.min(999.0, shelf.least()));
    }

    private List<InputRow> calmed(List<InputRow> rows, boolean quick, int all) {
        calmChoices = new ArrayList<List<InputRow>>();
        calmerLength = null;
        lately = null;
        steady = false;
        length = rows == null ? 0 : rows.size();
        slim = true;
        stops = slim && !quick && length <= STOP_TICKS;
        steps.setLength(0);
        stepsFrom = System.nanoTime();
        first = Double.MAX_VALUE;
        shelf = new RouteShelf(SHELF);
        boolean over = RouteSmoothing.ON ? wrappedUp() : cancelled;
        if (over || rows == null || rows.isEmpty()) {
            calmNote = over ? "cancelled" : "no rows";
            return null;
        }
        int[] keys = new int[rows.size()];
        float[] yaws = new float[rows.size()];
        played(rows, keys, yaws);
        FastPlayer origin = origin();
        WaveSearch.Goal reach = reach();
        if (!WaveYaw.replay(world, worlds, origin, keys, yaws, reach)) {
            calmNote = "replay of the route misses the goal";
            return null;
        }
        if (RouteSmoothing.ON) {
            return smoothed(rows, keys, yaws, quick);
        }
        String behind = "";
        if (RouteSmoothing.LAST_ON && !quick) {
            List<InputRow> last = lastSmoothed(rows, keys.clone(), yaws.clone());
            if (!roughStill(last)) {
                return last;
            }
            behind = calmNote + " | full pass behind | ";
            shownBefore = last;
            int[] lastKeys = keys.clone();
            float[] lastYaws = yaws.clone();
            played(last, lastKeys, lastYaws);
            if (shelf != null) {
                shelf.put(lastKeys, lastYaws, RouteTrend.worth(world, worlds, origin, lastKeys, lastYaws));
            }
        }
        double firstWatch = TurnSmooth.watch(origin.yaw, yaws);
        double firstTravel = WaveYaw.travel(origin.yaw, yaws);
        List<int[]> keySteps = new ArrayList<int[]>();
        List<float[]> yawSteps = new ArrayList<float[]>();
        StringBuilder note = new StringBuilder(behind);
        int[] nowKeys = keys;
        float[] nowYaws = yaws;
        double nowWatch = firstWatch;
        int[] idleKeys = keys.clone();
        if (WaveYaw.dropIdleJumps(world, worlds, origin, idleKeys, yaws) > 0) {
            keySteps.add(idleKeys);
            yawSteps.add(yaws);
        }
        List<InputRow> shown = near;
        boolean seen = shown != null && shown != rows && shown.size() == rows.size() && lands(shown);
        long quickPlan = slim ? Math.min(PLAN_CALM_QUICK_NANOS, shared(LEAN_QUICK)) : PLAN_CALM_QUICK_NANOS;
        long planNanos = lastNanos > 0L ? lastNanos * 3 / 10 : quick ? Math.min(quickNanos, quickCap < QUICK_CAP ? quickPlan / 2 : quickPlan) : slim ? shared(LEAN_PLAN) : PLAN_CALM_NANOS;
        WaveYaw.Result smooth = WaveYaw.smooth(world, worlds, origin, keys, yaws, reach, () -> cancelled);
        note.append(String.format(Locale.ROOT, "swap reached=%b idle=%d before=%.3f after=%.3f plan=%b tries=%d landed=%d relax=%.0fms",
                smooth.reached, smooth.idle, smooth.before, smooth.after, smooth.planLanded, smooth.tries, smooth.landed, smooth.relaxNanos / 1e6));
        if (smooth.reached && (smooth.idle > 0 || smooth.after < smooth.before)) {
            nowKeys = smooth.keys;
            nowYaws = smooth.yaws;
            nowWatch = TurnSmooth.watch(origin.yaw, nowYaws);
            keySteps.add(nowKeys);
            yawSteps.add(nowYaws);
        }
        step("yaws");
        PlanCalm.Result plan = null;
        double swapped = PlanCalm.rate(world, worlds, origin, nowKeys, nowYaws);
        note.append(String.format(Locale.ROOT, " rate=%.0f", swapped));
        boolean tracks = false;
        boolean windows = RouteChainCalm.covers(keys.length);
        if (windows && !cancelled) {
            plan = windowCalm(idleKeys, yaws, quick, note);
        } else if (!cancelled) {
            PlanCalm.Result before = quick ? null : known(origin, keys.length);
            boolean sought = quick || via != null;
            for (int from = 0; from < (quick || slim ? 1 : STARTS) && !cancelled; from++) {
                boolean own = from == 0 || plan != null;
                PlanCalm.Result next = from > 0 ? null : before;
                next = next == null ? plannedCalm(own ? idleKeys : nowKeys, own ? yaws : nowYaws, planNanos, false, from, crew(), note) : next;
                step("plan");
                if (!quick && (slim ? next == null : true) && !cancelled && PlanCalm.largest(origin.yaw, next == null ? yaws : next.yaws) > PlanCalm.FLICK) {
                    PlanCalm.Result calmer = plannedCalm(own ? idleKeys : nowKeys, own ? yaws : nowYaws, slim ? shared(LEAN_FLICK) : FLICK_NANOS, false, from + 1, crew(), note, true);
                    next = calmer != null && (next == null || calmer.cost < next.cost) ? calmer : next;
                }
                step("flick");
                if (!slim && (quick || from > 0)) {
                    next = settled(next, planNanos / 2, quick ? 1 : ROUNDS, from, note);
                }
                plan = next != null && (plan == null || next.cost < plan.cost) ? next : plan;
                if (!sought && !cancelled && enough(idleKeys, yaws, seen ? shown : null, note)) {
                    sought = true;
                }
                if (!sought && !cancelled) {
                    sought = true;
                    PlanCalm.Result calmer = calmest(idleKeys, yaws, plan, note);
                    step("siblings");
                    if (calmer != plan) {
                        boolean another = plan == null || calmer.cost < SETTLED * plan.cost;
                        plan = slim ? calmer : another ? settled(calmer, planNanos / 2, ROUNDS, 0, note) : calmer;
                        if (another) {
                            break;
                        }
                    }
                }
            }
            step("settled");
            tracks = false;
        }
        if (!cancelled && (plan == null || tracks)) {
            TurnTrack.Config config = new TurnTrack.Config();
            config.threads = crew();
            config.worlds = worlds;
            config.nanos = quick ? Math.min(quickNanos, TRACK_QUICK_NANOS) : tracks ? TRACK_BESIDE_NANOS : TRACK_NANOS;
            if (quick) {
                config.passes = 1;
                config.cap = quickCap;
            }
            tracking = config;
            config.stop |= cancelled;
            long began = System.nanoTime();
            try {
                TurnTrack.Result tracked = TurnTrack.run(world, origin, nowKeys, nowYaws, reach, config);
                double watch = TurnSmooth.watch(origin.yaw, tracked.yaws);
                note.append(String.format(Locale.ROOT, " | track found=%b cost=%.0f to %.0f watch=%.2f to %.2f sims=%.1fM cap=%d in %.1fs",
                        tracked.found, tracked.before, tracked.after, nowWatch, watch, tracked.sims / 1e6,
                        tracked.cap, (System.nanoTime() - began) / 1e9));
                if (tracked.found && watch <= nowWatch) {
                    nowKeys = tracked.keys;
                    nowYaws = tracked.yaws;
                    nowWatch = watch;
                    keySteps.add(nowKeys);
                    yawSteps.add(nowYaws);
                }
            } catch (Exception e) {
                note.append(" | track threw ").append(e);
            } finally {
                tracking = null;
            }
        }
        if (!quick && !cancelled && plan == null && nowYaws != yaws) {
            plan = settled(plannedCalm(nowKeys, nowYaws, planNanos, false, 0, crew(), note), planNanos / 2, ROUNDS, 0, note);
        }
        if (!stops && !quick && !windows && (plan != null || flicks(origin, yaws)) && seeksCalmerLength && !cancelled && shelf != null && !CalmerLength.calm(shelf.least(), keys.length) && !slowerCalm()) {
            beside = new LongerBeside(plan, idleKeys, yaws);
        }
        boolean looked = false;
        if (!stops && !quick && !windows && plan != null && (!slim || shelf != null && shelf.least() > Math.max(LEAN_AGAIN_ROUGH, LEAN_AGAIN_TICK * keys.length))) {
            plan = again(idleKeys, yaws, plan, note);
            step("again");
            looked = true;
        }
        if (!slim && !quick && !windows && plan != null && keys.length >= RouteSections.WORTH_TICKS && !cancelled) {
            plan = sectioned(plan, note);
            step("sections");
        }
        if (plan != null && plan.cost < PlanCalm.rate(world, worlds, origin, nowKeys, nowYaws)) {
            nowKeys = plan.keys;
            nowYaws = plan.yaws;
            nowWatch = TurnSmooth.watch(origin.yaw, nowYaws);
            keySteps.add(nowKeys);
            yawSteps.add(nowYaws);
        }
        if (!cancelled && !quick && !slim) {
            TurnSmooth.Result settled = TurnSmooth.smooth(world, worlds, origin, nowKeys, nowYaws, reach, SETTLE_NANOS, () -> cancelled);
            note.append(String.format(Locale.ROOT, " | solve watch=%.2f to %.2f steps=%d", settled.watchBefore,
                    settled.watchAfter, settled.steps));
            if (settled.watchAfter < settled.watchBefore && PlanCalm.rate(world, worlds, origin, settled.keys, settled.yaws) < PlanCalm.rate(world, worlds, origin, nowKeys, nowYaws)) {
                nowKeys = settled.keys;
                nowYaws = settled.yaws;
                keySteps.add(nowKeys);
                yawSteps.add(nowYaws);
            }
        }
        regain(all);
        if (slim && !cancelled && (!quick || lastNanos > 0L || plan == null)) {
            for (RouteShelf.Route route : shelf == null ? Collections.<RouteShelf.Route>emptyList() : shelf.best()) {
                if (route.score < RouteTrend.worth(world, worlds, origin, nowKeys, nowYaws)) {
                    nowKeys = route.keys;
                    nowYaws = route.yaws;
                    keySteps.add(nowKeys);
                    yawSteps.add(nowYaws);
                }
            }
            boolean evens = quick || lastNanos > 0L || windows
                    || RouteTrend.worth(world, worlds, origin, nowKeys, nowYaws) >= LEAN_EVEN_TICK * keys.length;
            float[] calmer = !evens ? null : evenTurns(nowKeys = nowKeys.clone(), nowYaws, lastNanos > 0L ? lastNanos / 4 : quick ? shared(LEAN_EVEN / 4) : shared(LEAN_EVEN));
            step("even", RouteTrend.worth(world, worlds, origin, nowKeys, calmer == null ? nowYaws : calmer));
            if (calmer != null) {
                nowYaws = calmer;
                keySteps.add(nowKeys);
                yawSteps.add(nowYaws);
            }
        }
        long wraps = quick || !cancelled ? 0L : wrapUntil - System.nanoTime();
        if ((!cancelled || wraps > 0L)) {
            RouteTrend trend = new RouteTrend(world, worlds, origin, reach, calmRect(), () -> cancelled && (quick || System.nanoTime() > wrapUntil));
            trend.via(viaTick, via);
            trend.start(nowKeys, nowYaws);
            if (shelf != null) {
                for (RouteShelf.Route route : shelf.all()) {
                    trend.start(route.keys, route.yaws);
                }
            }
            calmedNow = shelf == null ? calmedNow : shelf.all();
            shelf = null;
            trend.start(idleKeys, yaws);
            if (seen) {
                int[] shownKeys = new int[shown.size()];
                float[] shownYaws = new float[shown.size()];
                played(shown, shownKeys, shownYaws);
                trend.start(shownKeys, shownYaws);
            }
            if (slim) {
                trend.quiet(stops ? STOP_TREND : LEAN_STILL, crew());
                trend.looseTries(stops ? STOP_LOOSE_TRIES : Integer.MAX_VALUE);
            }
            RouteTrend.Result even = trend.smooth(cancelled ? wraps : quick ? Math.min(TREND_NANOS, planNanos / 2) : slim ? shared(LEAN_TREND) : RouteTrend.scaled(TREND_NANOS, keys.length), crew());
            step("trend", even == null ? -1.0 : even.score);
            note.append(" | trend ").append(trend.note());
            if (even != null) {
                nowKeys = even.keys;
                nowYaws = even.yaws;
                keySteps.add(nowKeys);
                yawSteps.add(nowYaws);
            }
            if (slim && (!stops) && !quick && !windows && !looked && plan != null && even != null && !cancelled && even.score > Math.max(LEAN_AGAIN_ROUGH, LEAN_LATER_TICK * keys.length)) {
                RouteTrend.Result later = later(idleKeys, yaws, plan, even, reach, note);
                step("later", later == null ? -1.0 : later.score);
                if (later != null) {
                    nowKeys = later.keys;
                    nowYaws = later.yaws;
                    keySteps.add(nowKeys);
                    yawSteps.add(nowYaws);
                }
            }
        }
        if (shelf != null) {
            for (RouteShelf.Route route : shelf.best()) {
                keySteps.add(route.keys);
                yawSteps.add(route.yaws);
            }
        }
        List<List<InputRow>> choices = new ArrayList<List<InputRow>>();
        for (int i = keySteps.size() - 1; i >= 0; i--) {
            List<InputRow> calm = calmRows(keySteps.get(i), yawSteps.get(i));
            if (calm == null) {
                continue;
            }
            if (choices.isEmpty()) {
                calmNote = String.format(Locale.ROOT, "ok step=%d/%d watch=%.2f to %.2f travel=%.0f to %.0f | %s", i + 1,
                        keySteps.size(), firstWatch, TurnSmooth.watch(origin.yaw, yawSteps.get(i)), firstTravel,
                        WaveYaw.travel(origin.yaw, yawSteps.get(i)), note);
            }
            choices.add(calm);
        }
        if (seen) {
            choices.add(shown);
        }
        if (!quick && shownBefore != null && shownBefore.size() == rows.size() && lands(shownBefore)) {
            choices.add(shownBefore);
        }
        choices.sort(Comparator.comparingDouble(this::worth));
        calmChoices = choices;
        if (choices.isEmpty()) {
            calmNote = String.format(Locale.ROOT, "no gain steps=%d watch=%.2f travel=%.0f | %s", keySteps.size(), firstWatch,
                    firstTravel, note);
        }
        if (quick) {
            onCalmed.run();
            choices = stillest(choices, rows, true);
        } else {
            onCalmed.run();
            choices = steady || slim && !longLean() ? choices : evened(choices, rows);
            choices = stillest(choices, rows, false);
            step("still", choices.isEmpty() ? -1.0 : worth(choices.get(0)));
            onCalmed.run();
            List<List<InputRow>> found = new ArrayList<List<InputRow>>(choices);
            found.add(rows);
            lengthen(found);
            step("longer", choices.isEmpty() ? -1.0 : worth(choices.get(0)));
        }
        calmNote += " | steps " + steps;
        return choices.isEmpty() ? null : choices.get(0);
    }

    private List<InputRow> smoothed(List<InputRow> rows, int[] keys, float[] yaws, boolean quick) {
        List<InputRow> before = quick ? null : shownBefore;
        boolean known = before != null && before.size() == rows.size() && lands(before);
        if (known) {
            calmChoices = new ArrayList<List<InputRow>>(Collections.singletonList(before));
            calmNote = "known";
        } else {
            WaveYaw.dropIdleJumps(world, worlds, origin(), keys, yaws);
            long core = lastNanos > 0L ? lastNanos : RouteSmoothing.coreNanos(keys.length);
            RouteSmoother.Task task = new RouteSmoother.Task(world, worlds, origin(), reach(), calmRect(), viaTick, via, keys, yaws,
                    Math.min(threads, RouteSmoothing.THREADS), core, this::wrappedUp);
            calmNote = new RouteSmoothing(RouteSmoothing.fresh(), task, this::writtenOut, this::show).run();
            step("smoother");
        }
        if (!quick && !wrappedUp()) {
            List<List<InputRow>> found = new ArrayList<List<InputRow>>(calmChoices);
            found.add(rows);
            lengthen(found);
            step("longer");
        }
        calmNote += " | steps " + steps;
        return calmChoices.isEmpty() ? null : calmChoices.get(0);
    }

    private boolean roughStill(List<InputRow> last) {
        return last != null && !wrappedUp() && RouteSmoothing.roughStill(rank(last), last.size());
    }

    private List<InputRow> lastSmoothed(List<InputRow> rows, int[] keys, float[] yaws) {
        WaveYaw.dropIdleJumps(world, worlds, origin(), keys, yaws);
        int[] otherKeys = null;
        float[] otherYaws = null;
        double known = Double.MAX_VALUE;
        List<InputRow> before = shownBefore;
        if (before != null && before.size() == rows.size() && lands(before)) {
            calmChoices = new ArrayList<List<InputRow>>(Collections.singletonList(before));
            known = rank(before);
            if (known < rank(rows) && keys.length <= RouteSmoothing.LAST_FROM_QUICK) {
                otherKeys = keys.clone();
                otherYaws = yaws.clone();
                played(before, keys, yaws);
            }
        }
        long core = RouteSmoothing.lastNanos(keys.length);
        long most = RouteSmoothing.lastMostNanos(keys.length);
        StringBuilder told = new StringBuilder();
        boolean rescued = false;
        for (long spent = 0L; spent + core <= Math.max(core, most) && !wrappedUp(); spent += core) {
            RouteSmoother.Task task = new RouteSmoother.Task(world, worlds, origin(), reach(), calmRect(), viaTick, via, keys, yaws,
                    Math.min(threads, RouteSmoothing.THREADS), core, this::wrappedUp);
            RouteSmoothing round = new RouteSmoothing(RouteSmoothing.fresh(), task, this::writtenOut, this::show);
            round.below(known);
            double from = round.least();
            if (otherKeys != null && !RouteSmoothing.calmEnough(known, keys.length)) {
                told.append(round.runBeside(new RouteSmoother.Task(world, worlds, origin(), reach(), calmRect(), viaTick, via, otherKeys, otherYaws,
                        Math.min(threads, RouteSmoothing.THREADS), (long) (RouteSmoothing.SECOND_START * core), this::wrappedUp))).append("; ");
                spent += core;
            } else {
                told.append(round.run()).append("; ");
            }
            otherKeys = null;
            known = round.least();
            boolean gained = RouteSmoothing.goesOn(from, known, keys.length);
            if (!gained && !rescued && RouteSmoothing.rescues(known, keys.length) && !wrappedUp()) {
                rescued = true;
                if (!calmChoices.isEmpty()) {
                    played(calmChoices.get(0), keys, yaws);
                }
                RouteSmoother.Task again = new RouteSmoother.Task(world, worlds, origin(), reach(), calmRect(), viaTick, via, keys, yaws,
                        Math.min(threads, RouteSmoothing.THREADS), RouteSmoothing.rescueNanos(keys.length), this::wrappedUp);
                RouteSmoothing rescue = new RouteSmoothing(RouteSmoothing.rescue(), again, this::writtenOut, this::show);
                rescue.below(known);
                told.append("rescue ").append(rescue.run()).append("; ");
                gained = RouteSmoothing.goesOn(known, rescue.least(), keys.length);
                known = rescue.least();
            }
            if (!gained || calmChoices.isEmpty()) {
                break;
            }
            played(calmChoices.get(0), keys, yaws);
        }
        step("smoother");
        if (!wrappedUp() && !roughStill(calmChoices.isEmpty() ? null : calmChoices.get(0))) {
            stillest(calmChoices, rows, false);
            onCalmed.run();
            step("still");
            List<List<InputRow>> found = new ArrayList<List<InputRow>>(calmChoices);
            found.add(rows);
            lengthen(found);
            step("longer");
        }
        calmNote = told + calmNote + " | steps " + steps;
        return calmChoices.isEmpty() ? null : calmChoices.get(0);
    }

    private PlanCalm.Result smootherCalm(int[] keys, float[] yaws, PlanCalm.Config config) {
        return RouteSmoothing.calm(new RouteSmoother.Task(world, worlds, origin(), reach(), calmRect(), viaTick, via, keys, yaws,
                RouteSmoothing.THREADS, RouteSmoothing.longerCoreNanos(keys.length), () -> wrappedUp() || config.cancelled.getAsBoolean()));
    }

    private void show(RouteSmoothing.Way way) {
        List<InputRow> calm = calmRows(way.keys, way.yaws);
        if (calm == null) {
            calmNote += " | no rows";
            return;
        }
        List<List<InputRow>> choices = new ArrayList<List<InputRow>>(calmChoices);
        choices.add(0, calm);
        calmChoices = choices;
        onCalmed.run();
    }

    private boolean enough(int[] keys, float[] yaws, List<InputRow> shown, StringBuilder note) {
        if (!slim || shelf == null) {
            return false;
        }
        RouteTrend trend = new RouteTrend(world, worlds, origin(), reach(), calmRect(), () -> cancelled);
        trend.via(viaTick, via);
        trend.start(keys, yaws);
        for (RouteShelf.Route route : shelf.all()) {
            trend.start(route.keys, route.yaws);
        }
        if (shown != null) {
            int[] shownKeys = new int[shown.size()];
            float[] shownYaws = new float[shown.size()];
            played(shown, shownKeys, shownYaws);
            step("shown", RouteTrend.worth(world, worlds, origin(), shownKeys, shownYaws));
            trend.start(shownKeys, shownYaws);
        }
        trend.brief();
        trend.quiet(LEAN_FIRST / 3, crew());
        RouteTrend.Result even = trend.smooth(shared(LEAN_FIRST), crew());
        step("first", even == null ? -1.0 : even.score);
        note.append(" | first ").append(trend.note());
        if (even == null) {
            return false;
        }
        shelf.put(even.keys, even.yaws, even.score);
        first = even.score;
        float[] still = stilled(even.keys, even.yaws, shared(LEAN_FIRST / 4));
        if (still != null) {
            double score = RouteTrend.worth(world, worlds, origin(), even.keys, still);
            step("stilled", score);
            shelf.put(even.keys, still, score);
            first = Math.min(first, score);
        }
        double seam = RouteTrend.seam(origin(), still == null ? even.yaws : still);
        return first - seam <= (stops ? STOP_TICK * length : 0.0) || first - seam <= (length < CalmerLength.SHORT ? LEAN_ENOUGH_SHORT * length : LEAN_ENOUGH);
    }

    private BooleanSupplier stopped(long coreNanos) {
        RouteShelf kept = shelf;
        if (!stops || kept == null) {
            return () -> cancelled;
        }
        long began = System.nanoTime();
        return () -> cancelled || kept.quiet(began, shared(coreNanos));
    }

    private static int pressed(InputRow row) {
        int k = 0;
        if (row.isKeyActive(InputRow.Key.W)) {
            k |= FastMovement.W;
        }
        if (row.isKeyActive(InputRow.Key.S)) {
            k |= FastMovement.S;
        }
        if (row.isKeyActive(InputRow.Key.A)) {
            k |= FastMovement.A;
        }
        if (row.isKeyActive(InputRow.Key.D)) {
            k |= FastMovement.D;
        }
        if (row.isKeyActive(InputRow.Key.JUMP)) {
            k |= FastMovement.JUMP;
        }
        if (row.isKeyActive(InputRow.Key.SNEAK)) {
            k |= FastMovement.SNEAK;
        }
        if (row.isKeyActive(InputRow.Key.SPRINT)) {
            k |= FastMovement.SPRINT;
        }
        return k;
    }

    private double[][] trace(List<InputRow> rows) {
        Movement189 tracer = Movement189.on(world);
        FastSimulator sim = new FastSimulator(tracer);
        sim.restoreCheckpoint(start);
        double[][] out = new double[rows.size() + 1][];
        out[0] = new double[]{sim.player().posX, sim.player().posY, sim.player().posZ};
        for (int i = 0; i < rows.size(); i++) {
            sim.applyInput(rows.get(i));
            tracer.world(worldAt(i));
            sim.tick();
            out[i + 1] = new double[]{sim.player().posX, sim.player().posY, sim.player().posZ};
        }
        return out;
    }

    private double[][] trace(FastPlayer origin, int[] keys, float[] yaws) {
        FastPlayer p = origin.copy();
        Movement189 movement = Movement189.on(world);
        double[][] out = new double[keys.length + 1][];
        out[0] = new double[]{p.posX, p.posY, p.posZ};
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.world(worldAt(i));
            movement.tick(p, keys[i]);
            out[i + 1] = new double[]{p.posX, p.posY, p.posZ};
        }
        return out;
    }

    public List<InputRow> rows(int[] keys, float[] yaws) {
        float startYaw = origin().yaw;
        for (int mode = HOLD; mode <= TURN; mode++) {
            List<InputRow> rows = build(keys, yaws, startYaw, mode);
            if (lands(rows)) {
                return rows;
            }
        }
        if (!replays(keys, yaws)) {
            return null;
        }
        List<InputRow> rows = keys.length < LONG_TURNS ? settledTurns(keys, yaws, startYaw) : null;
        if (rows == null) {
            rows = turned(keys, new RouteTurnsBeam(world, worlds, origin(), keys, yaws, reach(), LONG_TURN_WORK, this::writtenOut).settle());
        }
        if (rows == null && keys.length >= LONG_TURNS) {
            rows = turned(keys, new RouteTurns(world, worlds, origin(), keys, yaws, reach(), LONG_TURN_WORK, this::writtenOut).settle());
        }
        return rows;
    }

    public boolean replays(int[] keys, float[] yaws) {
        return lands(build(keys, yaws, origin().yaw, LOCKED));
    }

    private List<InputRow> turned(int[] keys, float[] settled) {
        List<InputRow> rows = settled == null ? null : build(keys, settled, origin().yaw, TURN);
        return rows != null && lands(rows) ? rows : null;
    }

    private List<InputRow> calmRows(int[] keys, float[] yaws) {
        List<InputRow> held = rows(keys, yaws);
        List<InputRow> turned = build(keys, yaws, origin().yaw, TURN);
        return lands(turned) && (held == null || worth(turned) < worth(held)) ? turned : held;
    }

    private List<InputRow> settledTurns(int[] keys, float[] yaws, float startYaw) {
        double[] wanted = path(build(keys, yaws, startYaw, LOCKED));
        Random random = new Random(TURN_SEED);
        int[] cells = new int[yaws.length];
        int depth = 0;
        double drift = 0.0;
        for (int i = 0; i < TURN_TRIES && !writtenOut(); i++) {
            boolean fresh = i % TURN_RESTART == 0;
            int[] tried = fresh ? new int[yaws.length] : nudged(cells, depth, random);
            float[] moved = yaws.clone();
            for (int k = 0; k < moved.length; k++) {
                moved[k] = tried[k] == 0 ? yaws[k] : (float) (yaws[k] + tried[k] * FacingTurn.CELL);
            }
            List<InputRow> rows = build(keys, moved, startYaw, TURN);
            if (lands(rows)) {
                return rows;
            }
            double[] path = path(rows);
            int reached = follows(path, wanted);
            double off = 0.0;
            for (int k = 0; k < 3 * reached; k++) {
                off = Math.max(off, Math.abs(path[k] - wanted[k]));
            }
            if (fresh || reached > depth || reached == depth && off <= drift) {
                depth = reached;
                drift = off;
                cells = tried;
            }
        }
        return null;
    }

    private static int[] nudged(int[] cells, int depth, Random random) {
        int[] out = cells.clone();
        int range = Math.min(depth + 1, out.length);
        for (int k = random.nextInt(TURN_MOVES) + 1; k > 0; k--) {
            int at = random.nextInt(range);
            int step = TURN_STEPS[random.nextInt(TURN_STEPS.length)] * (random.nextBoolean() ? 1 : -1);
            nudge(out, at, step);
            if (random.nextBoolean()) {
                nudge(out, Math.max(0, at - 1 - random.nextInt(TURN_PAIR)), -step);
            }
        }
        return out;
    }

    private static void nudge(int[] cells, int at, int step) {
        cells[at] = Math.max(-TURN_CELLS, Math.min(TURN_CELLS, cells[at] + step));
    }

    private static int follows(double[] path, double[] wanted) {
        int i = 0;
        while (i < path.length && Math.abs(path[i] - wanted[i]) < TURN_DRIFT) {
            i++;
        }
        return i / 3;
    }

    public boolean lands(List<InputRow> rows) {
        Movement189 movement = Movement189.on(world);
        FastSimulator sim = new FastSimulator(movement);
        sim.restoreCheckpoint(start);
        int tick = 0;
        for (InputRow row : rows) {
            sim.applyInput(row);
            movement.world(worldAt(tick++));
            sim.tick();
        }
        return goal.reached(RouteProbe.read(sim));
    }

    private FastPlayer origin() {
        FastPlayer p = ((FastSimulator.State) start).player.copy();
        p.turnRate = came;
        if (template != null) {
            p.speed = template.getSpeedAmplifier();
            p.jumpBoost = template.getJumpBoostAmplifier();
            p.slowness = template.getSlownessAmplifier();
        }
        return p;
    }

    WaveSearch.Goal reach() {
        return reach(goal);
    }

    static WaveSearch.Goal reach(final RouteGoal goal) {
        AABB r = goal.region();
        final double x0 = r.min.x - EDGE;
        final double x1 = r.max.x + EDGE;
        final double z0 = r.min.z - EDGE;
        final double z1 = r.max.z + EDGE;
        final double y0 = r.min.y - HEIGHT_SLACK;
        final double y1 = r.max.y + HEIGHT_SLACK;
        final boolean grounded = goal.needsGround();
        return new WaveSearch.Goal() {
            @Override
            public boolean reached(FastPlayer p) {
                if (grounded && (!p.onGround || p.posX < x0 || p.posX > x1 || p.posZ < z0 || p.posZ > z1 || p.posY < y0
                        || p.posY > y1)) {
                    return false;
                }
                return goal.reached(probe(p));
            }
        };
    }

    private double[] box(FastPlayer origin) {
        AABB r = PlanArea.closed(goal.region(), origin);
        double y = Math.max(r.min.y, Math.min(r.max.y, origin.posY));
        return new double[]{r.min.x, r.max.x, r.min.z, r.max.z, y};
    }

    private static double finite(double v, double fallback) {
        return Double.isInfinite(v) || Double.isNaN(v) ? fallback : v;
    }

    private static RouteProbe probe(FastPlayer p) {
        return new RouteProbe(new Vec3dCore(p.posX, p.posY, p.posZ), new Vec3dCore(p.motionX, p.motionY, p.motionZ),
                p.onGround, p.sprinting, p.sneaking, p.collidedHorizontally, medium(p.medium), p.yaw);
    }

    private static Medium medium(int flags) {
        if (flags == 0) {
            return Medium.NONE;
        }
        return Medium.fromFlags((flags & Movement189.MEDIUM_WEB) != 0, (flags & Movement189.MEDIUM_WATER) != 0,
                (flags & Movement189.MEDIUM_LAVA) != 0, (flags & Movement189.MEDIUM_LADDER) != 0,
                (flags & Movement189.MEDIUM_SOUL_SAND) != 0);
    }

    private List<InputRow> build(int[] keys, float[] yaws, float startYaw, int mode) {
        List<InputRow> rows = new ArrayList<InputRow>(keys.length);
        float facing = startYaw;
        for (int i = 0; i < keys.length; i++) {
            InputRow row = new InputRow();
            if (template != null) {
                row.copyEffectsFrom(template);
                row.setHotbarSlot(template.getHotbarSlot());
            }
            int k = keys[i];
            row.setKeyActive(InputRow.Key.W, (k & FastMovement.W) != 0);
            row.setKeyActive(InputRow.Key.S, (k & FastMovement.S) != 0);
            row.setKeyActive(InputRow.Key.A, (k & FastMovement.A) != 0);
            row.setKeyActive(InputRow.Key.D, (k & FastMovement.D) != 0);
            row.setKeyActive(InputRow.Key.JUMP, (k & FastMovement.JUMP) != 0);
            row.setKeyActive(InputRow.Key.SNEAK, (k & FastMovement.SNEAK) != 0);
            row.setKeyActive(InputRow.Key.SPRINT, (k & FastMovement.SPRINT) != 0);
            if (mode == LOCKED) {
                row.setYaw(Float.valueOf(yaws[i]));
                row.setYawLocked(true);
            } else if (mode == TURN || (k & MOVE_KEYS) != 0) {
                float delta = FacingTurn.to(facing, yaws[i]);
                row.setYaw(delta == 0f ? null : Float.valueOf(delta));
                facing += delta;
            }
            rows.add(row);
        }
        return rows;
    }


    public volatile long swapWorkCap = 20_000_000L;

    private volatile ContactSwap swapLane;
    private volatile java.util.function.BooleanSupplier swapRests = () -> false;
    private volatile List<InputRow> swapSeen;

    public boolean swapRests() {
        ContactSwap swap = swapLane;
        return swap == null || swap.resting();
    }

    public String swapNote() {
        ContactSwap swap = swapLane;
        return swap == null ? "" : String.format(Locale.ROOT, "contact swap %.1fM work, %.1fM sims", swap.worked() / 1.0e6, swap.simmed() / 1.0e6);
    }

    public void swapLane(java.util.function.Supplier<List<InputRow>> newest, Consumer<List<InputRow>> onBest, int threads) {
        List<InputRow> first = newest.get();
        if (cancelled || first == null || first.isEmpty() || !goal.needsGround()) {
            return;
        }
        ContactSwap.Config config = new ContactSwap.Config();
        config.maxWork = swapWorkCap;
        config.threads = threads;
        config.cancelled = () -> cancelled;
        config.stay = () -> !cancelled;
        config.rests = swapRests;
        config.lines = config.lines;
        swapSeen = first;
        config.routes = swap -> {
            List<InputRow> rows = newest.get();
            if (rows != swapSeen) {
                int[] keys = new int[rows.size()];
                float[] yaws = new float[rows.size()];
                played(rows, keys, yaws);
                swap.add(keys, yaws);
                swapSeen = rows;
            }
        };
        config.onRoute = (k, y) -> {
            List<InputRow> built = rows(k, y);
            if (built != null) {
                onBest.accept(built);
            }
        };
        int[] keys = new int[first.size()];
        float[] yaws = new float[first.size()];
        played(first, keys, yaws);
        ContactSwap swap = new ContactSwap(world, worlds, origin(), goal, config);
        swapLane = swap;
        swap.improve(keys, yaws);
    }







}
