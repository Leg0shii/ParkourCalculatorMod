package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

final class RouteOrderLane {

    private static final int BATCH = 16;
    private static final int SPARE = 4;
    private static final double EVERY = Double.parseDouble(System.getProperty("pkc.order.steerEvery", "3"));
    private static final int FEW = 1;

    private final IntFunction<FastWorld> worlds;
    private final RouteGoal goal;
    private final RouteChainMap map;
    private final int threads;
    private final BooleanSupplier stopped;
    Consumer<String> note;
    Consumer<PlanSearch.Given> found = route -> { };
    IntConsumer planned = ticks -> { };
    RouteOrder.Config config = new RouteOrder.Config();
    RouteOrder search;
    double[][] known;
    boolean wide;
    private PlanSearch.Given best;
    private final AtomicReference<RouteOrderLabel> waits = new AtomicReference<RouteOrderLabel>();
    private volatile RuntimeException fault;
    private long steered;
    private int plannedTicks;
    private final Set<String> seen = new HashSet<String>();

    RouteOrderLane(IntFunction<FastWorld> worlds, RouteGoal goal, RouteChainMap map, int threads, BooleanSupplier stopped) {
        this.worlds = worlds;
        this.goal = goal;
        this.map = map;
        this.threads = threads;
        this.stopped = stopped;
    }

    PlanSearch.Given better(FastPlayer start, double[][] real) {
        AABB region = PlanArea.closed(goal.region(), start);
        List<double[]> rects = rects(region);
        config.target = real.length - 1 + SPARE;
        config.stopped = stopped;
        config.threads = threads;
        search = new RouteOrder(map, region, config);
        RouteOrderLabel end = search.trace(real);
        if (end == null || !end.ends) {
            return null;
        }
        search.ends.add(end);
        ForkJoinPool crew = new ForkJoinPool(threads);
        ExecutorService hand = threads < 2 ? null : Executors.newSingleThreadExecutor(work -> {
            Thread thread = new Thread(work, "route-order-hand");
            thread.setDaemon(true);
            return thread;
        });
        try {
            if (wide) {
                land(crew, start, rects, real.length - 1);
            }
            while (end != null && !stopped.getAsBoolean()) {
                int was = end.tick;
                search.solved = label -> {
                    boolean due = due(label);
                    if (hand != null) {
                        waits.set(label);
                        hand.execute(() -> landWaiting(start, rects, was - 1));
                    } else if (due) {
                        land(start, rects, label, was - 1);
                    } else {
                        waits.set(label);
                    }
                };
                search.slower = () -> {
                    if (hand == null) {
                        landWaiting(start, rects, was - 1);
                    }
                };
                search.nearly.clear();
                search.ends.clear();
                search.ends.add(end);
                if (!Boolean.getBoolean("pkc.order.around")) {
                    search.tune();
                }
                if (note != null) {
                    note.accept("TUNED " + was + " to " + search.shortest() + " with " + search.tuned + " solves");
                }
                if (wide && search.shortest() >= was) {
                    search.detours(end);
                    if (note != null) {
                        note.accept("DETOURS of " + was + ": " + search.ends.size() + " shorter, " + search.nearly.size() + " near, " + search.joins + " joined " + search.wholes + " solved, shortest " + search.shortest());
                    }
                    if (search.ends.isEmpty()) {
                        search.tune();
                    }
                }
                quiet(hand);
                land(crew, start, rects, was - 1);
                end = null;
                for (RouteOrderLabel next : search.ends) {
                    end = next.tick < was && (end == null || next.tick < end.tick) ? next : end;
                }
            }
        } finally {
            crew.shutdown();
            if (hand != null) {
                hand.shutdown();
            }
        }
        return best;
    }

    private void landWaiting(FastPlayer start, List<double[]> rects, int most) {
        RouteOrderLabel label = waits.getAndSet(null);
        try {
            if (label != null) {
                land(start, rects, label, most);
            }
        } catch (RuntimeException e) {
            fault = e;
        }
    }

    private void quiet(ExecutorService hand) {
        try {
            if (hand != null) {
                hand.submit(() -> { }).get();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause());
        }
        if (fault != null) {
            throw fault;
        }
    }

