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
import java.util.concurrent.ForkJoinPool;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntFunction;

final class RouteOrderLane {

    private static final int BATCH = 16;
    private static final double CLOSE = 9.0e-6;

    private final IntFunction<FastWorld> worlds;
    private final RouteGoal goal;
    private final RouteChainMap map;
    private final int threads;
    private final BooleanSupplier stopped;
    Consumer<String> note = text -> { };
    Consumer<PlanSearch.Given> found = route -> { };
    RouteOrder.Config config = new RouteOrder.Config();
    RouteOrder search;
    double[][] known;
    private PlanSearch.Given best;
    private final Set<String> seen = new HashSet<String>();

    RouteOrderLane(IntFunction<FastWorld> worlds, RouteGoal goal, RouteChainMap map, int threads, BooleanSupplier stopped) {
        this.worlds = worlds;
        this.goal = goal;
        this.map = map;
        this.threads = threads;
        this.stopped = stopped;
    }

    PlanSearch.Given within(FastPlayer start, int most) {
        AABB region = PlanArea.closed(goal.region(), start);
        List<double[]> rects = Collections.singletonList(new double[]{region.min.x, region.max.x, region.min.z, region.max.z});
        config.target = most;
        config.threads = threads;
        config.stopped = stopped;
        search = new RouteOrder(map, region, config);
        search.known = known;
        search.search();
        ForkJoinPool crew = new ForkJoinPool(threads);
        try {
            land(crew, start, rects, false);
            if (best == null || best.keys.length > search.shortest()) {
                note.accept("lands without tuning: " + (best == null ? 0 : best.keys.length));
                search.tune();
                land(crew, start, rects, true);
            }
        } finally {
            crew.shutdown();
        }
        return best;
    }

    private void land(ForkJoinPool crew, FastPlayer start, List<double[]> rects, boolean tuned) {
        List<RouteOrderLabel> ends = new ArrayList<RouteOrderLabel>();
        for (RouteOrderLabel end : search.ends) {
            if ((tuned || end.miss < CLOSE) && seen.add(tuned + search.ticks(end) + search.order(end))) {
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
                List<RouteOrderLabel> chain = now.get(i).chain();
                RouteOrderExact exact = new RouteOrderExact(new RouteOrderFlight(search.scene, search.longest), worlds, goal, rects);
                exact.others = search::others;
                ways[i] = exact.land(start, 0, chain.get(0).before, chain, 0, tuned);
                note.accept("exact: " + exact.note() + " of" + search.ticks(now.get(i)));
            });
            for (PlanSearch.Given way : ways) {
                if (way != null && (best == null || way.keys.length < best.keys.length)) {
                    best = way;
                    found.accept(way);
                }
            }
            from = to;
        }
    }
}
