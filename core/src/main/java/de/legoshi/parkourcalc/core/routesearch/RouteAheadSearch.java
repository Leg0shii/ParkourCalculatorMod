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
    private boolean proving;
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

    synchronized void pause(Listener of) {
        if (listener == of) {
            pause();
        }
    }

    synchronized void pause() {
        wanted = false;
        listener = null;
        search.rest();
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

    synchronized boolean failed() {
        return failure != null;
    }

    void await(Listener of, BooleanSupplier stopped, long pollMillis) throws InterruptedException {
        while (!stopped.getAsBoolean() && busy(of, pollMillis)) {
            continue;
        }
        synchronized (this) {
            if (failure != null) {
                throw new IllegalStateException("plan search failed", failure);
            }
        }
    }

    private synchronized boolean busy(Listener of, long pollMillis) throws InterruptedException {
        if (driver != null && listener == of) {
            wait(pollMillis);
        }
        return driver != null && listener == of;
    }

    PlanSearch.Result result() {
        return last;
    }

    int firstPossibleTick() {
        return search.firstPossibleTick();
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
                    if (proving) {
                        done(null);
                    } else {
                        proving = search.settle(SLICE * config.threads);
                        worked = search.work();
                    }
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
        memory.keep(place, new RouteMemory.Route(keys, yaws));
        Listener to;
        synchronized (this) {
            crewUntil = worked + CREW_WORK;
            to = listener;
            until = to == null ? Math.max(until, RouteAhead.WORK) : until;
        }
        if (to != null) {
            to.found(keys, yaws);
        }
    }
}
