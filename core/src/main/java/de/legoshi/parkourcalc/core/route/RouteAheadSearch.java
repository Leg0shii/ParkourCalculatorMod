package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.route.near.PlanSearch;

final class RouteAheadSearch {

    private static final int MOST_TICKS = 72;

    interface Listener {
        void found(int[] keys, float[] yaws);
    }

    private final RouteMemory memory;
    private final RouteMemory.Place place;
    private final PlanSearch.Config config = new PlanSearch.Config();
    private final PlanSearch search;
    private long until;
    private volatile boolean closed;

    RouteAheadSearch(RouteMemory memory, RouteMemory.Place place, int mapThreads) {
        this.memory = memory;
        this.place = place;
        config.slices = true;
        config.threads = mapThreads;
        config.maxTicks = MOST_TICKS;
        config.cancelled = () -> closed;
        config.onRoute = this::found;
        search = new PlanSearch(place.request.world, place.request.timeline, place.request.start, place.request.goal, config);
    }

    synchronized void pause() {
        search.rest();
        notifyAll();
    }

    void close() {
        closed = true;
        pause();
    }

    private void found(int[] keys, float[] yaws) {
        memory.keep(place, new RouteMemory.Route(keys, yaws));
        Listener to;
        synchronized (this) {
            to = null;
            until = to == null ? Math.max(until, RouteAhead.WORK) : until;
        }
        if (to != null) {
            to.found(keys, yaws);
        }
    }
}
