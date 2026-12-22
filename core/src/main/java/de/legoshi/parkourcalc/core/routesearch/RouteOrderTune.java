package de.legoshi.parkourcalc.core.routesearch;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class RouteOrderTune {

    private static final double LOOSE = 100.0;
    private static final int MOVES = 60;

    private final RouteOrderFlight flight;
    private final List<double[]> goal;
    private final double most;
    private final Map<List<Integer>, RouteOrderLabel> known = new HashMap<List<Integer>, RouteOrderLabel>();
    private List<RouteOrderLabel> chain;
    int tried;

    RouteOrderTune(RouteOrderFlight flight, List<double[]> goal, double most) {
        this.flight = flight;
        this.goal = goal;
        this.most = most;
    }

    RouteOrderLabel shortest(RouteOrderLabel end, int spare) {
        chain = end.chain();
        known.clear();
        Integer[] runs = new Integer[chain.size()];
        for (int i = 0; i < runs.length; i++) {
            runs[i] = chain.get(i).run;
        }
        RouteOrderLabel best = settled(runs);
        for (int more = 0; more < spare && best.miss > most; more++) {
            RouteOrderLabel next = null;
            for (int i = 0; i < runs.length; i++) {
                RouteOrderLabel at = moved(runs(best), i, 1);
                next = at != null && (next == null || at.miss < next.miss) ? at : next;
            }
            if (next == null) {
                return best;
            }
            best = settled(runs(next));
        }
        if (best.miss > most) {
            return best;
        }
        while (true) {
            RouteOrderLabel next = null;
            for (int i = 0; i < runs.length; i++) {
                RouteOrderLabel at = moved(runs(best), i, -1);
                next = at != null && (next == null || at.miss < next.miss) ? at : next;
            }
            next = next == null || next.miss <= most ? next : settled(runs(next));
            if (next == null || next.miss > most) {
                return best;
            }
            best = next;
        }
    }

    private RouteOrderLabel settled(Integer[] runs) {
        RouteOrderLabel best = at(runs);
        for (int move = 0; move < MOVES && best.miss > most; move++) {
            RouteOrderLabel next = best;
            for (int i = 0; i < runs.length; i++) {
                for (int j = 0; j < runs.length; j++) {
                    Integer[] fewer = runs(best);
                    fewer[i]--;
                    RouteOrderLabel at = i == j ? null : moved(fewer, j, 1);
                    next = at != null && at.miss < next.miss ? at : next;
                }
            }
            if (next == best) {
                return best;
            }
            best = next;
        }
        return best;
    }

    private RouteOrderLabel moved(Integer[] runs, int i, int by) {
        runs[i] += by;
        for (int k = 0; k < runs.length; k++) {
            RouteOrderLabel from = chain.get(k).before;
            if (runs[k] < 0 || runs[k] > 0 && (from.surface < 0 || from.bounce > 0.0)) {
                return null;
            }
        }
        return at(runs);
    }

    private static Integer[] runs(RouteOrderLabel end) {
        List<RouteOrderLabel> chain = end.chain();
        Integer[] out = new Integer[chain.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = chain.get(i).run;
        }
        return out;
    }

    private RouteOrderLabel at(Integer[] runs) {
        return known.computeIfAbsent(Arrays.asList(runs.clone()), k -> {
            tried++;
            RouteOrderLabel at = chain.get(0).before;
            for (int i = 0; i < runs.length; i++) {
                RouteOrderLabel to = chain.get(i);
                RouteOrderLabel next = new RouteOrderLabel(at, to.surface, at.tick + runs[i] + to.tick - to.leaves(), runs[i], to.leg, to.cells, to.bounce, to.ends).bumping(to.bumps);
                next.node = to.node;
                next.left = to.left;
                at = next;
            }
            flight.solve(at, Integer.MAX_VALUE, 0.0, 0.0, goal, LOOSE);
            return at;
        });
    }
}
