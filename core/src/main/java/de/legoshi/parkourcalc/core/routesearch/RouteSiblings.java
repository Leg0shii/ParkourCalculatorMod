package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;

final class RouteSiblings {

    interface Solver {
        PlanCalm.Result calm(int[] keys, float[] yaws, PlanCalm.Config config);
    }

    static final class Config {
        int threads = 1;
        long nanos;
        long steadyNanos = STEADY_NANOS;
        long extraNanos;
        long loneNanos;
        boolean calm;
        long quietNanos = QUIET_NANOS;
        long roughNanos;
        boolean touchesLast;
        long roundNanos = ROUND_NANOS;
        long dryNanos = DRY_NANOS;
        double rough = ROUGH;
        PlanForward ways;
        IntSupplier crew = () -> 0;
        BooleanSupplier cancelled = () -> false;
    }

    private static final boolean TIRES = Boolean.parseBoolean(System.getProperty("pkc.route.siblingTires", "true"));
    private static final int TOUCH_EACH = Integer.getInteger("pkc.route.touchEach", 6);
    private static final class Route {
        final int[] keys;
        final float[] yaws;
        double[] path;
        List<Integer> kind;
        double apart = Double.MAX_VALUE;
        PlanCalm.Result calm;
        int looks;
        boolean busy;

        Route(int[] keys, float[] yaws) {
            this.keys = keys;
            this.yaws = yaws;
        }

        double hope() {
            return busy ? Double.MAX_VALUE : calm.cost * Math.pow(TIRED, looks) * (looks == 1 ? SECOND_WORTH : 1.0);
        }
    }

    private static final double APART = Double.parseDouble(System.getProperty("pkc.route.siblingApart", "0.1"));
    private static final long LOOK_NANOS = Long.getLong("pkc.route.siblingLookMs", 100L) * 1_000_000L;
    private static final long LOOK_SQUARE = 1600L;
    private static final long ROUND_NANOS = Long.getLong("pkc.route.siblingRoundMs", 2000L) * 1_000_000L;
    private static final long OWN_NANOS = Long.getLong("pkc.route.siblingOwnMs", 4000L) * 1_000_000L;
    private static final long DRY_NANOS = Long.getLong("pkc.route.siblingDryMs", 1000L) * 1_000_000L;
    private static final long NOTHING_NANOS = Long.getLong("pkc.route.siblingNothingMs", 1000L) * 1_000_000L;
    private static final long QUIET_NANOS = Long.getLong("pkc.route.siblingQuietMs", 2500L) * 1_000_000L;
    private static final long LAST_NANOS = 800_000_000L;
    private static final int LONG = Integer.getInteger("pkc.route.stretchFrom", 45);
    private static final long STRETCH_NANOS = Long.getLong("pkc.route.stretchMs", 0L) * 1_000_000L;
    private static final double CALM_ENOUGH = 45.0;
    private static final double ROUGH = Double.parseDouble(System.getProperty("pkc.route.siblingRough", "300"));
    private static final double WILD = 900.0;
    private static final int STUBBORN = Integer.getInteger("pkc.route.siblingStubborn", 3);
    private static final long ROUGH_WAIT = Long.getLong("pkc.route.siblingWait", 6L);
    private static final double GAIN = 0.97;
    private static final long LONE_WAIT = Long.getLong("pkc.route.siblingLoneWait", 3L);
    private static final int FEW_KINDS = 2;
    private static final long LONE_ROUND = 1_200_000_000L;
    private static final long KIND_NANOS = 4_000_000_000L;
    private static final boolean GROWS = "true".equals(System.getProperty("pkc.route.siblingGrows"));
    private static final boolean OWN_WIDE = !"false".equals(System.getProperty("pkc.route.ownWide"));
    private static final double NEAR = 1.2;
    private static final long WORK = 1_000_000_000L;
    private static final int MOST_WAITING = 512;
    private static final int SHIFTED = -1;
    private static final int[][] CATCHES = {{0, 0, 0}, {1, 0, 0}, {0, 1, 2}, {1, 1, 2}};
    private static final int[][] LONE_CATCHES = {{0, 0, 0}, {0, 1, 2}, {1, 0, 0}, {1, 1, 2}};
    private static final int[] SHIFT = {SHIFTED, 0, 1};
    private static final double SHIFT_WORTH = 150.0;
    private static final boolean SHIFTS = !"false".equals(System.getProperty("pkc.route.siblingShifts"));
    private static final long AGAIN = 40L;
    private static final double TIRED = 1.08;
    private static final long SECOND = Long.getLong("pkc.route.siblingSecond", 5L);
    private static final double SECOND_WORTH = Double.parseDouble(System.getProperty("pkc.route.siblingSecondWorth", "0.8"));
    private static final double NEW_KIND_WORTH = Double.parseDouble(System.getProperty("pkc.route.siblingKindWorth", "0.6"));
    private static final double HEIGHTS = 100.0;
    private static final int SEEDS_APART = 1000;
    private static final long LONGER_AGAIN = Long.getLong("pkc.route.longerAgain", 3L);
    static final long STEADY_NANOS = Long.getLong("pkc.route.longerSteadyMs", 700L) * 1_000_000L;
    private static final long STUCK_NANOS = Long.getLong("pkc.route.longerStuckMs", 1000L) * 1_000_000L;

