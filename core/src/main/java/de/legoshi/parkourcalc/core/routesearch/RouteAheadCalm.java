package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.WaveSearch;
import de.legoshi.parkourcalc.core.fastsim.WaveYaw;
import de.legoshi.parkourcalc.core.sim.AABB;

final class RouteAheadCalm {

    private static final long QUIET_NANOS = Long.getLong("pkc.route.aheadCalmQuietMs", 700L) * 1_000_000L;
    private static final long FIRST_NANOS = 1_500_000_000L;
    private static final long NEXT_NANOS = 1_000_000_000L;
    private static final long SIBLING_NANOS = Long.getLong("pkc.route.aheadSiblingMs", 15_000L) * 1_000_000L;
    private static final long SWAP_WORK = Long.getLong("pkc.route.aheadSwapWork", 10_000_000L);
    private static final int STEPS = 5;
    private static final int SWAP = 1;
    private static final int SIBLINGS = 2;
    private static final int ROUNDS = 3;
    private static final double SETTLED = 0.97;
    private static final double WIDE = 1.0e6;
    private static final long SEEDS_APART = 1_000_003L;
    private static final long POLL_MILLIS = 50L;

    private final RouteMemory memory;
    private final RouteMemory.Place place;
    private final RouteAheadSearch search;
    private final int threads;
    private final RouteAheadLong longer;
    private volatile boolean stopped;

    RouteAheadCalm(RouteMemory memory, RouteMemory.Place place, int threads, RouteAheadLong longer) {
        this.longer = longer;
        this.threads = threads;
        this.memory = memory;
        this.place = place;
        this.search = place.search;
    }

    void start() {
        Thread t = new Thread(this::run, "pkc-route-ahead-calm");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    void stop() {
        stopped = true;
    }

    private void run() {
        RouteMemory.Route known = null;
        long since = System.nanoTime();
        try {
            while (!stopped) {
                boolean over = !search.running() && (longer == null || !longer.running());
                RouteMemory.Route best = memory.best(place);
                if (best != null && (known == null || best.keys.length < known.keys.length)) {
                    known = best;
                    since = System.nanoTime();
                }
                boolean quiet = known != null && (over || System.nanoTime() - since > QUIET_NANOS);
                int step = known == null ? 0 : place.calmStep(known.keys.length);
                if (quiet && step < STEPS && (step == 0 || over)) {
                    if (step == SWAP) {
                        swap(best);
                    } else if (step == SIBLINGS) {
                        siblings(best);
                    } else {
                        calm(best, step);
                    }
                    if (!dropped(known)) {
                        place.calmed(known.keys.length);
                    }
                } else if (over) {
                    return;
                } else {
                    Thread.sleep(POLL_MILLIS);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private boolean dropped(RouteMemory.Route route) {
        RouteMemory.Route best = memory.best(place);
        return stopped || best != null && best.keys.length < route.keys.length;
    }

    private void swap(RouteMemory.Route route) {
        RouteMemory.Request r = place.request;
        if (search.finished() || SWAP_WORK <= 0L || !r.goal.needsGround()) {
            return;
        }
        ContactSwap.Config config = new ContactSwap.Config();
        config.threads = threads;
        config.maxWork = SWAP_WORK;
        config.cancelled = () -> stopped;
        config.onRoute = (keys, yaws) -> {
            memory.keep(place, new RouteMemory.Route(keys, yaws));
            search.shorterThan(keys.length);
        };
        new ContactSwap(r.world, r.timeline, r.start, r.goal, config).improve(route.keys, route.yaws);
    }

    private void siblings(RouteMemory.Route route) {
        RouteMemory.Request r = place.request;
        RouteSiblings.Config config = new RouteSiblings.Config();
        config.threads = threads;
        config.nanos = SIBLING_NANOS;
        config.cancelled = () -> dropped(route);
        PlanCalm.Result known = new PlanCalm.Result();
        known.keys = route.keys;
        known.yaws = route.yaws;
        known.found = true;
        known.cost = PlanCalm.rate(r.world, r.timeline, r.start, route.keys, route.yaws);
        PlanCalm.Result best = new RouteSiblings(r.world, r.timeline, r.start, r.goal, this::solve, config).calmest(route.keys, route.yaws, known);
        if (best != null && best.found && best != known) {
            memory.keep(place, new RouteMemory.Route(best.keys, best.yaws));
            settle(route, best, 0);
        }
    }

    private void calm(RouteMemory.Route route, int step) {
        RouteMemory.Request r = place.request;
        int[] keys = route.keys.clone();
        WaveYaw.dropIdleJumps(r.world, r.timeline, r.start, keys, route.yaws);
        PlanCalm.Result best = solve(route, keys, route.yaws, step, false);
        if (best != null) {
            settle(route, best, step);
        }
    }

    private void settle(RouteMemory.Route route, PlanCalm.Result from, int step) {
        PlanCalm.Result best = from;
        for (int round = 0; round < ROUNDS && !dropped(route); round++) {
            PlanCalm.Result next = solve(route, best.keys, best.yaws, step, true);
            boolean settled = next == null || next.cost > SETTLED * best.cost;
            best = next != null && next.cost < best.cost ? next : best;
            if (settled) {
                return;
            }
        }
    }

    private PlanCalm.Result solve(RouteMemory.Route route, int[] keys, float[] yaws, int start, boolean warm) {
        PlanCalm.Config config = new PlanCalm.Config();
        config.nanos = warm ? NEXT_NANOS : FIRST_NANOS;
        config.seed = SEEDS_APART * start;
        config.warmth = warm ? PlanCalm.WARM : config.warmth;
        config.cancelled = () -> dropped(route);
        PlanCalm.Result out = solve(keys, yaws, config);
        if (!out.found) {
            return null;
        }
        memory.keep(place, new RouteMemory.Route(out.keys, out.yaws));
        return out;
    }

    private PlanCalm.Result solve(int[] keys, float[] yaws, PlanCalm.Config config) {
        RouteMemory.Request r = place.request;
        AABB region = r.goal.region();
        double[] rect = {finite(region.min.x, r.start.posX - WIDE), finite(region.max.x, r.start.posX + WIDE),
                finite(region.min.z, r.start.posZ - WIDE), finite(region.max.z, r.start.posZ + WIDE)};
        WaveSearch.Goal reach = WaveRoute.reach(r.goal);
        return PlanCalm.solve(r.world, r.timeline, r.start, keys, yaws, reach, rect, config);
    }

    private static double finite(double v, double other) {
        return Double.isNaN(v) || Double.isInfinite(v) ? other : v;
    }
}
