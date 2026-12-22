package de.legoshi.parkourcalc.core.routesearch;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;

public final class RouteAhead {

    public static final boolean ON = Boolean.getBoolean("pkc.route.ahead");
    private static final int THREADS = Integer.getInteger("pkc.route.aheadThreads", 2);
    private static final long WORK = Long.getLong("pkc.route.aheadWork", 20_000_000L);
    private static final long PRESS_WORK = Long.getLong("pkc.route.planWork", 30_000_000L);
    static final long WATER_WORK = Long.getLong("pkc.route.planWaterWork", 90_000_000L);
    private static final long ROOMY_HEAP = 3_000_000_000L;
    private static final int MOST_SEARCHES = Integer.getInteger("pkc.route.aheadKept", Runtime.getRuntime().maxMemory() >= ROOMY_HEAP ? 3 : 1);
    private static final boolean REPAIR = !"false".equals(System.getProperty("pkc.route.aheadRepair"));
    private static final boolean CALM = !"false".equals(System.getProperty("pkc.route.aheadCalm"));
    private static final long POLL_MILLIS = 20L;

    public interface Found {
        boolean lands(int[] keys, float[] yaws);
    }

    private final class Offer {
        private final RouteMemory.Request request;
        private final RouteAheadSearch search;
        private final Found onRoute;
        private int least = Integer.MAX_VALUE;

        Offer(RouteMemory.Request request, RouteAheadSearch search, Found onRoute) {
            this.request = request;
            this.search = search;
            this.onRoute = onRoute;
        }

        synchronized boolean any() {
            return least < Integer.MAX_VALUE;
        }

        void route(RouteMemory.Route route) {
            if (route != null && offered(route)) {
                memory.remember(request, route.keys, route.yaws);
                search.shorterThan(route.keys.length);
            }
        }

        private synchronized boolean offered(RouteMemory.Route route) {
            int ticks = route.keys.length;
            if (ticks >= least || request.landing(route.keys, route.yaws, 0) != ticks || !onRoute.lands(route.keys, route.yaws)) {
                return false;
            }
            least = ticks;
            return true;
        }
    }

    private final RouteMemory memory;
    private RouteMemory.Place ahead;
    private RouteAheadCalm calm;
    private boolean pressed;

    public RouteAhead(RouteMemory memory) {
        this.memory = memory;
    }

    public RouteMemory memory() {
        return memory;
    }

    public synchronized boolean prepare(RouteMemory.Request request) {
        if (pressed) {
            return false;
        }
        RouteMemory.Place place = opened(request, THREADS);
        if (place != ahead) {
            pause();
        }
        ahead = place;
        place.search.run(THREADS, Thread.MIN_PRIORITY, WORK, null);
        if (CALM && calm == null) {
            calm = new RouteAheadCalm(memory, place);
            calm.start();
        }
        return true;
    }

    public synchronized void pause() {
        if (calm != null) {
            calm.stop();
            calm = null;
        }
        if (ahead != null && !pressed && ahead.search != null) {
            ahead.search.pause();
        }
        ahead = pressed ? ahead : null;
    }

    public PlanSearch.Result press(RouteMemory.Request request, int threads, BooleanSupplier stopped, IntSupplier shown, Found onRoute)
            throws InterruptedException {
        RouteMemory.Place place;
        synchronized (this) {
            pause();
            pressed = true;
            place = opened(request, threads);
            ahead = place;
        }
        RouteAheadSearch search = place.search;
        try {
            Offer offer = new Offer(request, search, onRoute);
            offer.route(memory.recall(request));
            search.run(threads, Thread.NORM_PRIORITY, PRESS_WORK, (keys, yaws) -> offer.route(new RouteMemory.Route(keys, yaws)));
            if (REPAIR && !search.finished() && !offer.any()) {
                offer.route(memory.repair(request));
            }
            search.await(() -> {
                int ticks = shown.getAsInt();
                if (ticks > 0) {
                    search.shorterThan(ticks);
                }
                return stopped.getAsBoolean();
            }, POLL_MILLIS);
        } finally {
            search.pause();
            synchronized (this) {
                pressed = false;
            }
        }
        return search.result();
    }

    public synchronized void close() {
        pause();
        memory.clear();
        ahead = null;
    }

    private RouteMemory.Place opened(RouteMemory.Request request, int threads) {
        RouteMemory.Place place = memory.place(request);
        RouteMemory.Route known = memory.recall(request);
        if (place.search != null && place.search.hides(known == null ? Integer.MAX_VALUE : known.keys.length)) {
            RouteMemory.drop(place);
        }
        if (place.search == null) {
            place.search = new RouteAheadSearch(memory, place, threads);
            if (known != null) {
                memory.remember(place.request, known.keys, known.yaws);
                place.search.shorterThan(known.keys.length);
            }
        }
        int kept = 0;
        List<RouteMemory.Place> places = memory.places();
        for (int i = places.size() - 1; i >= 0; i--) {
            RouteMemory.Place other = places.get(i);
            if (other.search != null && ++kept > MOST_SEARCHES) {
                RouteMemory.drop(other);
            }
        }
        return place;
    }
}
