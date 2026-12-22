package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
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

        Route(int[] keys, float[] yaws) {
            this.keys = keys;
            this.yaws = yaws;
        }
    }

    private static final double APART = Double.parseDouble(System.getProperty("pkc.route.siblingApart", "0.1"));
    private static final long LOOK_NANOS = Long.getLong("pkc.route.siblingLookMs", 100L) * 1_000_000L;
    private static final long LOOK_SQUARE = 1600L;
    private static final long ROUND_NANOS = Long.getLong("pkc.route.siblingRoundMs", 2000L) * 1_000_000L;
    private static final long OWN_NANOS = Long.getLong("pkc.route.siblingOwnMs", 4000L) * 1_000_000L;
    private static final long DRY_NANOS = Long.getLong("pkc.route.siblingDryMs", 700L) * 1_000_000L;
    private static final double GAIN = 0.97;
    private static final long WORK = 1_000_000_000L;
    private static final int MOST_WAITING = 512;

    private final FastWorld world;
    private final FastWorld[] worlds;
    private final FastPlayer origin;
    private final RouteGoal goal;
    private final Solver solver;
    private final Config config;
    private final long end;
    private final List<double[]> paths = new ArrayList<double[]>();
    private volatile long fresh;
    private PlanSearch base;
    private PlanCalm.Result best;
    private int landed;
    private int seen;
    private int calmed;
    private final StringBuilder note = new StringBuilder();

    RouteSiblings(FastWorld world, FastWorld[] worlds, FastPlayer origin, RouteGoal goal, Solver solver, Config config) {
        this.world = world;
        this.worlds = worlds;
        this.origin = origin.copy();
        this.goal = goal;
        this.solver = solver;
        this.config = config;
        this.end = System.nanoTime() + config.nanos;
    }

    String note() {
        return String.format(Locale.ROOT, "%d land, %d apart, %d calmed%s", landed, seen, calmed, note);
    }

    PlanCalm.Result calmest(int[] keys, float[] yaws, PlanCalm.Result known) {
        best = known;
        paths.add(path(keys, yaws));
        Route from = known == null ? new Route(keys, yaws) : new Route(known.keys, known.yaws);
        round(from, ROUND_NANOS, false);
        boolean gains = round(new Route(keys, yaws), OWN_NANOS, true) || best != known;
        while (gains && !over()) {
            gains = round(new Route(best.keys, best.yaws), ROUND_NANOS, false);
        }
        return best;
    }

    private boolean over() {
        return config.cancelled.getAsBoolean() || System.nanoTime() > end;
    }

    private boolean round(Route from, long nanos, boolean own) {
        if (over()) {
            return false;
        }
        double before = best == null ? Double.MAX_VALUE : best.cost;
        long began = System.nanoTime();
        AtomicLong ready = new AtomicLong(base == null ? 0L : began);
        Deque<Route> waiting = new ArrayDeque<Route>();
        PlanSearch.Config c = new PlanSearch.Config();
        c.threads = Math.max(1, config.threads / 2);
        c.leastTicks = from.keys.length;
        c.maxTicks = from.keys.length;
        c.maxWork = WORK;
        c.siblings = true;
        c.ownOrders = own;
        c.twin = base;
        fresh = Long.MAX_VALUE;
        PlanSearch[] running = new PlanSearch[1];
        BooleanSupplier done = () -> {
            long now = System.nanoTime();
            if (ready.get() == 0L && running[0] != null && running[0].firstPossibleTick() >= 0) {
                ready.compareAndSet(0L, now);
            }
            return over() || ready.get() != 0L && now - ready.get() > nanos || now - fresh > DRY_NANOS;
        };
        c.cancelled = done;
        if (own) {
            c.near = new PlanSearch.Given(from.keys, from.yaws);
        } else {
            c.given.add(new PlanSearch.Given(from.keys, from.yaws));
        }
        c.onRoute = (k, y) -> offer(waiting, new Route(k, y));
        PlanSearch search = new PlanSearch(world, worlds, origin, goal, c);
        running[0] = search;
        Thread finder = new Thread(search::run, "pkc-route-siblings");
        finder.setDaemon(true);
        finder.start();
        Thread[] crew = new Thread[Math.max(1, config.threads - config.threads / 2)];
        for (int i = 0; i < crew.length; i++) {
            crew[i] = new Thread(() -> work(finder, waiting, done), "pkc-route-sibling-" + i);
            crew[i].setDaemon(true);
            crew[i].start();
        }
        finish(finder);
        for (Thread t : crew) {
            finish(t);
        }
        base = base == null && search.firstPossibleTick() >= 0 ? search : base;
        double after = best == null ? Double.MAX_VALUE : best.cost;
        note.append(String.format(Locale.ROOT, ", %s%.0f at %.1fs", own ? "own " : "", best == null ? -1.0 : after, (System.nanoTime() - began) / 1e9));
        return after < GAIN * before;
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

    private void offer(Deque<Route> waiting, Route route) {
        double[] path = path(route.keys, route.yaws);
        synchronized (this) {
            landed++;
            fresh = Math.min(fresh, System.nanoTime());
            if (waiting.size() >= MOST_WAITING) {
                return;
            }
            for (double[] other : paths) {
                if (WaveRoute.gap(path, other) < APART) {
                    return;
                }
            }
            paths.add(path);
            fresh = System.nanoTime();
            seen++;
            waiting.add(route);
        }
    }

    private void work(Thread finder, Deque<Route> waiting, BooleanSupplier done) {
        while (!over()) {
            boolean more = finder.isAlive();
            Route route;
            synchronized (this) {
                route = waiting.poll();
            }
            if (route != null && done.getAsBoolean() && calmed > 0) {
                return;
            }
            if (route == null) {
                if (!more) {
                    return;
                }
                try {
                    Thread.sleep(2L);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
                continue;
            }
            PlanCalm.Config look = new PlanCalm.Config();
            look.nanos = Math.max(LOOK_NANOS, LOOK_NANOS * route.keys.length * route.keys.length / LOOK_SQUARE);
            look.cancelled = config.cancelled;
            PlanCalm.Result calm = solver.calm(route.keys, route.yaws, look);
            synchronized (this) {
                calmed++;
                best = calm.found && (best == null || calm.cost < best.cost) ? calm : best;
            }
        }
    }

    private double[] path(int[] keys, float[] yaws) {
        Movement189 movement = new Movement189(world);
        FastPlayer p = origin.copy();
        double[] out = new double[3 * keys.length];
        for (int i = 0; i < keys.length; i++) {
            p.yaw = yaws[i];
            movement.world(worlds == null || worlds.length == 0 ? world : worlds[Math.min(i, worlds.length - 1)]);
            movement.tick(p, keys[i]);
            out[3 * i] = p.posX;
            out[3 * i + 1] = p.posY;
            out[3 * i + 2] = p.posZ;
        }
        return out;
    }
}
