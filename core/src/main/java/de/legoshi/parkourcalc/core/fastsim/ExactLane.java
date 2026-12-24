package de.legoshi.parkourcalc.core.fastsim;

import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Collectors;

public final class ExactLane implements Runnable {


    public interface Door {
        boolean found(int[] keys, float[] yaws);
    }

    public static final class Config {
        public int threads = 1;
        public int alone = 1;
        public long nanos = 60_000L * 1_000_000L;
        public long firstNanos = 1_500L * 1_000_000L;
        public long bytes = Math.min(250_000_000L, Runtime.getRuntime().maxMemory() / 8);
        public long hungerNanos = 4_000L * 1_000_000L;
        public int most = 120;
        public int longest = Integer.MAX_VALUE;
        public String decides = ExactDuel.WALK;
        public long freeNanos;
        public int longFrom = 100;
        public long thinNanos;
        public BooleanSupplier stopped = () -> false;
        public BooleanSupplier searching = () -> false;
        public BooleanSupplier improving = () -> false;
        public BooleanSupplier quiet = () -> false;
        public BooleanSupplier calming = () -> false;
        public BooleanSupplier memoryFull = () -> false;
        public BooleanSupplier rests = () -> false;
        public Runnable changed = () -> { };
        public Door door;
        public boolean presses;
        public Predicate<List<InputRow>> landed = rows -> false;
        public ExactMemory memory = new ExactMemory();
    }

    private static final int NOTE_MOST = 8_000;
    private static final long HASTY_NANOS = 2_000_000L;
    private static final int HASTY_MOST = 50;
    private static final long POLL_MILLIS = 20L;
    private static final int GLANCE_MOST = 45;
    private static final int QUICK_TICKS = 30;
    private static final int STEP = 3;
    private static final int STEP_MOST = 24;
    private static final int FREE_BEFORE = 15;
    private static final double REST_NEAR = 0.3;
    private static final double EQUAL = 1.0e-4;
    private static final int THIN_SHARE = 4;
    private static final int FREE_ROOM = 6;
    private static final long FAR_NANOS = 12_000L * 1_000_000L;
    private static final double QUICK_SECONDS = 0.25;
    private static final double SLOW_SECONDS = 4.0;
    private static final double LEAST_SECONDS = 3.0;
    private static final double PATIENCE = 10.0;
    private static final long BOX_BYTES = 400L;
    private static final double BESIDE = 0.3 + 1.0e-6;
    private static final double SAME_HEIGHT = ExactCase.GOAL_TOLERANCE;
    private static final int NONE = Integer.MAX_VALUE;

    private final FastWorld world;
    private final FastWorld[] timeline;
    private final FastPlayer start;
    private final AABB goal;
    private final Supplier<List<InputRow>> route;
    private final Config config;
    private final long began = System.nanoTime();
    private final StringBuffer log = new StringBuffer();
    private volatile ExactVerdict verdict = new ExactVerdict(ExactVerdict.State.ASKING, 0, 0, "", 0.0);
    private volatile boolean full;
    private int refused;
    private int ceiling = NONE;
    private int glanced = NONE;
    private int hopeless;
    private int cut = NONE;
    private int hunted = NONE;
    private int step = STEP;
    private double lastSeconds;
    private double height;
    private int above = NONE;
    private boolean lookedUp;
    private volatile boolean closed;
    private final List<Walker> walkers = new ArrayList<Walker>();
    private final List<Thin> thins = new ArrayList<Thin>();
    private volatile int own;

    public ExactLane(FastWorld world, FastWorld[] timeline, FastPlayer start, AABB goal, Supplier<List<InputRow>> route, Config config) {
        this.world = world;
        this.timeline = timeline;
        this.start = start.copy();
        this.goal = widened(goal);
        this.route = route;
        this.config = config;
    }

