package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

final class RouteChainOrders {

    private static final int REACH = Integer.getInteger("pkc.route.ordersReach", 8);
    private static final int OVERTAKEN = Integer.getInteger("pkc.route.ordersOvertaken", 3);
    private static final int SEARCHES = Integer.getInteger("pkc.route.ordersThreads", 0);
    private static final int WIDE = Integer.getInteger("pkc.route.ordersWide", 2);
    private static final double PATIENCE = Double.parseDouble(System.getProperty("pkc.route.ordersPatience", "12"));
    private static final int FRUITLESS = Integer.getInteger("pkc.route.ordersFruitless", 3);
    private static final int THREADS_EACH = 7;
    private static final int FEW_THREADS = 3;
    private static final int MOST_ORDERS = 200;

    private static final class Order {
        double[][] places;
        int asked = Integer.MAX_VALUE;
        int widely = Integer.MAX_VALUE;
        boolean runs;

        int ticks() {
            return places.length - 1;
        }
    }

    private final IntFunction<FastWorld> worlds;
    private final FastPlayer origin;
    private final RouteGoal goal;
    private final BooleanSupplier over;
    private final int searches;
    private final BiConsumer<int[], float[]> found;
    private final long began = System.nanoTime();
    private final StringBuilder note = new StringBuilder();
    private final Map<List<Integer>, Order> orders = new HashMap<List<Integer>, Order>();
    private final List<FastPlayer[]> waiting = new ArrayList<FastPlayer[]>();
    private RouteChainMap map;
    private int running;
    private boolean broken;
    private volatile int shortest = Integer.MAX_VALUE;
    private int calls;
    private long spent;
    private int fruitless;
    private int fruitlessAt;

    RouteChainOrders(IntFunction<FastWorld> worlds, FastPlayer origin, RouteGoal goal, int threads, BooleanSupplier over, BiConsumer<int[], float[]> found) {
        this.worlds = worlds;
        this.origin = origin.copy();
        this.goal = goal;
        this.over = over;
        this.searches = SEARCHES > 0 ? SEARCHES : threads < FEW_THREADS ? 0 : Math.max(1, threads / THREADS_EACH);
        this.found = found;
    }

    synchronized void on(RouteChainMap known) {
        map = known;
        for (FastPlayer[] states : waiting) {
            add(states);
        }
        waiting.clear();
    }

    synchronized void meet(FastPlayer[] states) {
        int ticks = states.length - 1;
        shortest = Math.min(shortest, ticks);
        if (searches == 0 || ticks >= shortest + REACH) {
            return;
        }
        if (map == null) {
            waiting.add(states);
        } else {
            add(states);
        }
    }

    private void add(FastPlayer[] states) {
        List<Integer> way = way(states);
        Order order = orders.get(way);
        if (order == null) {
            if (orders.size() >= MOST_ORDERS) {
                return;
            }
            order = new Order();
            orders.put(way, order);
        } else if (order.ticks() <= states.length - 1) {
            return;
        }
        order.places = new double[states.length][];
        for (int t = 0; t < states.length; t++) {
            order.places[t] = new double[]{states[t].posX, states[t].posY, states[t].posZ, states[t].onGround ? 1.0 : 0.0};
        }
    }

    private List<Integer> way(FastPlayer[] states) {
        List<Integer> out = new ArrayList<Integer>();
        for (int t = 1; t < states.length; t++) {
            if (states[t].onGround && !states[t - 1].onGround) {
                RouteChainMap.Node node = map.under(states[t]);
                out.add(node == null ? PlanMap.NONE : node.surface);
            }
        }
        return out;
    }

    private Order next(boolean wide) {
        Order best = null;
        for (Order order : orders.values()) {
            boolean due = !order.runs && order.ticks() < shortest + (wide ? 1 : REACH) && order.ticks() < (wide ? order.widely : order.asked);
            if (due && (best == null || order.ticks() < best.ticks())) {
                best = order;
            }
        }
        return best;
    }

    synchronized boolean busy() {
        return running > 0;
    }

    boolean step() {
        Order order;
        boolean wide = false;
        double[][] places;
        synchronized (this) {
            if (map == null || broken || fruitless >= FRUITLESS && shortest > fruitlessAt - OVERTAKEN || running >= searches || over.getAsBoolean()) {
                return false;
            }
            order = next(false);
            if (order == null && searches >= WIDE && WIDE > 0 && running == 0) {
                order = next(true);
                wide = true;
            }
            if (order == null) {
                return false;
            }
            running += wide ? searches : 1;
            order.runs = true;
            places = order.places;
            calls++;
        }
        long t0 = System.nanoTime();
        int[] now = {places.length - 1};
        try {
            search(order, places, wide, now);
        } catch (RuntimeException e) {
            synchronized (this) {
                note.append(" stopped by ").append(e);
                broken = true;
            }
        } finally {
            synchronized (this) {
                running -= wide ? searches : 1;
                boolean gained = now[0] < places.length - 1;
                fruitless = gained ? 0 : fruitless + 1;
                fruitlessAt = shortest;
                order.runs = false;
                order.asked = Math.min(order.asked, now[0]);
                order.widely = wide ? Math.min(order.widely, now[0]) : order.widely;
                spent += System.nanoTime() - t0;
            }
        }
        return true;
    }

    private void search(Order order, double[][] places, boolean wide, int[] now) {
        long since = System.nanoTime();
        RouteOrderLane lane = new RouteOrderLane(worlds, goal, map, wide ? searches : 1, () -> over.getAsBoolean() || overtaken(order, now)
                || !wide && now[0] == places.length - 1 && System.nanoTime() - since > PATIENCE * 1.0e9);
        lane.wide = wide;
        lane.found = way -> {
            synchronized (this) {
                now[0] = Math.min(now[0], way.keys.length);
                note.append(String.format(Locale.ROOT, " %d to %d at %.1f%s", places.length - 1, way.keys.length, (System.nanoTime() - began) / 1.0e9, wide ? " wide" : ""));
            }
            found.accept(way.keys, way.yaws);
        };
        lane.better(origin.copy(), places);
    }

    private synchronized boolean overtaken(Order order, int[] now) {
        return shortest <= now[0] - REACH || order.ticks() <= now[0] - OVERTAKEN;
    }

    synchronized String note() {
        return String.format(Locale.ROOT, "orders asked %d times of %d, %.1f s,%s", calls, orders.size(), spent / 1.0e9, note.length() == 0 ? " found nothing" : note);
    }
}