    private final FastWorld world;
    private final FastWorld[] worlds;
    private final FastPlayer origin;
    private final RouteGoal goal;
    private final Solver solver;
    private final Config config;
    private final long end;
    private final List<double[]> paths = new ArrayList<double[]>();
    private final List<Route> waiting = new ArrayList<Route>();
    private final List<Route> looked = new ArrayList<Route>();
    private final List<Route> stubborn = new ArrayList<Route>();
    private final List<Thread> crew = new ArrayList<Thread>();
    private final Map<List<Integer>, Integer> kinds = new HashMap<List<Integer>, Integer>();
    private final Set<List<Integer>> studied = new HashSet<List<Integer>>();
    private volatile long fresh;
    private volatile long first;
    private volatile boolean settled;
    private volatile boolean listing;
    private volatile long newKind;
    private volatile long quietNanos = QUIET_NANOS;
    private volatile BooleanSupplier roundOver = () -> false;
    private volatile long gained = System.nanoTime();
    private final long born = System.nanoTime();
    private final StringBuilder gains = new StringBuilder();
    private double bar = Double.MAX_VALUE;
    private int broken;
    private PlanForward base;
    private int ticks;
    private long deeper = AGAIN;
    private boolean longer;
    private volatile PlanCalm.Result best;
    private int landed;
    private int moved;
    private Aside aside;
    private int seen;
    private int calmed;
    private int again;
    private volatile boolean alone;
    private final StringBuilder note = new StringBuilder();
    private final StringBuilder stretched = new StringBuilder();
    private final RouteTouches touches;

    RouteSiblings(FastWorld world, FastWorld[] worlds, FastPlayer origin, RouteGoal goal, Solver solver, Config config) {
        this.world = world;
        this.worlds = worlds;
        this.origin = origin.copy();
        this.goal = goal;
        this.solver = solver;
        this.config = config;
        this.base = handed(config.ways);
        this.end = System.nanoTime() + config.nanos;
        touches = new RouteTouches(new RouteLanding(world, worlds, origin, goal, this::over), Math.max(1, config.threads / 2));
    }

    synchronized String note() {
        return String.format(Locale.ROOT, "%d land, %d apart of %d kinds, %d calmed, %d again by %d threads%s%s", landed, seen, kinds.size(), calmed, again, crew.size(), broken > 0 ? ", " + broken + " threw" : "", (config.ways == null ? "" : ", known map") + note + stretched + touches.note() + (gains.length() == 0 ? "" : ", bests" + gains));
    }

