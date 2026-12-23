package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.Arrays;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

final class RouteChainOrders {

    private static final int LEAST = 20;
    private static final int CREW = 14;
    private static final String ASKED = System.getProperty("pkc.route.orders");
    private static final int BEHIND = Integer.getInteger("pkc.route.ordersBehind", 6);
    private static final int THREADS = Integer.getInteger("pkc.route.ordersThreads", 0);

    private static final int WIDE = Integer.getInteger("pkc.route.ordersWide", 3);

    private final IntFunction<FastWorld> worlds;
    private final FastPlayer origin;
    private final RouteGoal goal;
    private final BooleanSupplier over;
    private final int threads;
    private final boolean on;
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
        this.on = ASKED == null ? threads >= CREW : !"false".equals(ASKED);
        this.threads = THREADS > 0 ? THREADS : threads < 3 ? 0 : Math.max(1, threads / 7);
        this.found = found;
    }

    boolean on() {
        return on;
    }

    synchronized boolean due(int ticks) {
        shortest = Math.min(shortest, ticks);
        return threads > 0 && running == 0 && (ticks < asked || WIDE > 0 && threads >= WIDE && ticks < widely) && !over.getAsBoolean();
    }

    synchronized boolean busy() {
        return running > 0;
    }

    boolean step(RouteChainMap map, FastPlayer[] states, int[] keys, float[] yaws) {
        int ticks = states.length - 1;
        int ashore = ashore(states);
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
            if (ticks - ashore < LEAST) {
                return true;
            }
            double[][] places = new double[states.length - ashore][];
            for (int t = 0; t < places.length; t++) {
                FastPlayer p = states[ashore + t];
                places[t] = new double[]{p.posX, p.posY, p.posZ, p.onGround ? 1.0 : 0.0};
            }
            RouteOrderLane lane = new RouteOrderLane(ashore == 0 ? worlds : t -> worlds.apply(ashore + t), goal, map, threads, () -> over.getAsBoolean() || shortest <= now - BEHIND);
            lane.wide = wide;
            lane.found = way -> {
                int[] k = Arrays.copyOf(keys, ashore + way.keys.length);
                float[] y = Arrays.copyOf(yaws, k.length);
                System.arraycopy(way.keys, 0, k, ashore, way.keys.length);
                System.arraycopy(way.yaws, 0, y, ashore, way.yaws.length);
                now = Math.min(now, k.length);
                tell(ticks, k.length, wide);
                found.accept(k, y);
            };
            lane.better(ashore == 0 ? origin.copy() : states[ashore].copy(), places);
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

    static int ashore(FastPlayer[] states) {
        int wet = -1;
        for (int t = 0; t < states.length; t++) {
            FastPlayer p = states[t];
            wet = p.inWater || p.inWeb || (p.medium & ~Movement189.MEDIUM_LADDER) != 0 ? t : wet;
        }
        for (int t = wet + 1; wet >= 0 && t < states.length; t++) {
            if (states[t].onGround && !states[t - 1].onGround) {
                return t;
            }
        }
        return wet < 0 ? 0 : states.length - 1;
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
