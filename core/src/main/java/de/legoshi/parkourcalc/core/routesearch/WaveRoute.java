package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.fastsim.FacingTurn;
import de.legoshi.parkourcalc.core.fastsim.FastMovement;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.TurnSmooth;
import de.legoshi.parkourcalc.core.fastsim.WaveSearch;
import de.legoshi.parkourcalc.core.fastsim.WaveYaw;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;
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
    private static final int SHELF = 5;

    private final FastWorld world;
    private final Checkpoint start;
    private final RouteGoal goal;
    private final InputRow template;
    private FastWorld[] worlds;
    private int threads = Math.max(1, Runtime.getRuntime().availableProcessors());
    private int started = threads;
    private volatile int wide;
    private float came;
    private volatile boolean cancelled;
    private volatile long wrapUntil;
    private volatile long writeUntil;
    private static final long LAST_WRITE_NANOS = 400L * 1_000_000L;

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
        return this;
    }

    public WaveRoute planned(PlanSearch search) {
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
    }

    public WaveRoute came(float turn) {
        came = turn;
        return this;
    }

    public WaveRoute threads(int count) {
        this.threads = count;
        return this;
    }




    public volatile long lastNanos;
    public volatile String calmNote = "";
    private int viaTick;
    private double[] via;
    public volatile List<List<InputRow>> calmChoices = new ArrayList<List<InputRow>>();
    public volatile CalmerLength.Result calmerLength;
    public volatile boolean seeksCalmerLength = true;
    public volatile List<InputRow> slower;
    public volatile Runnable onCalmed = () -> {};

    public List<InputRow> calm(List<InputRow> rows) {
        return calm(rows, false);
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
        PlanForward known = null;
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
        config.threads = RouteSmoothing.THREADS;
        config.nanos = RouteSmoothing.longerNanos(shown.size() + 1);
        config.cancelled = this::wrappedUp;
        CalmerLength longer = new CalmerLength(world, worlds, origin(), goal, this::smootherCalm, config);
        PlanCalm.Result calm = longer.seek(routes, known);
        List<InputRow> rows = calm == null ? null : calmRows(calm.keys, calm.yaws);
        offer(longer, rows, shown, shortest);
    }

    private RouteShelf shelf;
    private List<InputRow> shownBefore;

    public void continues(WaveRoute earlier) {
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
        }
    }


    private static final int LEAN_CREW = 4;
    private static final int LEAN_LONG_CREW = 8;
    private boolean slim;
    private final StringBuilder steps = new StringBuilder();
    private long stepsFrom;
    private int length;


    private void step(String name, double score) {
        steps.append(String.format(Locale.ROOT, "%s %.1f x%d, ", name, (System.nanoTime() - stepsFrom) / 1e9, crew()));
    }

    private void step(String name) {
        step(name, shelf == null ? -1.0 : Math.min(999.0, shelf.least()));
    }

    private List<InputRow> calmed(List<InputRow> rows, boolean quick, int all) {
        calmChoices = new ArrayList<List<InputRow>>();
        calmerLength = null;
        length = rows == null ? 0 : rows.size();
        slim = true;
        steps.setLength(0);
        stepsFrom = System.nanoTime();
        shelf = new RouteShelf(SHELF);
        boolean over = wrappedUp();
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
        return quick ? smoothed(keys, yaws) : lastSmoothed(rows, keys, yaws);
    }

    private List<InputRow> smoothed(int[] keys, float[] yaws) {
        WaveYaw.dropIdleJumps(world, worlds, origin(), keys, yaws);
        long core = lastNanos > 0L ? lastNanos : RouteSmoothing.coreNanos(keys.length);
        RouteSmoother.Task task = new RouteSmoother.Task(world, worlds, origin(), reach(), calmRect(), viaTick, via, keys, yaws,
                Math.min(threads, RouteSmoothing.THREADS), core, this::wrappedUp);
        calmNote = new RouteSmoothing(new SmootherChain(), task, this::writtenOut, this::show).run();
        return calmChoices.isEmpty() ? null : calmChoices.get(0);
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
            RouteSmoothing round = new RouteSmoothing(new SmootherChain(), task, this::writtenOut, this::show);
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
                RouteSmoothing rescue = new RouteSmoothing(new DualSmoother(), again, this::writtenOut, this::show);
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
        if (!wrappedUp()) {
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
