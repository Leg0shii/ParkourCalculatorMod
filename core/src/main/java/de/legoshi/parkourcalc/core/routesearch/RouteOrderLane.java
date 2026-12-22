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
    private static final int SPARE = 4;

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
        try {
            land(crew, start, rects, real.length - 1, false);
            while (end != null && !stopped.getAsBoolean()) {
                int was = end.tick;
                search.detours(end);
                note.accept("DETOURS of " + was + ": " + search.ends.size() + " shorter, " + search.nearly.size() + " near, " + search.joins + " joined, shortest " + search.shortest());
                if (search.ends.isEmpty()) {
                    search.tune();
                }
                land(crew, start, rects, was - 1, false);
                end = null;
                for (RouteOrderLabel next : search.ends) {
                    end = next.tick < was && (end == null || next.tick < end.tick) ? next : end;
                }
            }
        } finally {
            crew.shutdown();
        }
        return best;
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
                land(crew, start, rects, most, false);
                return best != null;
            };
            search.search();
            land(crew, start, rects, most, false);
            if (best == null || best.keys.length > search.shortest()) {
                note.accept("lands without tuning: " + (best == null ? 0 : best.keys.length));
                search.tune();
                land(crew, start, rects, most, true);
            }
        } finally {
            crew.shutdown();
        }
        return best;
    }

    private void land(ForkJoinPool crew, FastPlayer start, List<double[]> rects, int most, boolean tuned) {
        List<RouteOrderLabel> ends = new ArrayList<RouteOrderLabel>();
        for (RouteOrderLabel end : search.ends) {
            if (seen.add(tuned + search.ticks(end) + search.order(end))) {
                ends.add(end);
            }
        }
        ends.sort(Comparator.comparingInt((RouteOrderLabel l) -> l.tick).thenComparingDouble(l -> l.miss));
        for (int from = 0; from < ends.size() && !stopped.getAsBoolean(); ) {
            int tick = ends.get(from).tick;
            if (!tuned && best != null && best.keys.length <= tick) {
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
                RouteOrderExact exact = new RouteOrderExact(new RouteOrderFlight(search.scene, search.longest), worlds, goal, rects);
                exact.others = search::others;
                ways[i] = exact.land(start, 0, chain.get(0).before, chain, 0, tuned);
                note.accept("exact: " + exact.note() + " of" + search.ticks(now.get(i)) + search.order(now.get(i)));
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