    PlanCalm.Result calmest(int[] keys, float[] yaws, PlanCalm.Result known) {
        if (keys.length > WindowRollout.MAX_TICKS || known != null && known.cost <= CALM_ENOUGH) {
            return known;
        }
        long start = System.nanoTime();
        ticks = keys.length;
        Route own = new Route(keys, yaws);
        play(own);
        paths.add(own.path);
        kinds.put(own.kind, 1);
        best = known;
        bar = known == null ? bar : known.cost;
        if (known != null) {
            own.calm = known;
            looked.add(own);
            touches.add(known);
        }
        boolean stretched = keys.length >= LONG && STRETCH_NANOS > 0L;
        quietNanos = stretched ? Math.max(QUIET_NANOS, STRETCH_NANOS) : config.quietNanos;
        hire(Math.max(1, config.threads - config.threads / 2 - (stretched ? 1 : 0)), null);
        if (stretched) {
            hire(1, own);
        }
        PlanCalm.Result from = known;
        round(known == null ? own : new Route(known.keys, known.yaws), config.roundNanos, null);
        boolean shifts = SHIFTS && shifts(own);
        if (shifts && base != null && alone() && !over()) {
            aside = new Aside(own);
            shifts = false;
        }
        around(own, from);
        PlanCalm.Result centre = known;
        while (OWN_WIDE && !over() && rough() && best != null && best != centre && (centre == null || best.cost < GAIN * centre.cost)) {
            centre = best;
            around(new Route(centre.keys, centre.yaws), centre);
        }
        if (shifts && !over() && !(TIRES && tired(start)) && (best == null || best.cost > SHIFT_WORTH)) {
            round(own, OWN_NANOS, SHIFT);
        }
        if (TIRES && tired(start)) {
            return settle();
        }
        hire(config.threads / 2, null);
        gained = Math.max(gained, System.nanoTime() - quietNanos + (stretched ? STRETCH_NANOS / 2 : Math.min(LAST_NANOS, quietNanos)));
        while (!over() && !quiet()) {
            pause();
        }
        return settle();
    }

    private void around(Route own, PlanCalm.Result from) {
        long began = System.nanoTime();
        int[][] catches = CATCHES;
        for (int next = 0; !over() && !tired(began) && (next == 0 || !quiet() || rough()) && (next < catches.length && (catches[next][1] == 0 || kinds() > 1 || rough()) || from != best); ) {
            PlanCalm.Result now = best;
            catches = next == 1 && (kinds() <= 1 && rough() || lone()) ? LONE_CATCHES : catches;
            if (next > 0 && now != from && (from == null || now.cost < GAIN * from.cost || next == catches.length || catches[next][1] > 0 && kinds() == 1 && catches != LONE_CATCHES)) {
                from = now;
                round(new Route(now.keys, now.yaws), config.roundNanos, null);
            } else {
                round(own, OWN_NANOS, catches[next++]);
            }
        }
    }

    PlanCalm.Result longer(List<PlanSearch.Given> known, int length, int mapped, PlanForward ways, double most) {
        ticks = length;
        deeper = LONGER_AGAIN;
        longer = true;
        base = handed(ways);
        for (PlanSearch.Given g : known) {
            enter(g.keys, g.yaws, true);
        }
        boolean waited = !waiting.isEmpty();
        hire(waited ? Math.max(1, config.threads) : Math.max(1, config.threads - config.threads / 2), null);
        BooleanSupplier done = () -> over() || calmEnough(most);
        PlanSearch.Config c = searching(done);
        c.mapTicks = mapped;
        c.threads = waited ? c.threads : Math.max(1, config.threads);
        c.given.addAll(known);
        PlanSearch[] running = new PlanSearch[1];
        long began = System.nanoTime();
        search(c, running);
        note.append(String.format(Locale.ROOT, ", first after %.1fs, searched %.1fs", first == 0L ? -1.0 : (first - began) / 1e9, (System.nanoTime() - began) / 1e9));
        if (Boolean.getBoolean("pkc.route.longerTrace")) {
            note.append(" {").append(running[0].note()).append("}");
        }
        hire(waited ? 0 : config.threads / 2, null);
        gained = Math.max(gained, System.nanoTime() - config.steadyNanos);
        while (!done.getAsBoolean() && System.nanoTime() - gained < Math.max(STUCK_NANOS, config.steadyNanos + STUCK_NANOS - STEADY_NANOS) && (kinds() > 0 || best != null)) {
            pause();
        }
        return settle();
    }

    synchronized int calmed() {
        return calmed;
    }

    private PlanForward handed(PlanForward ways) {
        return ways != null && ways.handed(this::over) ? ways : null;
    }

    PlanForward ways() {
        return base;
    }

    private boolean calmEnough(double most) {
        PlanCalm.Result now = best;
        return now != null && System.nanoTime() - gained > config.steadyNanos && CalmerLength.largest(origin.yaw, now.yaws) <= most;
    }

