package de.legoshi.parkourcalc.core.routesearch;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;

public final class RouteAhead {

    public static final boolean ON = Boolean.getBoolean("pkc.route.ahead");
    private static final int THREADS = Integer.getInteger("pkc.route.aheadThreads", 2);
    static final long WORK = Long.getLong("pkc.route.aheadWork", 20_000_000L);
    private static final long PRESS_WORK = Long.getLong("pkc.route.planWork", 30_000_000L);
    static final long WATER_WORK = Long.getLong("pkc.route.planWaterWork", 90_000_000L);
    private static final long ROOMY_HEAP = 3_000_000_000L;
    private static final int MOST_SEARCHES = Integer.getInteger("pkc.route.aheadKept", Runtime.getRuntime().maxMemory() >= ROOMY_HEAP ? 3 : 1);
    private static final boolean REPAIR = !"false".equals(System.getProperty("pkc.route.aheadRepair"));
    private static final boolean LONG = !"false".equals(System.getProperty("pkc.route.aheadLong"));
    private static final boolean CALM = !"false".equals(System.getProperty("pkc.route.aheadCalm"));
    private static final long POLL_MILLIS = 20L;

    public interface Found {
        boolean lands(int[] keys, float[] yaws);
    }

    private final class Offer {
        private final RouteMemory.Request request;
        private final RouteMemory.Place place;
        private final RouteAheadSearch search;
        private final Found onRoute;
        private int least = Integer.MAX_VALUE;

        Offer(RouteMemory.Request request, RouteMemory.Place place, RouteAheadSearch search, Found onRoute) {
            this.request = request;
            this.place = place;
            this.search = search;
            this.onRoute = onRoute;
        }

        synchronized boolean any() {
            return least < Integer.MAX_VALUE;
        }

        void route(RouteMemory.Route route) {
            if (route != null && offered(route)) {
                memory.keep(place, route);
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
    private RouteAheadLong longer;
    private Object pressing;

    public RouteAhead(RouteMemory memory) {
        this.memory = memory;
    }

    public RouteMemory memory() {
        return memory;
    }

    public synchronized boolean prepare(RouteMemory.Request request) {
        return prepare(request, () -> true, 0L);
    }

    public synchronized boolean prepare(RouteMemory.Request request, BooleanSupplier wanted) {
        return prepare(request, wanted, 0L);
    }

    public synchronized boolean fruitless() {
        return pressing == null && ahead != null && ahead.search != null && !ahead.search.running() && !(longer != null && longer.running()) && memory.best(ahead) == null;
    }

    public synchronized boolean prepare(RouteMemory.Request request, BooleanSupplier wanted, long work) {
        if (pressing != null || !wanted.getAsBoolean()) {
            return false;
        }
        RouteMemory.Place place = opened(request, THREADS);
        if (place != ahead) {
            pause();
        }
        ahead = place;
        place.search.run(THREADS, Thread.MIN_PRIORITY, work > 0L ? work : WORK, null);
        if (LONG && longer == null && work <= 0L) {
            longer = new RouteAheadLong(memory, place, THREADS, () -> resumed(place));
            longer.start();
        }
        if (CALM && calm == null) {
            calm = new RouteAheadCalm(memory, place, THREADS, longer);
            calm.start();
        }
        return true;
    }

    private synchronized void resumed(RouteMemory.Place place) {
        if (ahead == place && pressing == null && place.search != null) {
            place.search.run(THREADS, Thread.MIN_PRIORITY, WORK, null);
        }
    }

    public synchronized void pause() {
        if (longer != null) {
            longer.stop();
            longer = null;
        }
        if (calm != null) {
            calm.stop();
            calm = null;
        }
        if (ahead != null && pressing == null && ahead.search != null) {
            ahead.search.pause();
        }
        ahead = pressing != null ? ahead : null;
    }

    public PlanSearch.Result press(RouteMemory.Request request, int threads, BooleanSupplier stopped, IntSupplier shown, Found onRoute)
            throws InterruptedException {
        Object own = new Object();
        RouteMemory.Place place;
        RouteAheadSearch search;
        synchronized (this) {
            pause();
            Object before = pressing;
            pressing = own;
            boolean opens = false;
            try {
                if (stopped.getAsBoolean()) {
                    return null;
                }
                place = opened(request, threads);
                search = place.search;
                ahead = place;
                opens = true;
            } finally {
                pressing = opens ? own : before;
            }
        }
        Offer offer = new Offer(request, place, search, onRoute);
        RouteAheadSearch.Listener listener = (keys, yaws) -> offer.route(new RouteMemory.Route(keys, yaws));
        try {
            offer.route(memory.recall(request));
            synchronized (this) {
                if (pressing == own) {
                    search.run(threads, Thread.NORM_PRIORITY, PRESS_WORK, listener);
                }
            }
            for (RouteMemory.Route route : memory.routes(place)) {
                offer.route(route);
            }
            if (REPAIR && !search.finished() && !offer.any()) {
                offer.route(memory.repair(request));
            }
            search.await(listener, () -> {
                int ticks = shown.getAsInt();
                if (ticks > 0) {
                    search.shorterThan(ticks);
                }
                return stopped.getAsBoolean();
            }, POLL_MILLIS);
        } finally {
            search.pause(listener);
            synchronized (this) {
                pressing = pressing == own ? null : pressing;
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
        if (place.search != null && (place.search.failed() || place.search.hides(known == null ? Integer.MAX_VALUE : known.keys.length))) {
            RouteMemory.drop(place);
        }
        if (place.search == null) {
            place.search = new RouteAheadSearch(memory, place, threads);
            if (known != null) {
                memory.keep(place, known);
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
