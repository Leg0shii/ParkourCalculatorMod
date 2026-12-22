package de.legoshi.parkourcalc.core.routesearch;

import java.util.function.BooleanSupplier;

final class RouteAheadSearch {

    private static final long SLICE = Long.getLong("pkc.route.aheadSlice", 40_000L);
    private static final int MOST_TICKS = 72;
    private static final long CREW_WORK = Long.getLong("pkc.route.planCrewWork", 3_000_000L);

    interface Listener {
        void found(int[] keys, float[] yaws);
    }

    private final RouteMemory memory;
    private final RouteMemory.Place place;
    private final PlanSearch.Config config = new PlanSearch.Config();
    private final PlanSearch search;
    private Thread driver;
    private Listener listener;
    private int threads;
    private int priority;
    private long until;
    private long waterUntil;
    private long crewUntil;
    private int shortest = Integer.MAX_VALUE;
    private volatile long worked;
    private boolean wanted;
    private boolean finished;
    private volatile boolean closed;
    private Throwable failure;
    private volatile PlanSearch.Result last;

    RouteAheadSearch(RouteMemory memory, RouteMemory.Place place, int mapThreads) {
        this.memory = memory;
        this.place = place;
        config.slices = true;
        config.proves = true;
        config.threads = mapThreads;
        config.maxTicks = MOST_TICKS;
        config.cancelled = () -> closed;
        config.onRoute = this::found;
        search = new PlanSearch(place.request.world, place.request.timeline, place.request.start, place.request.goal, config);
    }

    void shorterThan(int ticks) {
        synchronized (this) {
            shortest = Math.min(shortest, ticks);
        }
        search.shorterThan(ticks);
    }

    synchronized boolean hides(int ticks) {
        return shortest < ticks;
    }

    synchronized void run(int threads, int priority, long most, Listener listener) {
        this.threads = threads;
        this.priority = priority;
        this.listener = listener;
        until = listener == null ? most : worked + most;
        waterUntil = listener == null ? most : worked + Math.max(most, RouteAhead.WATER_WORK);
        crewUntil = worked + CREW_WORK;
        wanted = true;
        if (driver != null) {
            driver.setPriority(priority);
        } else if (!finished && !closed) {
            driver = new Thread(this::drive, "pkc-route-ahead");
            driver.setDaemon(true);
            driver.setPriority(priority);
            driver.start();
        }
        notifyAll();
    }

    synchronized void pause() {
        wanted = false;
        listener = null;
        notifyAll();
    }

    void close() {
        closed = true;
        pause();
    }

    synchronized boolean running() {
        return driver != null;
    }

    synchronized boolean finished() {
        return finished;
    }

    void await(BooleanSupplier stopped, long pollMillis) throws InterruptedException {
        while (!stopped.getAsBoolean() && busy(pollMillis)) {
            continue;
        }
        synchronized (this) {
            if (failure != null) {
                throw new IllegalStateException("plan search failed", failure);
            }
        }
    }

    private synchronized boolean busy(long pollMillis) throws InterruptedException {
        if (driver != null && wanted) {
            wait(pollMillis);
        }
        return driver != null && wanted;
    }

    PlanSearch.Result result() {
        return last;
    }

    long work() {
        return worked;
    }

    private synchronized boolean goesOn() {
        if (!wanted || closed || finished || worked >= (search.swims() ? waterUntil : until)) {
            driver = null;
            notifyAll();
            return false;
        }
        config.threads = threads > 1 && worked < crewUntil ? threads : 1;
        Thread.currentThread().setPriority(priority);
        return true;
    }

    private void drive() {
        try {
            while (goesOn()) {
                last = search.slice(SLICE * config.threads);
                worked = search.work();
                if (search.idle() && !closed) {
                    search.settle(Long.MAX_VALUE / 4);
                    done(null);
                }
            }
        } catch (RuntimeException | Error e) {
            done(e);
        }
    }

    private synchronized void done(Throwable problem) {
        finished = true;
        failure = problem;
        driver = null;
        notifyAll();
    }

    private void found(int[] keys, float[] yaws) {
        Listener to;
        synchronized (this) {
            crewUntil = worked + CREW_WORK;
            to = listener;
        }
        memory.remember(place.request, keys, yaws);
        if (to != null) {
            to.found(keys, yaws);
        }
    }
}