    private PlanCalm.Result settle() {
        settled = true;
        if (aside != null) {
            finish(aside.thread);
            note.append(aside.told);
        }
        List<Thread> all;
        synchronized (crew) {
            all = new ArrayList<Thread>(crew);
        }
        for (Thread t : all) {
            finish(t);
        }
        return best;
    }

    private PlanSearch.Config searching(BooleanSupplier cancelled) {
        PlanSearch.Config c = new PlanSearch.Config();
        c.threads = Math.max(1, config.threads / 2);
        c.leastTicks = ticks;
        c.maxTicks = ticks;
        c.maxWork = WORK;
        c.siblings = true;
        c.mapped = base;
        c.cancelled = cancelled;
        c.onRoute = this::offer;
        return c;
    }

    private boolean search(PlanSearch.Config c, PlanSearch[] running) {
        PlanSearch search = new PlanSearch(world, worlds, origin, goal, c);
        running[0] = search;
        try {
            search.run();
            if (base == null && search.firstPossibleTick() >= 0) {
                base = handed(search.ways());
                return true;
            }
        } catch (RuntimeException e) {
            note.append(", search threw ").append(e);
        }
        return false;
    }

    private void stretches(Route own) {
        long began = System.nanoTime();
        BooleanSupplier done = () -> over() || System.nanoTime() - Math.max(began, gained) > STRETCH_NANOS;
        while (!done.getAsBoolean()) {
            PlanCalm.Result from = best;
            BooleanSupplier stale = () -> done.getAsBoolean() || best != from && (from == null || best.cost < GAIN * from.cost);
            String ends;
            try {
                RouteStretches stretches = new RouteStretches(world, worlds, origin, goal, from == null ? own.keys : from.keys, from == null ? own.yaws : from.yaws, stale, this::offer);
                while (!stale.getAsBoolean() && stretches.step()) {
                    continue;
                }
                ends = stretches.note();
            } catch (RuntimeException e) {
                ends = "stretch threw " + e;
            }
            while (!stale.getAsBoolean() && !idle()) {
                pause();
            }
            synchronized (this) {
                stretched.append(String.format(Locale.ROOT, ", %s by %.1fs", ends, (System.nanoTime() - began) / 1e9));
            }
            if (best == from) {
                return;
            }
        }
    }

    private synchronized boolean idle() {
        return waiting.isEmpty();
    }

    private synchronized boolean alone() {
        return landed == moved;
    }

    private synchronized void move() {
        moved++;
    }

    private synchronized int kinds() {
        return kinds.size();
    }

    private boolean rough() {
        PlanCalm.Result now = best;
        return !longer && !config.calm && (now == null || now.cost > config.rough);
    }

    private boolean wild() {
        PlanCalm.Result now = best;
        return !longer && !config.calm && (now == null || now.cost > WILD);
    }

    private void hire(int threads, Route own) {
        synchronized (crew) {
            for (int i = 0; i < threads && !settled; i++) {
                Thread t = new Thread(() -> work(own), "pkc-route-sibling-" + crew.size());
                t.setDaemon(true);
                t.start();
                crew.add(t);
            }
        }
    }

    private void grow() {
        if (!GROWS || longer) {
            return;
        }
        synchronized (crew) {
            int wanted = config.crew.getAsInt();
            hire((listing ? wanted / 2 : wanted) - crew.size(), null);
        }
    }

    private boolean tired(long since) {
        return config.roughNanos > 0L && System.nanoTime() - Math.max(since, Math.max(gained, newKind)) > patience();
    }

    private boolean lone() {
        return config.loneNanos > 0L && wild() && kinds() <= FEW_KINDS;
    }

    private long patience() {
        long nanos = Math.max(config.roughNanos, quietNanos);
        if (lone()) {
            return Math.max(nanos * LONE_WAIT, config.loneNanos);
        }
        return wild() || (kinds() <= 1 || alone) && rough() ? nanos * LONE_WAIT : nanos;
    }

    private boolean quiet() {
        return System.nanoTime() - gained > (rough() ? patience() : quietNanos);
    }

    private boolean over() {
        return settled || config.cancelled.getAsBoolean() || left() < 0L;
    }

