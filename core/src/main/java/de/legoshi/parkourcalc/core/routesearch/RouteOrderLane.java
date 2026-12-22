package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntFunction;

final class RouteOrderLane {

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
        PlanSearch.Given best = null;
        Set<String> seen = new HashSet<String>();
        for (RouteOrderLabel end : search.ends) {
            int limit = best == null ? most : best.keys.length - 1;
            if (stopped.getAsBoolean() || end.tick > limit) {
                break;
            }
            if (!seen.add(search.ticks(end) + search.order(end))) {
                continue;
            }
            List<RouteOrderLabel> chain = end.chain();
            RouteOrderExact exact = new RouteOrderExact(new RouteOrderFlight(search.scene, most + 1), worlds, goal, rects);
            for (int spare = 0; spare <= limit - end.tick; spare++) {
                PlanSearch.Given way = exact.land(start, 0, chain.get(0).before, chain, spare);
                note.accept("exact, " + spare + " spare: " + exact.note());
                if (way != null && way.keys.length <= limit) {
                    best = way;
                    found.accept(way);
                    break;
                }
            }
        }
        return best;
    }
}