    private boolean due(RouteOrderLabel end) {
        synchronized (seen) {
            long now = System.nanoTime();
            boolean due = steered == 0L || now - steered > EVERY * 1.0e9 || plannedTicks - end.tick <= FEW;
            plannedTicks = end.tick;
            planned.accept(end.tick);
            steered = due ? now : steered;
            return due;
        }
    }

    private static List<double[]> rects(AABB region) {
        return Collections.singletonList(new double[]{region.min.x, region.max.x, region.min.z, region.max.z});
    }

    PlanSearch.Given within(FastPlayer start, int most) {
        AABB region = PlanArea.closed(goal.region(), start);
        List<double[]> rects = rects(region);
        config.target = most + SPARE;
        config.spare = SPARE;
        config.threads = threads;
        config.stopped = stopped;
        search = new RouteOrder(map, region, config);
        search.known = known;
        ForkJoinPool crew = new ForkJoinPool(threads);
        try {
            search.reached = () -> {
                land(crew, start, rects, most);
                return best != null;
            };
            search.search();
            land(crew, start, rects, most);
            if (best == null || best.keys.length > search.shortest()) {
                if (note != null) {
                    note.accept("lands without tuning: " + (best == null ? 0 : best.keys.length));
                }
                search.tune();
                land(crew, start, rects, most);
            }
        } finally {
            crew.shutdown();
        }
        return best;
    }

    private RouteOrderExact exact(List<double[]> rects) {
        RouteOrderExact exact = new RouteOrderExact(new RouteOrderFlight(search.scene, search.longest), worlds, goal, rects);
        exact.stopped = stopped;
        return exact;
    }

    private void land(FastPlayer start, List<double[]> rects, RouteOrderLabel end, int most) {
        synchronized (seen) {
            if (end.tick > most || best != null && best.keys.length <= end.tick || !seen.add(search.ticks(end) + search.order(end))) {
                return;
            }
        }
        List<RouteOrderLabel> chain = end.settled().chain();
        RouteOrderExact exact = exact(rects);
        PlanSearch.Given way = exact.land(start, 0, chain.get(0).before, chain);
        if (note != null) {
            note.accept("at once: " + exact.note() + " of" + search.ticks(end) + search.order(end));
        }
        synchronized (seen) {
            if (way != null && way.keys.length <= most && (best == null || way.keys.length < best.keys.length)) {
                best = way;
                found.accept(way);
            }
        }
    }

    private void land(ForkJoinPool crew, FastPlayer start, List<double[]> rects, int most) {
        List<RouteOrderLabel> ends = new ArrayList<RouteOrderLabel>();
        for (RouteOrderLabel end : search.ends) {
            if (seen.add(search.ticks(end) + search.order(end))) {
                ends.add(end);
            }
        }
        ends.sort(Comparator.comparingInt((RouteOrderLabel l) -> l.tick).thenComparingDouble(l -> l.miss));
        for (int from = 0; from < ends.size() && !stopped.getAsBoolean(); ) {
            int tick = ends.get(from).tick;
            if (best != null && best.keys.length <= tick) {
                return;
            }
            int to = from;
            while (to < ends.size() && ends.get(to).tick == tick && to - from < BATCH) {
                to++;
            }
            List<RouteOrderLabel> now = ends.subList(from, to);
            PlanSearch.Given[] ways = new PlanSearch.Given[now.size()];
            RouteOrder.run(crew, now.size(), i -> {
                List<RouteOrderLabel> chain = now.get(i).settled().chain();
                RouteOrderExact exact = exact(rects);
                ways[i] = exact.land(start, 0, chain.get(0).before, chain);
                if (note != null) {
                    note.accept("exact: " + exact.note() + " of" + search.ticks(now.get(i)) + search.order(now.get(i)));
                }
            });
            for (PlanSearch.Given way : ways) {
                if (way != null && way.keys.length <= most && (best == null || way.keys.length < best.keys.length)) {
                    best = way;
                    found.accept(way);
                }
            }
            from = to;
        }
    }
}