    private long left() {
        long now = System.nanoTime();
        if (now > end && lone()) {
            alone = true;
        }
        if (alone) {
            return end + (lone() ? config.loneNanos : rough() ? Math.min(config.loneNanos, Math.max(config.extraNanos, newKind + KIND_NANOS - end)) : 0L) - now;
        }
        long extra = config.extraNanos <= 0L ? 0L : wild() || newKind == 0L && rough() ? config.extraNanos : rough() ? Math.min(config.extraNanos, newKind + KIND_NANOS - end) : 0L;
        return end + Math.max(0L, extra) - now;
    }

    private void round(Route from, long nanos, int[] catches) {
        long began = System.nanoTime();
        AtomicLong ready = new AtomicLong(base == null ? 0L : began);
        PlanSearch.Config c = searching(() -> roundOver.getAsBoolean());
        c.ownOrders = catches != null;
        if (OWN_WIDE && catches != null && rough()) {
            c.threads = Math.max(Math.max(1, config.threads), config.crew.getAsInt());
        }
        fresh = Long.MAX_VALUE;
        PlanSearch[] running = new PlanSearch[1];
        roundOver = () -> {
            long now = System.nanoTime();
            if (ready.get() == 0L && running[0] != null && running[0].firstPossibleTick() >= 0) {
                ready.compareAndSet(0L, now);
            }
            long nothing = catches == SHIFT || catches == CATCHES[0] && rough() ? ROUGH_WAIT * NOTHING_NANOS : NOTHING_NANOS;
            long most = fresh == Long.MAX_VALUE ? Math.min(nanos, Math.max(nothing, NOTHING_NANOS * from.keys.length * from.keys.length / LOOK_SQUARE)) : nanos;
            boolean goesOn = OWN_WIDE && catches != null && rough() && newKind > began && now - newKind < KIND_NANOS;
            return over() || ready.get() != 0L && (tired(ready.get()) || catches != null && lone() && now - Math.max(ready.get(), newKind) > LONE_ROUND && catches[0] == 0 && catches[1] == 0 || now - ready.get() > most && !goesOn || now - fresh > config.dryNanos && (catches == null || newKind == 0L || !rough()));
        };
        PlanSearch.Given given = new PlanSearch.Given(from.keys, from.yaws);
        if (catches == null) {
            c.given.add(given);
        } else if (catches[0] == SHIFTED) {
            shift(c, from);
        } else {
            c.near = given;
            c.nearCatch = catches[0];
            c.nearFrom = catches[1];
            c.nearTo = catches[2];
        }
        listing = true;
        if (search(c, running)) {
            gained = Math.max(gained, ready.get());
        }
        listing = false;
        note.append(String.format(Locale.ROOT, ", %s%.0f at %.1fs", catches == null ? "" : catches[0] == SHIFTED ? "shifted " : "own " + catches[0] + catches[1] + " ", best == null ? -1.0 : best.cost, (System.nanoTime() - began) / 1e9));
    }

    private void shift(PlanSearch.Config c, Route from) {
        FastPlayer[] states = states(from);
        c.ownOrders = true;
        c.shifted = contacts(states);
        c.shiftedWide = SHIFT[2];
        c.shiftedOpen = !states[from.keys.length].onGround;
        c.guide = new PlanGuide(states, from.keys, from.yaws, c.shifted);
    }

    private final class Aside {
        final Thread thread;
        private volatile String told = "";

        Aside(Route from) {
            thread = new Thread(() -> run(from), "pkc-route-sibling-aside");
            thread.setDaemon(true);
            thread.start();
        }

        private void run(Route from) {
            long began = System.nanoTime();
            int[] found = new int[1];
            try {
                PlanSearch.Config c = searching(() -> over() || !alone());
                shift(c, from);
                c.threads = Math.max(1, config.threads / 4);
                c.onRoute = (keys, yaws) -> {
                    if (keys.length == ticks) {
                        synchronized (RouteSiblings.this) {
                            move();
                            found[0]++;
                            offer(keys, yaws);
                        }
                    }
                };
                new PlanSearch(world, worlds, origin, goal, c).run();
                told = String.format(Locale.ROOT, ", shifted beside %d land in %.1fs", found[0], (System.nanoTime() - began) / 1e9);
            } catch (RuntimeException e) {
                told = ", shifted beside threw " + e;
            }
        }
    }

