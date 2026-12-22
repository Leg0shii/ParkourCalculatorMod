package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

final class RouteSiblings {

    interface Solver {
        PlanCalm.Result calm(int[] keys, float[] yaws, PlanCalm.Config config);
    }

    static final class Config {
        int threads = 1;
        long nanos;
        BooleanSupplier cancelled = () -> false;
    }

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
            return busy ? Double.MAX_VALUE : calm.cost * Math.pow(TIRED, looks);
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
    private static final long STRETCH_NANOS = Long.getLong("pkc.route.stretchMs", 5000L) * 1_000_000L;
    private static final double CALM_ENOUGH = 45.0;
    private static final double GAIN = 0.97;
    private static final double NEAR = 1.2;
    private static final long WORK = 1_000_000_000L;
    private static final int MOST_WAITING = 512;
    private static final int[][] CATCHES = {{0, 0, 0}, {1, 0, 0}, {0, 1, 2}, {1, 1, 2}};
    private static final long AGAIN = 40L;
    private static final double TIRED = 1.08;
    private static final double HEIGHTS = 100.0;
    private static final int SEEDS_APART = 1000;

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
    private final List<Thread> crew = new ArrayList<Thread>();
    private final Map<List<Integer>, Integer> kinds = new HashMap<List<Integer>, Integer>();
    private volatile long fresh;
    private volatile boolean settled;
    private volatile long quietNanos = QUIET_NANOS;
    private volatile BooleanSupplier roundOver = () -> false;
    private volatile long gained = System.nanoTime();
    private double bar = Double.MAX_VALUE;
    private int broken;
    private PlanForward base;
    private volatile PlanCalm.Result best;
    private int landed;
    private int seen;
    private int calmed;
    private int again;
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
        this.end = System.nanoTime() + config.nanos;
        touches = new RouteTouches(new RouteLanding(world, worlds, origin, goal, this::over), Math.max(1, config.threads / 2));
    }

    synchronized String note() {
        return String.format(Locale.ROOT, "%d land, %d apart of %d kinds, %d calmed, %d again%s%s", landed, seen, kinds.size(), calmed, again, broken > 0 ? ", " + broken + " threw" : "", note.toString() + stretched + touches.note());
    }

    PlanCalm.Result calmest(int[] keys, float[] yaws, PlanCalm.Result known) {
        if (keys.length > WindowRollout.MAX_TICKS || known != null && known.cost <= CALM_ENOUGH) {
            return known;
        }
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
        quietNanos = stretched ? Math.max(QUIET_NANOS, STRETCH_NANOS) : QUIET_NANOS;
        hire(Math.max(1, config.threads - config.threads / 2 - (stretched ? 1 : 0)), null);
        if (stretched) {
            hire(1, own);
        }
        PlanCalm.Result from = known;
        round(known == null ? own : new Route(known.keys, known.yaws), ROUND_NANOS, null);
        for (int next = 0; !over() && !quiet() && (next < CATCHES.length && (CATCHES[next][1] == 0 || kinds() > 1) || from != best); ) {
            PlanCalm.Result now = best;
            if (next > 0 && now != from && (from == null || now.cost < GAIN * from.cost || next == CATCHES.length || CATCHES[next][1] > 0 && kinds() == 1)) {
                from = now;
                round(new Route(now.keys, now.yaws), ROUND_NANOS, null);
            } else {
                round(own, OWN_NANOS, CATCHES[next++]);
            }
        }
        hire(config.threads / 2, null);
        gained = Math.max(gained, System.nanoTime() - quietNanos + (stretched ? STRETCH_NANOS / 2 : LAST_NANOS));
        while (!over() && !quiet()) {
            pause();
        }
        settled = true;
        for (Thread t : crew) {
            finish(t);
        }
        return best;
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

    private synchronized int kinds() {
        return kinds.size();
    }

    private void hire(int threads, Route own) {
        for (int i = 0; i < threads; i++) {
            Thread t = new Thread(() -> work(own), "pkc-route-sibling-" + crew.size());
            t.setDaemon(true);
            t.start();
            crew.add(t);
        }
    }

    private boolean quiet() {
        return System.nanoTime() - gained > quietNanos;
    }

    private boolean over() {
        return settled || config.cancelled.getAsBoolean() || System.nanoTime() > end;
    }

    private void round(Route from, long nanos, int[] catches) {
        long began = System.nanoTime();
        AtomicLong ready = new AtomicLong(base == null ? 0L : began);
        PlanSearch.Config c = new PlanSearch.Config();
        c.threads = Math.max(1, config.threads / 2);
        c.leastTicks = from.keys.length;
        c.maxTicks = from.keys.length;
        c.maxWork = WORK;
        c.siblings = true;
        c.ownOrders = catches != null;
        c.mapped = base;
        fresh = Long.MAX_VALUE;
        PlanSearch[] running = new PlanSearch[1];
        roundOver = () -> {
            long now = System.nanoTime();
            if (ready.get() == 0L && running[0] != null && running[0].firstPossibleTick() >= 0) {
                ready.compareAndSet(0L, now);
            }
            long most = fresh == Long.MAX_VALUE ? Math.min(nanos, Math.max(NOTHING_NANOS, NOTHING_NANOS * from.keys.length * from.keys.length / LOOK_SQUARE)) : nanos;
            return over() || ready.get() != 0L && now - ready.get() > most || now - fresh > DRY_NANOS;
        };
        c.cancelled = () -> roundOver.getAsBoolean();
        PlanSearch.Given given = new PlanSearch.Given(from.keys, from.yaws);
        if (catches == null) {
            c.given.add(given);
        } else {
            c.near = given;
            c.nearCatch = catches[0];
            c.nearFrom = catches[1];
            c.nearTo = catches[2];
        }
        c.onRoute = this::offer;
        PlanSearch search = new PlanSearch(world, worlds, origin, goal, c);
        running[0] = search;
        try {
            search.run();
            if (base == null && search.firstPossibleTick() >= 0) {
                base = search.ways();
                gained = Math.max(gained, ready.get());
            }
        } catch (RuntimeException e) {
            note.append(", search threw ").append(e);
        }
        note.append(String.format(Locale.ROOT, ", %s%.0f at %.1fs", catches == null ? "" : "own " + catches[0] + catches[1] + " ", best == null ? -1.0 : best.cost, (System.nanoTime() - began) / 1e9));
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
        if (keys.length != paths.get(0).length / 3) {
            return;
        }
        Route route = new Route(keys, yaws);
        play(route);
        synchronized (this) {
            landed++;
            fresh = Math.min(fresh, System.nanoTime());
            if (waiting.size() >= MOST_WAITING) {
                return;
            }
            if (!kinds.containsKey(route.kind)) {
                kinds.put(route.kind, 0);
            } else {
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
        } else {
            out = null;
            for (Route route : looked) {
                out = route.hope() < (out == null ? Double.MAX_VALUE : out.hope()) ? route : out;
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
        while (!over()) {
            Route route = touches.idle() ? next() : touched();
            if (route == null) {
                if (!pause()) {
                    return;
                }
                continue;
            }
            PlanCalm.Config look = new PlanCalm.Config();
            look.nanos = Math.max(LOOK_NANOS, LOOK_NANOS * route.keys.length * route.keys.length / LOOK_SQUARE);
            look.cancelled = route.calm == null ? this::over : () -> over() || !waiting.isEmpty() || !touches.idle();
            boolean fresh = route.calm == null;
            if (!fresh) {
                look.nanos *= AGAIN;
                look.seed = (long) SEEDS_APART * (route.looks + 1);
                look.warmth = route.looks % 2 == 0 ? PlanCalm.WARM : look.warmth;
            }
            look.nanos = Math.min(look.nanos, Math.max(1L, end - System.nanoTime()));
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
                calmed += fresh ? 1 : 0;
                again += fresh ? 0 : 1;
                route.looks++;
                route.busy = false;
                if (!calm.found) {
                    continue;
                }
                if (fresh) {
                    looked.add(route);
                }
                route.calm = fresh || calm.cost < route.calm.cost ? calm : route.calm;
                best = best == null || calm.cost < best.cost ? calm : best;
                if (best.cost < GAIN * bar) {
                    bar = best.cost;
                    gained = System.nanoTime();
                }
            }
        }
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
