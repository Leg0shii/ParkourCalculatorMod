package de.legoshi.parkourcalc.core.routesearch;

public final class RouteLong implements RouteEngine {

    private static final long ALONE_NANOS = 0L * 1_000_000L;
    private static final long QUIET_NANOS = 10_000L * 1_000_000L;
    private static final long QUIET_MOST_NANOS = 40_000L * 1_000_000L;
    private static final double QUIET_SHARE = 1.0;
    private static final long BEHIND_NANOS = 3_000L * 1_000_000L;
    private static final double BEHIND_SHARE = 0.5;
    private static final long PLAIN_NANOS = 22_000L * 1_000_000L;
    private static final long LOOK_MILLIS = 50L;

    private final class Part {
        volatile long at;

        boolean behind() {
            long first = foundAt;
            long wait = BEHIND_NANOS + (long) (BEHIND_SHARE * (first - began));
            return first != 0L && leader != this && (this != plain || plainHadItsTurn()) && System.nanoTime() - Math.max(at, first) > wait;
        }
    }

    private final long began = System.nanoTime();
    private final Part plain = new Part();
    private final Part climb = new Part();
    private volatile Part leader;
    private volatile long foundAt;
    private volatile long gainedAt;
    private volatile boolean plainEnded;
    private int shortest = Integer.MAX_VALUE;

    @Override
    public boolean search(Task task, Found found) {
        Task forClimb = task.until(() -> quiet() || climb.behind());
        Thread beside = task.beside(() -> {
            if (waits(forClimb)) {
                new RouteSoloChain(true, false).search(forClimb, (keys, yaws) -> gains(climb, found, keys, yaws));
            }
        });
        try {
            new RouteSoloChain(true, true).search(task.until(() -> quiet() || plain.behind()), (keys, yaws) -> gains(plain, found, keys, yaws));
        } finally {
            plainEnded = true;
            joins(beside);
        }
        return gainedAt != 0L && !task.over();
    }

    private boolean waits(Task own) {
        try {
            while (!own.over() && !plainEnded && gainedAt == 0L && System.nanoTime() - began < ALONE_NANOS) {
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

    private boolean plainHadItsTurn() {
        return plainEnded || plain.at != 0L || System.nanoTime() - began > PLAIN_NANOS;
    }

    private boolean quiet() {
        long at = gainedAt;
        return at != 0L && plainHadItsTurn() && System.nanoTime() - at > Math.min(QUIET_MOST_NANOS, QUIET_NANOS + (long) (QUIET_SHARE * (at - began)));
    }
}
