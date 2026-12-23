package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

final class RouteChainOrders {

    private static final int BEHIND = Integer.getInteger("pkc.route.ordersBehind", 6);
    private static final int THREADS = Integer.getInteger("pkc.route.ordersThreads", 0);

    private static final int WIDE = Integer.getInteger("pkc.route.ordersWide", 3);

    private final IntFunction<FastWorld> worlds;
    private final FastPlayer origin;
    private final RouteGoal goal;
    private final BooleanSupplier over;
    private final int threads;
    private final BiConsumer<int[], float[]> found;
    private final long began = System.nanoTime();
    private final StringBuilder note = new StringBuilder();
    private int asked = Integer.MAX_VALUE;
    private int widely = Integer.MAX_VALUE;
    private int running;
    private volatile int shortest = Integer.MAX_VALUE;
    private volatile int now = Integer.MAX_VALUE;
    private int calls;
    private long spent;

    RouteChainOrders(IntFunction<FastWorld> worlds, FastPlayer origin, RouteGoal goal, int threads, BooleanSupplier over, BiConsumer<int[], float[]> found) {
        this.worlds = worlds;
        this.origin = origin;
        this.goal = goal;
        this.over = over;
        this.threads = THREADS > 0 ? THREADS : threads < 3 ? 0 : Math.max(1, threads / 7);
        this.found = found;
    }

    synchronized boolean due(int ticks) {
        shortest = Math.min(shortest, ticks);
        return threads > 0 && running == 0 && (ticks < asked || WIDE > 0 && threads >= WIDE && ticks < widely) && !over.getAsBoolean();
    }

    synchronized boolean busy() {
        return running > 0;
    }

    boolean step(RouteChainMap map, FastPlayer[] states) {
        int ticks = states.length - 1;
        boolean wide;
        synchronized (this) {
            if (!due(ticks)) {
                return false;
            }
            running++;
            wide = ticks >= asked;
            asked = Math.min(asked, ticks);
            widely = wide ? ticks : widely;
            now = ticks;
            calls++;
        }
        long t0 = System.nanoTime();
        try {
            double[][] places = new double[states.length][];
            for (int t = 0; t < states.length; t++) {
                places[t] = new double[]{states[t].posX, states[t].posY, states[t].posZ, states[t].onGround ? 1.0 : 0.0};
            }
            RouteOrderLane lane = new RouteOrderLane(worlds, goal, map, threads, () -> over.getAsBoolean() || shortest <= now - BEHIND);
            lane.wide = wide;
            lane.found = way -> {
                now = Math.min(now, way.keys.length);
                tell(ticks, way.keys.length, wide);
                found.accept(way.keys, way.yaws);
            };
            lane.better(origin.copy(), places);
        } catch (RuntimeException e) {
            stop(e);
        } finally {
            synchronized (this) {
                running--;
                asked = Math.min(asked, now);
                widely = wide ? Math.min(widely, now) : widely;
                spent += System.nanoTime() - t0;
            }
        }
        return true;
    }

    private synchronized void tell(int from, int ticks, boolean wide) {
        note.append(String.format(Locale.ROOT, " %d to %d at %.1f%s", from, ticks, (System.nanoTime() - began) / 1.0e9, wide ? " wide" : ""));
    }

    private synchronized void stop(RuntimeException e) {
        note.append(" stopped by ").append(e);
        asked = 0;
        widely = 0;
    }

    synchronized String note() {
        return String.format(Locale.ROOT, "orders asked %d times, %.1f s,%s", calls, spent / 1.0e9, note.length() == 0 ? " found nothing" : note);
    }
}
