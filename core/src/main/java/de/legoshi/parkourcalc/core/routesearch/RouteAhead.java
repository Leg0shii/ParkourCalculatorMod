package de.legoshi.parkourcalc.core.routesearch;


public final class RouteAhead {

    static final long WORK = 20_000_000L;

    private final RouteMemory memory;

    public RouteAhead(RouteMemory memory) {
        this.memory = memory;
    }

    public synchronized void close() {
        memory.clear();
    }

}
