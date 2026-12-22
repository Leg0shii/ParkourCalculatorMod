package de.legoshi.parkourcalc.core.routesearch;

import java.util.function.BooleanSupplier;

final class RouteAheadLong {

    private static final int LONG_TICKS = Integer.getInteger("pkc.route.chainTicks", 60);
    private static final int FAR_TICKS = Integer.getInteger("pkc.route.aheadFarTicks", 45);
    private static final long WAIT_NANOS = Long.getLong("pkc.route.aheadLongWaitMs", 1500L) * 1_000_000L;
    private static final long EMPTY_NANOS = Long.getLong("pkc.route.aheadLongEmptyMs", 45_000L) * 1_000_000L;
    private static final long QUIET_NANOS = Long.getLong("pkc.route.aheadLongQuietMs", 10_000L) * 1_000_000L;
    private static final long POLL_MILLIS = 50L;

    private final RouteMemory memory;
    private final RouteMemory.Place place;
    private final RouteAheadSearch search;
    private final int threads;
    private final Runnable resume;
    private volatile boolean stopped;
    private volatile boolean running = true;
    private volatile long since;
    private RouteChain chain;

    RouteAheadLong(RouteMemory memory, RouteMemory.Place place, int threads, Runnable resume) {
        this.memory = memory;
        this.place = place;
        this.search = place.search;
        this.threads = threads;
        this.resume = resume;
    }

    void start() {
        Thread t = new Thread(this::run, "pkc-route-ahead-long");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    void stop() {
        stopped = true;
    }

    boolean running() {
        return running && !stopped;
    }

    private void run() {
        try {
            long began = System.nanoTime();
            while (!stopped && search.running() && !(System.nanoTime() - began > WAIT_NANOS && far())) {
                Thread.sleep(POLL_MILLIS);
            }
            if (!stopped && !place.chained && isLong(memory.best(place))) {
                search.pause(null);
                chain();
                place.chained = !stopped;
                resume.run();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            running = false;
        }
    }

    private boolean far() {
        RouteMemory.Route best = memory.best(place);
        return best == null ? search.firstPossibleTick() >= FAR_TICKS : isLong(best);
    }

    private static boolean isLong(RouteMemory.Route best) {
        return best == null || best.keys.length > LONG_TICKS;
    }

    private void chain() {
        RouteMemory.Request r = place.request;
        since = System.nanoTime();
        RouteChain.Config config = new RouteChain.Config();
        config.threads = threads;
        config.cancelled = over();
        config.onRoute = (keys, yaws) -> {
            since = System.nanoTime();
            memory.keep(place, new RouteMemory.Route(keys, yaws));
            search.shorterThan(keys.length);
        };
        chain = new RouteChain(r.world, r.timeline, r.start, r.goal, config);
        chain.run();
    }

    private BooleanSupplier over() {
        return () -> {
            RouteMemory.Route best = memory.best(place);
            if (best != null) {
                chain.shorterThan(best.keys.length);
            }
            return stopped || System.nanoTime() - since > (best == null ? EMPTY_NANOS : QUIET_NANOS);
        };
    }
}
