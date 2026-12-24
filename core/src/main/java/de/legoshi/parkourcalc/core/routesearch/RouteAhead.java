package de.legoshi.parkourcalc.core.routesearch;


public final class RouteAhead {

    static final long WORK = 20_000_000L;
    private static final long ROOMY_HEAP = 3_000_000_000L;
    private static final int MOST_SEARCHES = Runtime.getRuntime().maxMemory() >= ROOMY_HEAP ? 3 : 1;

    private final RouteMemory memory;

    public RouteAhead(RouteMemory memory) {
        this.memory = memory;
    }

    public synchronized void close() {
        memory.clear();
    }

}
