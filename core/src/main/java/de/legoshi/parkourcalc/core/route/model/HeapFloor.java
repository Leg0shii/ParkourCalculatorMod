package de.legoshi.parkourcalc.core.route.model;

public final class HeapFloor {

    private static final long WINDOW_NANOS = 2_000_000_000L;

    private long since = System.nanoTime();
    private long least = Long.MAX_VALUE;
    private double share;

    public synchronized double share() {
        Runtime runtime = Runtime.getRuntime();
        long now = System.nanoTime();
        least = Math.min(least, runtime.totalMemory() - runtime.freeMemory());
        if (now - since >= WINDOW_NANOS) {
            share = (double) least / runtime.maxMemory();
            least = Long.MAX_VALUE;
            since = now;
        }
        return share;
    }
}
