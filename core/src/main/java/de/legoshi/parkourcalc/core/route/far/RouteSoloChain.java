package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.FacingTurn;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;

import java.util.function.BooleanSupplier;

public final class RouteSoloChain implements RouteEngine {

    private static final long QUIET_NANOS = 40000L * 1_000_000L;
    private static final long MOST_NANOS = 90000L * 1_000_000L;
    private static final int THREADS = 2;
    private static final int MOST_THREADS = Math.max(1, Math.min(6, Runtime.getRuntime().availableProcessors() / 4));

    private volatile int shortest = Integer.MAX_VALUE;
    private volatile long gainedAt;
    private final boolean alone;
    private final boolean plain;

    public RouteSoloChain() {
        this(false, false);
    }

    RouteSoloChain(boolean alone, boolean plain) {
        this.alone = alone;
        this.plain = plain;
    }

    @Override
    public boolean search(Task task, Found found) {
        long began = System.nanoTime();
        FastPlayer origin = task.origin();
        origin.follows = true;
        origin.facing = origin.yaw;
        RouteChain[] chain = new RouteChain[1];
        BooleanSupplier over = () -> {
            long now = System.nanoTime();
            return task.over() || now - began > MOST_NANOS || gainedAt != 0L && now - gainedAt > QUIET_NANOS;
        };
        RouteChain.Config c = new RouteChain.Config();
        c.threads = task.threads;
        c.growsTo = alone ? Math.max(THREADS, MOST_THREADS) : MOST_THREADS;
        c.growsSoon = alone;
        c.climbs = !plain;
        c.rushes = !plain;
        c.exactEnough = !plain;
        c.exactRefuses = !plain;
        c.drySwims = !plain;
        c.cancelled = () -> {
            int best = task.bestTicks();
            if (best > 0 && chain[0] != null) {
                chain[0].shorterThan(best);
            }
            return over.getAsBoolean();
        };
        c.onRoute = (keys, yaws) -> take(found, keys, FacingTurn.followed(origin.yaw, yaws));
        chain[0] = new RouteChain(task.world, task.worlds, origin, task.goal, c);
        chain[0].run();
        return shortest < Integer.MAX_VALUE && !task.over();
    }

    private synchronized boolean take(Found found, int[] keys, float[] yaws) {
        if (keys.length >= shortest || !found.take(keys, yaws)) {
            return false;
        }
        shortest = keys.length;
        gainedAt = System.nanoTime();
        return true;
    }

}
