package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.WaveSearch;
import de.legoshi.parkourcalc.core.fastsim.WaveYaw;
import de.legoshi.parkourcalc.core.sim.AABB;

final class RouteAheadCalm {

    private static final long QUIET_NANOS = Long.getLong("pkc.route.aheadCalmQuietMs", 700L) * 1_000_000L;
    private static final long FIRST_NANOS = 1_500_000_000L;
    private static final long NEXT_NANOS = 1_000_000_000L;
    private static final int STARTS = 3;
    private static final int ROUNDS = 3;
    private static final double SETTLED = 0.97;
    private static final double WIDE = 1.0e6;
    private static final long SEEDS_APART = 1_000_003L;
    private static final long POLL_MILLIS = 50L;

    private final RouteMemory memory;
    private final RouteMemory.Place place;
    private final RouteAheadSearch search;
    private volatile boolean stopped;

    RouteAheadCalm(RouteMemory memory, RouteMemory.Place place) {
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
                boolean over = !search.running();
                RouteMemory.Route best = memory.best(place);
                if (best != null && (known == null || best.keys.length < known.keys.length)) {
                    known = best;
                    since = System.nanoTime();
                }
                if (known != null && known.keys.length != place.calmed && (over || System.nanoTime() - since > QUIET_NANOS)) {
                    calm(known);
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

    private void calm(RouteMemory.Route route) {
        RouteMemory.Request r = place.request;
        int[] keys = route.keys.clone();
        WaveYaw.dropIdleJumps(r.world, r.timeline, r.start, keys, route.yaws);
        for (int start = 0; start < STARTS && !dropped(route); start++) {
            PlanCalm.Result best = solve(route, keys, route.yaws, start, false);
            for (int round = 0; best != null && round < ROUNDS && !dropped(route); round++) {
                PlanCalm.Result next = solve(route, best.keys, best.yaws, start, true);
                boolean settled = next == null || next.cost > SETTLED * best.cost;
                best = next != null && next.cost < best.cost ? next : best;
                if (settled) {
                    break;
                }
            }
        }
        if (!stopped) {
            place.calmed = route.keys.length;
        }
    }

    private PlanCalm.Result solve(RouteMemory.Route route, int[] keys, float[] yaws, int start, boolean warm) {
        RouteMemory.Request r = place.request;
        PlanCalm.Config config = new PlanCalm.Config();
        config.nanos = warm ? NEXT_NANOS : FIRST_NANOS;
        config.seed = SEEDS_APART * start;
        config.warmth = warm ? PlanCalm.WARM : config.warmth;
        config.cancelled = () -> dropped(route);
        AABB region = r.goal.region();
        double[] rect = {finite(region.min.x, r.start.posX - WIDE), finite(region.max.x, r.start.posX + WIDE),
                finite(region.min.z, r.start.posZ - WIDE), finite(region.max.z, r.start.posZ + WIDE)};
        WaveSearch.Goal reach = WaveRoute.reach(r.goal);
        PlanCalm.Result out = PlanCalm.solve(r.world, r.timeline, r.start, keys, yaws, reach, rect, config);
        if (!out.found) {
            return null;
        }
        memory.keep(place, new RouteMemory.Route(out.keys, out.yaws));
        return out;
    }

    private static double finite(double v, double other) {
        return Double.isNaN(v) || Double.isInfinite(v) ? other : v;
    }
}
