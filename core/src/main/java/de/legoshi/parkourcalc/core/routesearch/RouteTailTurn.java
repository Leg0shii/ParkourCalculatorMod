package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

import java.util.function.Function;

final class RouteTailTurn {

    private static final boolean ON = !"false".equals(System.getProperty("pkc.route.tailWindows"));
    private static final long STILL_NANOS = Long.getLong("pkc.route.tailStill", 8000L) * 1_000_000L;
    private static final double SHARE = Double.parseDouble(System.getProperty("pkc.route.tailShare", "0.5"));
    private static final long WAIT_MILLIS = 20L;

    private final int threads;
    private final Function<PlanSearch.Given, RouteTailWindows> opening;
    private RouteTailWindows windows;
    private int ticks = Integer.MAX_VALUE;
    private boolean busy;
    private boolean dry;
    private long began;
    private long gained;
    private long spent;
    private int waiting;

    RouteTailTurn(int threads, Function<PlanSearch.Given, RouteTailWindows> opening) {
        this.threads = threads;
        this.opening = opening;
    }

    boolean slice(int[] keys, float[] yaws) {
        if (!ON || !mine(keys)) {
            return false;
        }
        long t0 = System.nanoTime();
        boolean ran = false;
        try {
            PlanSearch.Given route = new PlanSearch.Given(keys, yaws);
            if (windows == null) {
                windows = opening.apply(route);
            } else {
                windows.given(route);
            }
            ran = windows.slice();
        } finally {
            free(System.nanoTime() - t0, !ran);
        }
        return ran;
    }

    synchronized boolean waits() {
        if (!busy || waiting >= threads - 1) {
            return false;
        }
        waiting++;
        try {
            wait(WAIT_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            waiting--;
        }
        return true;
    }

    private synchronized boolean mine(int[] keys) {
        long now = System.nanoTime();
        if (keys.length < ticks) {
            ticks = keys.length;
            gained = now;
            dry = false;
        }
        if (busy || dry || now - gained < STILL_NANOS && windows == null) {
            return false;
        }
        if (began == 0L) {
            began = now;
        }
        if (spent > SHARE * (now - began)) {
            return false;
        }
        busy = true;
        return true;
    }

    private synchronized void free(long nanos, boolean over) {
        spent += nanos;
        busy = false;
        dry = over;
        notifyAll();
    }

    synchronized String note() {
        return windows == null || busy ? "" : windows.note();
    }
}
