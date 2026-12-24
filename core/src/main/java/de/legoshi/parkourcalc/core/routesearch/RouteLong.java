package de.legoshi.parkourcalc.core.routesearch;

public final class RouteLong implements RouteEngine {

    private static final long ALONE_NANOS = Long.getLong("pkc.route.longAloneMs", 0L) * 1_000_000L;
    private static final long QUIET_NANOS = Long.getLong("pkc.route.longQuietMs", 7_000L) * 1_000_000L;
    private static final long QUIET_MOST_NANOS = Long.getLong("pkc.route.longQuietMostMs", 16_000L) * 1_000_000L;
    private static final double QUIET_SHARE = Double.parseDouble(System.getProperty("pkc.route.longQuietShare", "0.4"));
    private static final long BEHIND_NANOS = Long.getLong("pkc.route.longBehindMs", 3_000L) * 1_000_000L;
    private static final double BEHIND_SHARE = Double.parseDouble(System.getProperty("pkc.route.longBehindShare", "0.5"));
    private static final long SETS_NANOS = Long.getLong("pkc.route.longSetsMs", 22_000L) * 1_000_000L;
    private static final long LOOK_MILLIS = 50L;

    private final class Part {
        volatile long at;

        boolean behind() {
            long first = foundAt;
            long wait = BEHIND_NANOS + (long) (BEHIND_SHARE * (first - began));
            return BEHIND_NANOS > 0L && first != 0L && leader != this && (this != sets || setsHadTheirTurn()) && System.nanoTime() - Math.max(at, first) > wait;
        }
    }

    private final long began = System.nanoTime();
    private final Part sets = new Part();
    private final Part climb = new Part();
    private volatile Part leader;
    private volatile long foundAt;
    private volatile long gainedAt;
    private volatile boolean setsEnded;
    private int shortest = Integer.MAX_VALUE;

    @Override
    public boolean search(Task task, Found found) {
        Task forClimb = task.until(() -> quiet() || climb.behind());
        Thread beside = task.beside(() -> {
            if (waits(forClimb)) {
                new RouteSoloChain(true).search(forClimb, (keys, yaws) -> gains(climb, found, keys, yaws));
            }
        });
        try {
            new RouteSets().search(task.until(() -> quiet() || sets.behind()), (keys, yaws) -> gains(sets, found, keys, yaws));
        } finally {
            setsEnded = true;
            joins(beside);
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

    private synchronized boolean gains(Part part, Found found, int[] keys, float[] yaws) {
        if (keys.length >= shortest || !found.take(keys, yaws)) {
            return false;
        }
        shortest = keys.length;
        gainedAt = System.nanoTime();
        part.at = gainedAt;
        leader = part;
        foundAt = foundAt == 0L ? gainedAt : foundAt;
        return true;
    }

    private boolean setsHadTheirTurn() {
        return setsEnded || sets.at != 0L || System.nanoTime() - began > SETS_NANOS;
    }

    private boolean quiet() {
        long at = gainedAt;
        return at != 0L && setsHadTheirTurn() && System.nanoTime() - at > Math.min(QUIET_MOST_NANOS, QUIET_NANOS + (long) (QUIET_SHARE * (at - began)));
    }
}