    @Override
    public void run() {
        ExactVerdict.State end = ExactVerdict.State.SPENT;
        String why = "";
        try {
            why = notCovered();
            end = why.isEmpty() ? ask() : ExactVerdict.State.NOT_COVERED;
        } catch (CancellationException e) {
            why = "stopped";
        } catch (InterruptedException e) {
            why = "stopped";
            Thread.currentThread().interrupt();
        } catch (OutOfMemoryError e) {
            why = "out of memory";
        } catch (Throwable e) {
            end = ExactVerdict.State.NOT_COVERED;
            why = e instanceof IllegalStateException ? e.getMessage() : String.valueOf(e.getCause() == null ? e : e.getCause());
        }
        closed = true;
        for (Thin thin : thins) thin.end();
        for (Walker walker : walkers) walker.end();
        List<InputRow> rows = route.get();
        if (rows != null && steady(rows) && refused > 0 && !config.presses) config.memory.along(world, timeline, replay(rows), goal);
        say(end, end == ExactVerdict.State.SPENT && why.isEmpty() ? "time is over" : why);
    }

    private ExactVerdict.State ask() throws Exception {
        refused = config.memory.refused(world, timeline, start, goal);
        if (refused > 0) {
            note("%d known", refused);
            say(ExactVerdict.State.ASKING, "");
        }
        long turned = System.nanoTime();
        int hasty = 0;
        while (true) {
            check();
            long now = System.nanoTime();
            hasty = now - turned < HASTY_NANOS ? hasty + 1 : 0;
            turned = now;
            if (hasty > HASTY_MOST) Thread.sleep(1L);
            if (config.memoryFull.getAsBoolean() && !late()) {
                Thread.sleep(POLL_MILLIS);
                continue;
            }
            if (config.rests.getAsBoolean()) {
                Thread.sleep(POLL_MILLIS);
                continue;
            }
            int best = ticks();
            if (best > 0 && !steady(route.get())) throw new IllegalStateException("movement effects change on the way");
            if (best > 0 && refused >= best - 1) {
                boolean there = arrives(route.get());
                if (there && refused >= best) throw new IllegalStateException("a route of " + best + " ticks where " + refused + " were refused");
                if (there) {
                    return ExactVerdict.State.SETTLED;
                }
                if (!config.searching.getAsBoolean()) throw new IllegalStateException("the route ends at another height");
            }
            int horizon = best <= 0 ? first() : best > config.longest || best > QUICK_TICKS && improving() ? 0 : next(best);
            if (horizon <= 0) {
                boolean done = best > 0 && refused >= highest(best);
                if (done && verdict.state != ExactVerdict.State.OPEN) say(ExactVerdict.State.OPEN, "");
                if (done && !config.searching.getAsBoolean()) return ExactVerdict.State.OPEN;
                Thread.sleep(POLL_MILLIS);
                continue;
            }
            if (late()) return ExactVerdict.State.SPENT;
            boolean glance = horizon == best - 1 && glances(best);
            if (glance) glanced = horizon;
            boolean last = horizon >= cut;
            put(horizon, glance ? config.firstNanos : last ? config.nanos : (long) (1.0e9 * Math.max(LEAST_SECONDS, PATIENCE * lastSeconds)), glance);
        }
    }

    private boolean late() {
        return System.nanoTime() - began > config.nanos && !config.searching.getAsBoolean();
    }

    private int highest(int best) {
        return Math.min(Math.min(best, ceiling) - 1, config.most);
    }

    private int first() {
        long hungry = System.nanoTime() - began - config.hungerNanos;
        return 0;
    }

    private boolean glances(int best) {
        return best <= GLANCE_MOST && glanced > best - 1;
    }

    int next(int best) {
        return climb(best);
    }

    private int climb(int best) {
        int top = highest(best);
        if (top <= refused) return 0;
        if (top == best - 1 && glances(best)) return top;
        int limit = Math.min(top, cut - 1);
        if (limit <= refused) return top - refused <= STEP ? top : refused + 1;
        int from = Math.max(refused, hopeless);
        int most = cut == NONE || from >= cut ? step : Math.min(step, Math.max(1, (cut - from) / 2));
        return Math.min(limit, from + most);
    }

    private final class Walker extends Thread {

        private final Supplier<Free> next;
        private final boolean aside;
        private final List<Free> ended = new ArrayList<Free>();

        private Walker(Supplier<Free> next, boolean aside) {
            super("route-exact-free");
            this.next = next;
            this.aside = aside;
            setDaemon(true);
            setPriority(Thread.currentThread().getPriority());
        }