    private static void finish(Thread thread) {
        boolean interrupted = false;
        while (thread.isAlive()) {
            try {
                thread.join();
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private boolean pause() {
        try {
            Thread.sleep(2L);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            settled = true;
            return false;
        }
    }

    private void offer(int[] keys, float[] yaws) {
        enter(keys, yaws, false);
    }

    private void enter(int[] keys, float[] yaws, boolean alike) {
        if (keys.length != ticks) {
            return;
        }
        Route route = new Route(keys, yaws);
        play(route);
        synchronized (this) {
            landed++;
            first = first == 0L ? System.nanoTime() : first;
            fresh = Math.min(fresh, System.nanoTime());
            if (waiting.size() >= MOST_WAITING) {
                return;
            }
            if (!kinds.containsKey(route.kind)) {
                kinds.put(route.kind, 0);
                newKind = System.nanoTime();
            } else if (!alike) {
                for (double[] other : paths) {
                    if (WaveRoute.gap(route.path, other) < APART) {
                        return;
                    }
                }
            }
            paths.add(route.path);
            fresh = System.nanoTime();
            seen++;
            for (Route other : looked) {
                route.apart = Math.min(route.apart, WaveRoute.gap(route.path, other.path));
            }
            waiting.add(route);
        }
    }

    private double hope(Route route) {
        return route.hope() * (longer || studied.contains(route.kind) ? 1.0 : NEW_KIND_WORTH);
    }

    private synchronized Route next() {
        Route out = null;
        for (Route route : waiting) {
            int looks = out == null ? 0 : kinds.get(route.kind) - kinds.get(out.kind);
            out = out == null || looks < 0 || looks == 0 && route.apart > out.apart ? route : out;
        }
        if (out != null) {
            waiting.remove(out);
            kinds.merge(out.kind, 1, Integer::sum);
            for (Route route : waiting) {
                route.apart = Math.min(route.apart, WaveRoute.gap(route.path, out.path));
            }
        } else if (best == null && !stubborn.isEmpty()) {
            out = stubborn.remove(0);
        } else {
            for (Route route : looked) {
                out = hope(route) < (out == null ? Double.MAX_VALUE : hope(out)) ? route : out;
            }
            if (out != null) {
                studied.add(out.kind);
            }
        }
        if (out != null) {
            out.busy = true;
        }
        return out;
    }

    private void work(Route own) {
        if (own != null) {
            stretches(own);
        }
        boolean turn = true;
        int idles = 0;
        while (!over()) {
            grow();
            boolean touching = !touches.idle() && (config.touchesLast ? idle() && ++idles % TOUCH_EACH == 0 : turn || idle());
            turn = !touching;
            Route route = touching ? touched() : next();
            if (route == null) {
                if (!pause()) {
                    return;
                }
                continue;
            }
            PlanCalm.Config look = new PlanCalm.Config();
            look.nanos = Math.max(LOOK_NANOS, LOOK_NANOS * route.keys.length * route.keys.length / LOOK_SQUARE);
            boolean second = SECOND > 0L && !longer && route.looks == 1;
            look.cancelled = route.calm == null || second ? this::over : () -> over() || !waiting.isEmpty() || !config.touchesLast && !touches.idle();
            boolean fresh = route.calm == null;
            if (fresh && route.looks > 0) {
                look.nanos *= Math.max(1L, SECOND) * route.looks;
                look.seed = (long) SEEDS_APART * (route.looks + 1);
            } else if (!fresh) {
                look.nanos *= second ? Math.min(SECOND, deeper) : deeper;
                look.seed = (long) SEEDS_APART * (route.looks + 1);
                look.warmth = route.looks % 2 == 0 ? PlanCalm.WARM : look.warmth;
            }
            look.threads = longer ? Math.max(1, crew.size() / apart()) : 1;
            look.nanos = Math.min(look.nanos, Math.max(1L, left()));
            boolean warm = !fresh && route.looks % 2 == 0;
            PlanCalm.Result calm;
            try {
                calm = solver.calm(warm ? route.calm.keys : route.keys, warm ? route.calm.yaws : route.yaws, look);
            } catch (RuntimeException e) {
                calm = new PlanCalm.Result();
                synchronized (this) {
                    broken++;
                }
            }
            PlanCalm.Result lead = best;
            if (calm.found && (lead == null || calm.cost < NEAR * lead.cost)) {
                touches.add(calm);
            }
            synchronized (this) {
                calmed += route.looks == 0 ? 1 : 0;
                again += route.looks == 0 ? 0 : 1;
                route.looks++;
                route.busy = false;
                if (!calm.found && longer) {
                    calm = unturned(route);
                }
                if (!calm.found) {
                    if (fresh && route.looks < STUBBORN) {
                        stubborn.add(route);
                    }
                    continue;
                }
                if (fresh) {
                    looked.add(route);
                }
                route.calm = fresh || calm.cost < route.calm.cost ? calm : route.calm;
                if (best == null || calm.cost < best.cost) {
                    best = calm;
                    gains.append(String.format(Locale.ROOT, " %.0f by %.1fs", best.cost, (System.nanoTime() - born) / 1e9));
                }
                if (best.cost < GAIN * bar) {
                    bar = best.cost;
                    gained = System.nanoTime();
                }
            }
        }
    }

    private synchronized int apart() {
        return Math.max(1, paths.size());
    }

    private PlanCalm.Result unturned(Route route) {
        PlanCalm.Result out = new PlanCalm.Result();
        out.keys = route.keys;
        out.yaws = route.yaws;
        out.cost = PlanCalm.rate(world, worlds, origin, route.keys, route.yaws);
        out.found = true;
        return out;
    }

    private Route touched() {
        PlanCalm.Result free = touches.next();
        if (free == null) {
            return null;
        }
        Route route = new Route(free.keys, free.yaws);
        play(route);
        return route;
    }

    private boolean shifts(Route route) {
        FastPlayer[] states = states(route);
        for (FastPlayer at : states) {
            if (at.inWater) {
                return false;
            }
        }
        return contacts(states).size() > (states[route.keys.length].onGround ? 1 : 0);
    }

    private static List<PlanKept.Contact> contacts(FastPlayer[] states) {
        List<PlanKept.Contact> out = new ArrayList<PlanKept.Contact>();
        FastPlayer held = !states[0].onGround && WindowScene.holds(states[0]) ? states[0] : null;
        for (int t = 0, leave = 0; t < states.length; t++) {
            FastPlayer at = states[t];
            boolean holds = !at.onGround && WindowScene.holds(at);
            boolean grabs = holds && (held == null || Math.floor(held.posX) != Math.floor(at.posX) || Math.floor(held.posZ) != Math.floor(at.posZ));
            if (at.onGround && (t - leave > 1 || held != null) || grabs) {
                out.add(new PlanKept.Contact(leave, t, at));
            }
            held = at.onGround ? null : holds ? at : held;
            leave = at.onGround ? t : leave;
        }
        return out;
    }

    private FastPlayer[] states(Route route) {
        Movement189 movement = Movement189.on(world);
        FastPlayer p = origin.copy();
        FastPlayer[] out = new FastPlayer[route.keys.length + 1];
        out[0] = p.copy();
        for (int i = 0; i < route.keys.length; i++) {
            p.yaw = route.yaws[i];
            movement.world(worlds == null || worlds.length == 0 ? world : worlds[Math.min(i, worlds.length - 1)]);
            movement.tick(p, route.keys[i]);
            out[i + 1] = p.copy();
        }
        return out;
    }

    private void play(Route route) {
        Movement189 movement = Movement189.on(world);
        FastPlayer p = origin.copy();
        double[] path = new double[3 * route.keys.length];
        List<Integer> kind = new ArrayList<Integer>();
        for (int i = 0; i < route.keys.length; i++) {
            p.yaw = route.yaws[i];
            movement.world(worlds == null || worlds.length == 0 ? world : worlds[Math.min(i, worlds.length - 1)]);
            movement.tick(p, route.keys[i]);
            path[3 * i] = p.posX;
            path[3 * i + 1] = p.posY;
            path[3 * i + 2] = p.posZ;
            kind.add((int) Math.round(p.posY * HEIGHTS) * 2 + (p.onGround ? 1 : 0));
        }
        route.path = path;
        route.kind = kind;
    }
}
