package de.legoshi.parkourcalc.core.route.model;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;

public final class HeapFloor {

    private static final long WINDOW_NANOS = 2_000_000_000L;
    private static final double FULL = 0.85;
    private static final double CHOKED = 0.5;
    private static final int MOST_CHOKED = 2;

    private long since = System.nanoTime();
    private long least = Long.MAX_VALUE;
    private long cleaned = cleaning();
    private int choked;
    private double share;

    public synchronized double share() {
        Runtime runtime = Runtime.getRuntime();
        long now = System.nanoTime();
        least = Math.min(least, runtime.totalMemory() - runtime.freeMemory());
        if (now - since >= WINDOW_NANOS) {
            long total = cleaning();
            share = (double) least / runtime.maxMemory();
            choked = share > FULL && (total - cleaned) * 1.0e6 > CHOKED * (now - since) ? choked + 1 : 0;
            cleaned = total;
            least = Long.MAX_VALUE;
            since = now;
        }
        return share;
    }

    public synchronized boolean isFull() {
        share();
        return choked >= MOST_CHOKED;
    }

    public static long cleaning() {
        long out = 0L;
        for (GarbageCollectorMXBean bean : ManagementFactory.getGarbageCollectorMXBeans()) {
            out += Math.max(0L, bean.getCollectionTime());
        }
        return out;
    }
}
