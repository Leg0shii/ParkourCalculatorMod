package de.legoshi.parkourcalc.core.routesearch;

public final class RouteLong implements RouteEngine {

    private static final long ALONE_NANOS = Long.getLong("pkc.route.longAloneMs", 14_000L) * 1_000_000L;
    private static final long QUIET_NANOS = Long.getLong("pkc.route.longQuietMs", 3_000L) * 1_000_000L;
    private static final long QUIET_MOST_NANOS = Long.getLong("pkc.route.longQuietMostMs", 12_000L) * 1_000_000L;
    private static final double QUIET_SHARE = Double.parseDouble(System.getProperty("pkc.route.longQuietShare", "0.4"));
    private static final long LOOK_MILLIS = 50L;

    private final long began = System.nanoTime();
    private volatile long gainedAt;
    private volatile boolean setsEnded;
    private int shortest = Integer.MAX_VALUE;

    @Override
    public boolean search(Task task, Found found) {
        Task own = task.until(this::quiet);
        Found all = (keys, yaws) -> gains(found, keys, yaws);
        Thread climb = task.beside(() -> {
            if (waits(own)) {
                new RouteSoloChain().search(own, all);
            }
        });
        try {
            new RouteSets().search(own, all);
        } finally {
            setsEnded = true;
            joins(climb);
        }
        return gainedAt != 0L && !task.over();
    }

    private boolean waits(Task own) {
        try {
            while (!own.over() && !setsEnded && gainedAt == 0L && System.nanoTime() - began < ALONE_NANOS) {
                Thread.sleep(LOOK_MILLIS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
        return !own.over() && gainedAt == 0L;
    }

    private static void joins(Thread climb) {
        try {
            climb.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private synchronized boolean gains(Found found, int[] keys, float[] yaws) {
        if (keys.length >= shortest || !found.take(keys, yaws)) {
            return false;
        }
        shortest = keys.length;
        gainedAt = System.nanoTime();
        return true;
    }

    private boolean quiet() {
        long at = gainedAt;
        return at != 0L && System.nanoTime() - at > Math.min(QUIET_MOST_NANOS, QUIET_NANOS + (long) (QUIET_SHARE * (at - began)));
    }
}
