package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.ArrayList;
import java.util.Comparator;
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
    private static final double REACH_SHARE = 0.05;
    private static final double OVERTAKEN_SHARE = 0.03;
    private static final int SEARCHES = Integer.getInteger("pkc.route.ordersThreads", 0);
    private static final int WIDE = Integer.getInteger("pkc.route.ordersWide", 2);
    private static final double PATIENCE = Double.parseDouble(System.getProperty("pkc.route.ordersPatience", "12"));
    private static final int FRUITLESS = Integer.getInteger("pkc.route.ordersFruitless", 3);
    private static final boolean TRACE = Boolean.getBoolean("pkc.route.ordersTrace");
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
        if (searches == 0 || ticks >= shortest + reach()) {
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

    private String sizes() {
        StringBuilder out = new StringBuilder();
        for (Map.Entry<List<Integer>, Order> e : orders.entrySet()) {
            out.append(' ').append(e.getKey().size()).append(':').append(e.getValue().ticks());
        }
        return out.toString();
    }

    private List<Order> due(boolean wide) {
        List<Order> out = new ArrayList<Order>();
        for (Order order : orders.values()) {
            if (!order.runs && order.ticks() < shortest + (wide ? 1 : reach()) && order.ticks() < (wide ? order.widely : order.asked)) {
                out.add(order);
            }
        }
        out.sort(Comparator.comparingInt(Order::ticks));
        return out;
    }

    synchronized boolean busy() {
        return running > 0;
    }

    boolean step() {
        Order order;
        boolean wide = false;
        int threads;
        double[][] places;
        synchronized (this) {
            if (map == null || broken || fruitless >= FRUITLESS && shortest > fruitlessAt - OVERTAKEN || running >= searches || over.getAsBoolean()) {
                return false;
            }
            List<Order> due = due(false);
            if (due.isEmpty() && searches >= WIDE && WIDE > 0 && running == 0) {
                due = due(true);
                wide = true;
            }
            if (due.isEmpty()) {
                return false;
            }
            order = due.get(0);
            threads = wide ? searches : Math.max(1, (searches - running) / due.size());
            running += threads;
            order.runs = true;
            places = order.places;
            calls++;
        }
        long t0 = System.nanoTime();
        int[] now = {places.length - 1};
        try {
            search(order, places, threads, wide, now);
        } catch (RuntimeException e) {
            synchronized (this) {
                note.append(" stopped by ").append(e);
                broken = true;
            }
        } finally {
            synchronized (this) {
                running -= threads;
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

    private void search(Order order, double[][] places, int threads, boolean wide, int[] now) {
        long since = System.nanoTime();
        RouteOrderLane lane = new RouteOrderLane(worlds, goal, map, threads, () -> over.getAsBoolean() || overtaken(order, now)
                || !wide && now[0] == places.length - 1 && System.nanoTime() - since > PATIENCE * 1.0e9);
        lane.wide = wide;
        if (TRACE) {
            lane.note = this::trace;
        }
        lane.found = way -> {
            synchronized (this) {
                now[0] = Math.min(now[0], way.keys.length);
                note.append(String.format(Locale.ROOT, " %d to %d at %.1f%s", places.length - 1, way.keys.length, (System.nanoTime() - began) / 1.0e9, wide ? " wide" : ""));
            }
            found.accept(way.keys, way.yaws);
        };
        lane.better(origin.copy(), places);
    }

    private synchronized void trace(String text) {
        note.append(String.format(Locale.ROOT, "%n%.2f ORDER %s", (System.nanoTime() - began) / 1.0e9, text));
    }

    private int reach() {
        return Math.max(REACH, shortest == Integer.MAX_VALUE ? 0 : (int) (REACH_SHARE * shortest));
    }

    private synchronized boolean overtaken(Order order, int[] now) {
        return shortest <= now[0] - reach() || order.ticks() <= now[0] - Math.max(OVERTAKEN, (int) (OVERTAKEN_SHARE * now[0]));
    }

    synchronized String note() {
        return String.format(Locale.ROOT, "orders asked %d times of %d (landings and ticks%s), %.1f s,%s", calls, orders.size(), sizes(), spent / 1.0e9, note.length() == 0 ? " found nothing" : note);
    }
}
