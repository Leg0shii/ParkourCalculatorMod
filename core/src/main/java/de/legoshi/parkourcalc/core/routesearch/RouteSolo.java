package de.legoshi.parkourcalc.core.routesearch;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;

public final class RouteSolo implements RouteEngine {

    private static final long ALONE_NANOS = Long.getLong("pkc.route.soloMostMs", 8000L) * 1_000_000L;
    private static final double QUIET_SHARE = Double.parseDouble(System.getProperty("pkc.route.soloQuiet", "1.0"));
    private static final long QUIET_NANOS = Long.getLong("pkc.route.soloQuietMs", 300L) * 1_000_000L;
    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

    private boolean alone;
    private long began;
    private volatile long gainedAt;
    private volatile int ticks;
    private volatile boolean stopped;
    private volatile boolean quiet;

    @Override
    public boolean search(Task task, Found found) {
        alone = task.threads <= 1;
        began = clock();
        PlanSearch.Config c = new PlanSearch.Config();
        c.solo = alone;
        c.threads = Math.max(1, task.threads);
        c.cancelled = () -> over(task);
        c.onRoute = (keys, yaws) -> gain(found, keys, yaws);
        new PlanSearch(task.world, task.worlds, task.origin(), task.goal, c).run();
        return ticks > 0 && !stopped;
    }

    private long clock() {
        return alone ? THREADS.getCurrentThreadCpuTime() : System.nanoTime();
    }

    private long spent() {
        return clock() - began;
    }

    private synchronized void gain(Found found, int[] keys, float[] yaws) {
        if (!found.take(keys, yaws) || ticks > 0 && keys.length >= ticks) return;
        gainedAt = spent();
        ticks = keys.length;
    }

    private boolean over(Task task) {
        if (stopped || quiet) return true;
        if (task.over()) return stopped = true;
        long now = spent();
        if (ticks == 0) return stopped = now > ALONE_NANOS;
        return quiet = now - gainedAt > QUIET_NANOS + (long) (QUIET_SHARE * gainedAt);
    }
}