        private void end() {
            try {
                join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        @Override
        public void run() {
            for (Free free = next.get(); free != null; free = next.get()) {
                free.aside = aside;
                free.run();
                synchronized (ended) {
                    ended.add(free);
                }
                if (aside && smooths()) return;
            }
        }
    }



    private final class Thin extends Thread {

        private final Way way;
        private final int crowd;
        private final double wide;
        private final int less;
        private final int walkers;
        private final ExactSlack.Spot spot;
        private volatile Rest rest;
        private final int at;
        private final int to;
        private int from;
        private volatile boolean ended;
        private volatile boolean waited;
        private List<ExactLand.Move> moves = Collections.emptyList();
        private double seconds;

        private Thin(Way way, int crowd, double wide, int less, int walkers) {
            super("route-exact-beside");
            this.walkers = walkers;
            this.wide = wide;
            this.less = less;
            this.way = way;
            this.crowd = crowd;
            spot = null;
            at = 0;
            to = way.ticks();
            from = 0;
            rest = null;
        }

        private Thin(Way way, int crowd, ExactSlack.Spot spot) {
            super("route-exact-open");
            this.way = way;
            this.crowd = crowd;
            this.spot = spot;
            walkers = 1;
            wide = 0.0;
            at = spot.from;
            to = ExactWindow.end(way.states, at, spot.wide);
            from = Math.max(0, at - FREE_BEFORE);
            less = Math.max(1, Math.min(spot.less, (to - at) / FREE_ROOM));
            rest = new Rest(way, from);
        }

        @Override
        public void run() {
            long since = System.nanoTime();
            int best = way.ticks();
            try {
                if (look(best) && from < at) {
                    from = at;
                    rest = new Rest(way, from);
                    look(best);
                }
            } catch (CancellationException e) {
            } catch (Throwable e) {
            }
            seconds = (System.nanoTime() - since) / 1.0e9;
        }

        private boolean look(int best) throws Exception {
            BooleanSupplier stop = new Halt(() -> ended || over() || tooBig() || late() || (spot != null ? rest.lost() : ticks() <= best - less) || waits());
            FastWorld[] later = later(from);
            ExactWindow window = new ExactWindow(later, later == null ? world : later[0], way.states.subList(from, best + 1), target(), stop);
            window.thin = wide;
            if (spot != null) window.round = 1;
            window.walkers = walkers;
            window.decides = config.decides;
            window.watch = new Load(crowd);
            if (spot != null) window.renew(rest);
            window.ask(at - from, to - from, less, spot != null ? FAR_NANOS : less > 1 && crowd < 2 * THIN_SHARE ? config.thinNanos / 2L : config.thinNanos);
            moves = window.moves;
            return window.tight && moves.isEmpty();
        }

        private boolean waits() {
            if (smooths()) waited = true;
            return waited;
        }

        private void end() {
            ended = true;
            try {
                join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private boolean improving() {
        int best = ticks();
        return best != own && best < config.longFrom && config.improving.getAsBoolean();
    }

    private boolean smooths() {
        return config.calming.getAsBoolean() && ticks() < config.longFrom;
    }

    private int crew() {
        if (smooths() || ticks() <= 0 && config.searching.getAsBoolean()) return 1;
        return config.searching.getAsBoolean() && !config.quiet.getAsBoolean() && ticks() != own && ticks() < config.longFrom ? config.threads : Math.max(config.threads, config.alone);
    }

    private final class Rest implements ExactWindow.Rest {

        private final Way way;
        private final int from;
        private int landing;
        private List<InputRow> seen;
        private Way live;
        private Way used;
        private int liveSooner;
        private int sooner;
        private boolean lost;

        private Rest(Way way, int from) {
            this.way = way;
            this.from = from;
            live = way;
            used = way;
            seen = way.rows;
        }

        private synchronized boolean lost() {
            List<InputRow> rows = route.get();
            if (lost || rows == null || rows == seen) return lost;
            seen = rows;
            if (rows.size() >= live.ticks()) return false;
            Way now = landing > 0 ? new Way(rows) : null;
            int by = now == null || now.clicks ? -1 : sooner(now);
            if (by < 0) {
                lost = true;
            } else {
                live = now;
                liveSooner = by;
            }
            return lost;
        }

        private int sooner(Way now) {
            int gained = way.ticks() - now.ticks();
            int by = landing == way.ticks() ? gained : nearest(now, landing, gained);
            if (by <= 0) return by;
            return by <= from && nearest(now, from, gained) == by ? by : -1;
        }

        private int nearest(Way now, int tick, int gained) {
            FastPlayer q = way.states.get(tick);
            int best = -1;
            double least = Double.MAX_VALUE;
            for (int by = 0; by <= Math.min(gained, tick); by++) {
                if (tick - by >= now.states.size()) continue;
                FastPlayer p = now.states.get(tick - by);
                double away = Math.abs(p.posX - q.posX) + Math.abs(p.posY - q.posY) + Math.abs(p.posZ - q.posZ);
                if (away >= least) continue;
                least = away;
                best = beside(p, q) ? by : -1;
            }
            return best;
        }

        @Override
        public synchronized boolean moved() {
            return lost() || live != used;
        }

        @Override
        public synchronized boolean passed(int less) {
            return !lost() && live != used && live.ticks() <= used.ticks() - less;
        }

        @Override
        public synchronized List<FastPlayer> follow(int joint) {
            landing = joint > 0 ? from + joint : way.ticks();
            if (lost()) return null;
            used = live;
            sooner = liveSooner;
            if (sooner > 0 || landing == way.ticks()) return used.states.subList(from - sooner, used.states.size());
            List<FastPlayer> out = new ArrayList<FastPlayer>(way.states.subList(from, landing));
            out.addAll(used.states.subList(landing, used.states.size()));
            return out;
        }

        @Override
        public synchronized FastWorld[] timeline() {
            return later(from - sooner);
        }

        @Override
        public synchronized int[] keys() {
            int[] out = Arrays.copyOfRange(used.keys, start(), used.keys.length);
            if (sooner == 0) System.arraycopy(way.keys, from, out, 0, landing - from);
            return out;
        }

        @Override
        public synchronized float[] yaws() {
            float[] out = Arrays.copyOfRange(used.yaws, start(), used.yaws.length);
            if (sooner == 0) System.arraycopy(way.yaws, from, out, 0, landing - from);
            return out;
        }

        private synchronized int start() {
            return from - sooner;
        }

        private synchronized boolean hand(List<ExactLand.Move> moves) {
            return start() + moves.size() < ticks() && open(moves, start(), sooner > 0 ? used : way);
        }
    }

    private FastWorld[] later(int from) {
        return timeline == null ? null : Arrays.copyOfRange(timeline, Math.min(from, timeline.length - 1), timeline.length);
    }

    private static boolean beside(FastPlayer a, FastPlayer b) {
        return a.onGround == b.onGround && Math.abs(a.posY - b.posY) <= SAME_HEIGHT && Math.abs(a.posX - b.posX) <= REST_NEAR && Math.abs(a.posZ - b.posZ) <= REST_NEAR;
    }

    private final class Free implements Runnable {

        private final Way way;
        private final int at;
        private final int to;
        private int from;
        private final int round;
        private final int wide;
        private final int less;
        private final int crowd;
        private final AtomicBoolean done;
        private List<ExactLand.Move> moves = Collections.emptyList();
        private String said = "cut";
        private double seconds;
        private long nanos;
        private boolean aside;
        private boolean taken;
        private boolean lost;
        private boolean shifted;
        private volatile Rest rest;

        private Free(Way way, int at, int wide, int round, int less, int crowd, AtomicBoolean done) {
            this.way = way;
            this.crowd = crowd;
            this.round = round;
            this.wide = wide;
            this.at = at;
            this.done = done;
            to = ExactWindow.end(way.states, at, wide);
            from = Math.max(0, at - FREE_BEFORE);
            this.less = Math.max(1, Math.min(less, (to - at) / FREE_ROOM));
            rest = new Rest(way, from);
        }

        @Override
        public void run() {
            long since = System.nanoTime();
            try {
                ask(since);
            } catch (CancellationException e) {
                said = "cut in the setup";
            } catch (Throwable e) {
                done.set(true);
            }
            seconds = (System.nanoTime() - since) / 1.0e9;
        }

        private void ask(long since) throws Exception {
            int best = way.ticks();
            nanos = ExactWindow.nanos(config.freeNanos, round, ExactWindow.tube(wide) && ExactWindow.climbs(way.states, at, to));
            if (!look(best, nanos - (System.nanoTime() - since)) || from == at) return;
            from = at;
            rest = new Rest(way, from);
            look(best, nanos);
            if (said.startsWith("no")) said = ExactWindow.CLOSE;
        }

        private boolean look(int best, long nanos) throws Exception {
            BooleanSupplier stop = new Halt(() -> over() || tooBig() || late() || rest.lost() || aside && smooths());
            FastWorld[] later = later(from);
            FastWorld there = later == null ? world : later[0];
            ExactWindow window = new ExactWindow(later, there, way.states.subList(from, best + 1), target(), stop);
            window.round = round;
            window.tube = ExactWindow.tube(wide);
            window.decides = config.decides;
            window.watch = new Load(crowd);
            window.renew(rest);
            window.ask(at - from, to - from, less, nanos);
            moves = window.moves;
            said = window.said;
            lost = rest.lost();
            shifted = rest.start() < from;
            taken = !moves.isEmpty() && rest.hand(moves);
            return window.tight && moves.isEmpty() && !lost;
        }
    }

    private ExactRun run(ExactCase problem, BooleanSupplier stop, ExactDuel end) {
        ExactRun run = new ExactRun(problem);
        run.threads = crew();
        run.stopped = stop;
        run.watch = new Load(1);
        run.decide = end;
        run.passes = run.passes.stream().filter(pass -> !pass.paired).collect(Collectors.toList());
        return run;
    }

    private void put(int horizon, long nanos, boolean glance) throws Exception {
        long since = System.nanoTime();
        full = false;
        BooleanSupplier stop = new Halt(() -> over() || tooBig() || late() || overtaken(horizon) || System.nanoTime() - since > nanos);
        ExactCase problem;
        try {
            problem = new ExactCase(timeline, world, start, target(), horizon, true, modes(target(), horizon), stop, () -> above(stop));
        } catch (CancellationException e) {
            note("%d %s in the setup %.2fs", horizon, full ? "too big" : "cut", (System.nanoTime() - since) / 1.0e9);
            if (!glance || full) unfinished(horizon);
            return;
        }
        boolean known = !problem.leavesWorld && covers(problem.region);
        if (!known) {
            unknown(horizon);
            note("%d leaves the known blocks %s", horizon, problem.leavesWorld ? problem.beyond : new ExactWorlds(timeline, world, horizon).unseen(problem.region));
            return;
        }
        hopeless = Math.max(hopeless, Math.min(horizon, problem.least()) - 1);
        ExactDuel end = null;
        ExactRun run = run(problem, stop, end);
        long left = nanos - (System.nanoTime() - since);
        ExactReport report = run.run(Math.max(1L, left));
        double seconds = (System.nanoTime() - since) / 1.0e9;
        if (report.refused >= horizon && !known) {
            hopeless = Math.max(hopeless, horizon);
            note("%d no in the known blocks %.2fs %d", horizon, seconds, report.nodes);
            return;
        }
        if (report.refused >= horizon) {
            refuse(horizon, problem.region);
            lastSeconds = seconds;
            step = seconds < QUICK_SECONDS ? Math.min(STEP_MOST, 2 * step) : seconds > SLOW_SECONDS ? 1 : STEP;
            if (cut <= horizon) cut = NONE;
            note("%d no %.2fs %d", horizon, seconds, report.nodes);
            say(ExactVerdict.State.ASKING, "");
            return;
        }
        if (known && report.open != null && report.certain()) refuse(report.open.ticks() - 1, problem.region);
        boolean stopped = report.stopped || stop.getAsBoolean();
        String state = !known ? "beyond the known blocks" : full ? "too big" : stopped ? "cut" : report.open == null ? "not covered" : "open";
        note("%d %s%s %.2fs %d", horizon, state, report.open == null ? "" : " at " + report.open.ticks(), seconds, report.nodes);
        say(ExactVerdict.State.ASKING, "");
        if (glance && stopped) return;
        if (stopped) {
            unfinished(horizon);
            return;
        }
        ceiling = Math.min(ceiling, horizon);
        hunted = Math.min(hunted, horizon);
    }

    private int above(BooleanSupplier stop) {
        if (!lookedUp) above = ExactCase.above(ExactWorlds.distinct(timeline, world, null, config.most + 1), start, target(), config.most, stop);
        lookedUp = true;
        return above;
    }

    private ProofSearch.Goal target() {
        return new ProofSearch.Goal(goal.min.x, goal.max.x, goal.min.z, goal.max.z, height, ExactCase.GOAL_TOLERANCE);
    }

    private boolean open(List<ExactLand.Move> moves, int from, Way before) {
        int[] keys = new int[from + moves.size()];
        float[] yaws = new float[keys.length];
        for (int t = 0; t < keys.length; t++) {
            keys[t] = t < from ? before.keys[t] : moves.get(t - from).keys;
            yaws[t] = t < from ? before.yaws[t] : moves.get(t - from).yaw;
        }
        boolean taken = config.door.found(keys, yaws);
        if (taken) own = keys.length;
        return taken;
    }

    private boolean tooBig() {
        if (!full && config.memoryFull.getAsBoolean()) full = true;
        return full;
    }

    private void unknown(int horizon) {
        ceiling = Math.min(ceiling, horizon);
        hunted = 0;
        step = Math.max(1, step / 2);
    }

    private void unfinished(int horizon) {
        if (overtaken(horizon)) return;
        if (full || horizon >= cut) {
            ceiling = Math.min(ceiling, horizon);
        } else {
            cut = horizon;
            step = Math.max(1, step / 2);
        }
    }

    private void refuse(int ticks, double[] region) {
        if (ticks <= refused) return;
        refused = ticks;
        config.memory.refuse(world, timeline, start, goal, ticks, region);
    }

    private boolean overtaken(int horizon) {
        int best = ticks();
        return best > 0 && best <= horizon;
    }

    private int ticks() {
        List<InputRow> rows = route.get();
        return rows == null ? 0 : rows.size();
    }

    private boolean steady(List<InputRow> rows) {
        for (InputRow row : rows) {
            if (row.getSpeedAmplifier() != start.speed || row.getSlownessAmplifier() != start.slowness || row.getJumpBoostAmplifier() != start.jumpBoost) return false;
        }
        return true;
    }

    List<FastPlayer> replay(List<InputRow> rows) {
        return new Way(rows).states;
    }

    private final class Way {

        private final List<InputRow> rows;
        private final List<FastPlayer> states = new ArrayList<FastPlayer>();
        private final int[] keys;
        private final float[] yaws;
        private final boolean clicks;

        Way(List<InputRow> rows) {
            this.rows = rows;
            keys = new int[rows.size()];
            yaws = new float[keys.length];
            states.add(start.copy());
            Movement189 model = new Movement189(world);
            FastSimulator sim = new FastSimulator(model);
            sim.restoreCheckpoint(new FastSimulator.State(start));
            boolean any = false;
            for (int i = 0; i < keys.length; i++) {
                InputRow row = rows.get(i);
                if (timeline != null) model.world(timeline[Math.min(i, timeline.length - 1)]);
                sim.applyInput(row);
                keys[i] = sim.keys();
                yaws[i] = sim.player().yaw;
                any |= row.isKeyActive(InputRow.Key.LEFT_CLICK) || row.isKeyActive(InputRow.Key.RIGHT_CLICK);
                sim.tick();
                states.add(sim.player().copy());
            }
            clicks = any;
        }

        int ticks() {
            return keys.length;
        }
    }

    private ExactWorldsModes modes(ProofSearch.Goal to, int horizon) {
        if (!config.presses) return null;
        return ExactWorldsPresses.modes(timeline, world, start, to, horizon, true);
    }

    boolean arrives(List<InputRow> rows) {
        if (config.landed.test(rows)) return true;
        List<FastPlayer> way = replay(rows);
        FastPlayer p = way.get(way.size() - 1);
        return p.onGround && Math.abs(p.posY - height) <= SAME_HEIGHT && p.posX >= goal.min.x && p.posX <= goal.max.x && p.posZ >= goal.min.z && p.posZ <= goal.max.z;
    }

    private boolean over() {
        return closed || config.stopped.getAsBoolean();
    }

    private void check() {
        if (over()) throw new CancellationException();
    }

    static final class Halt implements BooleanSupplier {

        private final BooleanSupplier reason;
        private volatile boolean halted;

        Halt(BooleanSupplier reason) {
            this.reason = reason;
        }

        @Override
        public boolean getAsBoolean() {
            if (!halted && reason.getAsBoolean()) halted = true;
            return halted;
        }
    }

    private final class Load implements ProofSearch.Watch {

        private final Map<ExactSetShape, Long> pairs = new IdentityHashMap<ExactSetShape, Long>();
        private final long most;
        private long bytes;

        private Load(int crowd) {
            most = config.bytes / Math.max(1, crowd);
        }

        private long bytes(ProofSet set) {
            if (set instanceof ProofBox) return BOX_BYTES;
            int plain = set.shape.angles * set.shape.width;
            long more = set.isPaired() ? pairs.computeIfAbsent(set.shape, s -> (long) s.pairs().product(new double[plain]).length) : 0L;
            return BOX_BYTES + 8L * (plain + more);
        }

        @Override
        public void layer(int tick, Collection<ProofSearch.Entry> entries) {
            if (tick == 0) bytes = 0L;
            for (ProofSearch.Entry e : entries) bytes += bytes(e.node.set);
            if (bytes > most) full = true;
        }
    }

    private String notCovered() {
        if (world.rules() != MovementRules.V1_8_9) return "only the 1.8.9 rules";
        for (double side : new double[] {goal.min.x, goal.max.x, goal.min.z, goal.max.z}) {
            if (Double.isInfinite(side) || Double.isNaN(side)) return "the goal has no end on one side";
        }
        TreeSet<Double> tops = new TreeSet<Double>();
        for (FastWorld w : worlds()) tops(w, goal.min.y - SAME_HEIGHT, goal.max.y + SAME_HEIGHT, tops);
        if (tops.isEmpty()) return "nothing to stand on in the goal";
        if (tops.last() - tops.first() > SAME_HEIGHT) return "the goal holds several heights";
        height = tops.first();
        return "";
    }

    private static AABB widened(AABB g) {
        double x = g.max.x - g.min.x < 2.0 * EQUAL ? EQUAL : 0.0;
        double z = g.max.z - g.min.z < 2.0 * EQUAL ? EQUAL : 0.0;
        return new AABB(new Vec3dCore(g.min.x - x, g.min.y, g.min.z - z), new Vec3dCore(g.max.x + x, g.max.y, g.max.z + z));
    }

    private List<FastWorld> worlds() {
        List<FastWorld> all = new ArrayList<FastWorld>();
        for (FastWorld w : timeline == null ? new FastWorld[] {world} : timeline) if (!all.contains(w)) all.add(w);
        return all;
    }

    private void tops(FastWorld w, double from, double to, TreeSet<Double> tops) {
        double low = Math.max(from, w.minY());
        double high = Math.min(to, w.maxY() + 1.0);
        for (int x = floor(goal.min.x - BESIDE); x <= floor(goal.max.x + BESIDE); x++) {
            for (int z = floor(goal.min.z - BESIDE); z <= floor(goal.max.z + BESIDE); z++) {
                for (int y = floor(low) - 1; y <= floor(high); y++) {
                    BlockKind kind = w.at(x, y, z);
                    for (int i = 0; i < kind.boxCount; i++) {
                        double top = y + kind.boxes[i * 6 + 4];
                        if (top >= low && top <= high && !buried(w, x, top, z)) tops.add(top);
                    }
                }
            }
        }
    }

    private static boolean buried(FastWorld w, int x, double top, int z) {
        int y = floor(top + SAME_HEIGHT);
        if (y > w.maxY() || Math.abs(top - y) > SAME_HEIGHT) return false;
        BlockKind above = w.at(x, y, z);
        if (above.boxCount != 1) return false;
        double[] b = above.boxes;
        return b[0] <= 0.0 && b[1] <= 0.0 && b[2] <= 0.0 && b[3] >= 1.0 && b[4] >= 1.0 && b[5] >= 1.0;
    }

    private boolean covers(double[] region) {
        for (FastWorld w : worlds()) {
            if (!(region[0] - 1.0 >= w.minX() && region[1] - 1.0 >= ExactWorlds.known(w) && region[2] - 1.0 >= w.minZ()
                    && region[3] + 1.0 <= w.maxX() && region[4] + 1.0 <= w.maxY() && region[5] + 1.0 <= w.maxZ())) return false;
        }
        return true;
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }

    private void note(String format, Object... values) {
        if (log.length() > NOTE_MOST) return;
        log.append(' ').append(String.format(Locale.ROOT, format, values)).append(',');
    }

    private void say(ExactVerdict.State state, String why) {
        verdict = new ExactVerdict(state, ticks(), refused, why, (System.nanoTime() - began) / 1.0e9);
        config.changed.run();
    }
}
