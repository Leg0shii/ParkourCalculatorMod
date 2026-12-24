package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.RouteEngine;
import de.legoshi.parkourcalc.core.route.near.PlanMedium;

public final class RouteLong implements RouteEngine {

    private static final int PLAIN_SHARE = 3;
    private static final long QUIET_NANOS = 10_000L * 1_000_000L;
    private static final long QUIET_MOST_NANOS = 40_000L * 1_000_000L;
    private static final double QUIET_SHARE = 1.0;
    private static final long BEHIND_NANOS = 3_000L * 1_000_000L;
    private static final double BEHIND_SHARE = 0.5;
    private static final long PLAIN_NANOS = 22_000L * 1_000_000L;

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
    private final Part steps = new Part();
    private volatile Part leader;
    private volatile long foundAt;
    private volatile long gainedAt;
    private volatile boolean plainEnded;
    private int shortest = Integer.MAX_VALUE;

    @Override
    public boolean search(Task task, Found found) {
        if (!PlanMedium.holds(task.origin())) {
            return clear(task, found);
        }
        PlanMedium.Way way = PlanMedium.nearest(task.world, task.worlds, task.origin(), task.goal);
        return way != null && clear(task.after(way.player, way.ticks), (keys, yaws) -> found.take(way.keys(keys), way.yaws(yaws)));
    }

    private boolean clear(Task task, Found found) {
        int plainThreads = Math.max(1, task.threads / PLAIN_SHARE);
        Task forSteps = task.on(task.threads - plainThreads).until(() -> quiet() || steps.behind());
        Thread beside = task.beside(() -> new RouteSteps().search(forSteps, (keys, yaws) -> gains(steps, found, keys, yaws)));
        try {
            new RouteSoloChain(true, true).search(task.on(plainThreads).until(() -> quiet() || plain.behind()), (keys, yaws) -> gains(plain, found, keys, yaws));
        } finally {
            plainEnded = true;
            joins(beside);
        }
        return gainedAt != 0L && !task.over();
    }

    private static void joins(Thread steps) {
        try {
            steps.join();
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
