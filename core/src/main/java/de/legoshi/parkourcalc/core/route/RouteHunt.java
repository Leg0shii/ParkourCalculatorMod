package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.route.far.RouteLong;
import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;
import de.legoshi.parkourcalc.core.route.near.RouteSolo;

import java.util.function.BooleanSupplier;
import java.util.function.Function;

final class RouteHunt {

    private static final int FAR_TICKS = 90;
    private static final int MANY_CORES = 8;
    private static final long ALONE_NANOS = Runtime.getRuntime().availableProcessors() < MANY_CORES ? 2_000_000_000L : 500_000_000L;
    private static final long MOST_NANOS = 120_000_000_000L;
    private static final long LOOK_MILLIS = 10L;

    private final FastWorld world;
    private final FastWorld[] timeline;
    private final FastPlayer start;
    private final RouteGoal goal;
    private final int threads;
    private final BooleanSupplier stopped;
    private final Function<Runnable, Thread> crew;
    private final RouteEngine.Found found;
    private final long began = System.nanoTime();
    private volatile int ticks;
    private volatile boolean nearOver;

    RouteHunt(FastWorld world, FastWorld[] timeline, FastPlayer start, RouteGoal goal, int threads, BooleanSupplier stopped,
              Function<Runnable, Thread> crew, RouteEngine.Found found) {
        this.world = world;
        this.timeline = timeline;
        this.start = start;
        this.goal = goal;
        this.threads = threads;
        this.stopped = stopped;
        this.crew = crew;
        this.found = found;
    }

    void run() throws InterruptedException {
        RouteEngine near = new RouteSolo();
        RouteEngine.Task nearTask = task(1).until(() -> ticks == 0 && near.firstPossibleTick() >= FAR_TICKS);
        Thread nearThread = crew.apply(() -> {
            try {
                near.search(nearTask, this::lands);
            } finally {
                nearOver = true;
            }
        });
        nearThread.start();
        while (!nearOver && ticks == 0 && System.nanoTime() - began < ALONE_NANOS) {
            nearThread.join(LOOK_MILLIS);
        }
        if (ticks == 0 && !over()) {
            new RouteLong().search(task(threads), this::lands);
        }
        nearThread.join();
    }

    private RouteEngine.Task task(int threads) {
        return new RouteEngine.Task(world, timeline, start, goal, threads, () -> ticks, this::over, crew);
    }

    private boolean over() {
        return stopped.getAsBoolean() || ticks == 0 && System.nanoTime() - began > MOST_NANOS;
    }

    private synchronized boolean lands(int[] keys, float[] yaws) {
        if (ticks > 0 && keys.length >= ticks || !found.take(keys, yaws)) return false;
        ticks = keys.length;
        return true;
    }
}
