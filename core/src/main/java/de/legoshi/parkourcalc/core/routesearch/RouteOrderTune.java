package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

final class RouteOrderTune {

    private static final double LOOSE = 100.0;
    private static final int MOVES = 12;
    private static final int MOST_TRIED = 1200;
    private static final int NEAR = 1;
    private static final double WORTH = 0.9;

    private final RouteOrderFlight flight;
    private final List<double[]> goal;
    private final double most;
    private final Map<List<Integer>, RouteOrderLabel> known = new HashMap<List<Integer>, RouteOrderLabel>();
    private final List<List<RouteOrderLabel>> ways = new ArrayList<List<RouteOrderLabel>>();
    Function<RouteOrderLabel, List<RouteOrderLabel>> others = label -> Collections.<RouteOrderLabel>emptyList();
    private RouteOrderLabel start;
    private int hops;
    int tried;

    private final class Plan {
        final int[] runs;
        final int[] legs;
        final RouteOrderLabel end;

        private Plan(int[] runs, int[] legs) {
            this.runs = runs;
            this.legs = legs;
            this.end = at(runs, legs);
        }

        private double miss() {
            return end.miss;
        }

        private Plan with(int hop, int leg, int less, int more) {
            int[] now = runs.clone();
            int[] to = legs.clone();
            if (hop >= 0) {
                now[less >= 0 ? less : 0] -= less >= 0 ? time(hop, leg) - time(hop, legs[hop]) : 0;
                to[hop] = leg;
            } else {
                now[less >= 0 ? less : more] -= less >= 0 ? 1 : 0;
                now[more >= 0 ? more : less] += more >= 0 ? 1 : 0;
            }
            for (int k = 0; k < hops; k++) {
                RouteOrderLabel from = ways.get(k).get(0).before;
                if (now[k] < 0 || now[k] > 0 && (from.surface < 0 || from.bounce > 0.0)) {
                    return null;
                }
            }
            return new Plan(now, to);
        }
    }

    RouteOrderTune(RouteOrderFlight flight, List<double[]> goal, double most) {
        this.flight = flight;
        this.goal = goal;
        this.most = most;
    }

    private int time(int hop, int leg) {
        RouteOrderLabel to = ways.get(hop).get(leg);
        return to.tick - to.leaves();
    }

    RouteOrderLabel shortest(RouteOrderLabel end, int spare) {
        boolean hard = flight.hard;
        flight.hard = false;
        try {
            return tuned(end, spare);
        } finally {
            flight.hard = hard;
        }
    }

    private RouteOrderLabel tuned(RouteOrderLabel end, int spare) {
        List<RouteOrderLabel> chain = end.settled().chain();
        start = chain.get(0).before;
        hops = chain.size();
        known.clear();
        ways.clear();
        int[] runs = new int[hops];
        for (int i = 0; i < hops; i++) {
            RouteOrderLabel to = chain.get(i);
            runs[i] = to.run;
            List<RouteOrderLabel> all = new ArrayList<RouteOrderLabel>(Collections.singletonList(to));
            for (RouteOrderLabel way : others.apply(to)) {
                if (Math.abs(way.tick - way.leaves() - to.tick + to.leaves()) <= NEAR) {
                    all.add(way);
                }
            }
            ways.add(all);
        }
        Plan best = settled(new Plan(runs, new int[hops]));
        for (int more = 0; more < spare && best.miss() > most; more++) {
            Plan next = moved(best, false);
            if (next == null) {
                return best.end;
            }
            best = settled(next);
        }
        if (best.miss() > most) {
            return best.end;
        }
        while (tried <= MOST_TRIED) {
            Plan next = moved(best, true);
            next = next == null || next.miss() <= most ? next : settled(next);
            if (next == null || next.miss() > most) {
                return best.end;
            }
            best = next;
        }
        return best.end;
    }

    private Plan moved(Plan best, boolean fewer) {
        Plan next = null;
        for (int i = 0; i < hops; i++) {
            Plan at = fewer ? best.with(-1, 0, i, -1) : best.with(-1, 0, -1, i);
            next = at != null && (next == null || at.miss() < next.miss()) ? at : next;
        }
        return next;
    }

    private Plan settled(Plan from) {
        Plan best = from;
        for (int move = 0; move < MOVES && best.miss() > most; move++) {
            Plan next = best;
            double least = WORTH * best.miss();
            for (int i = 0; i < hops; i++) {
                for (int j = 0; j < hops && tried <= MOST_TRIED; j++) {
                    Plan at = i == j ? null : best.with(-1, 0, i, j);
                    next = at != null && at.miss() < Math.min(least, next.miss()) ? at : next;
                }
            }
            for (int i = 0; i < hops; i++) {
                for (int leg = 0; leg < ways.get(i).size() && tried <= MOST_TRIED; leg++) {
                    boolean same = time(i, leg) == time(i, best.legs[i]);
                    for (int j = 0; j < (same ? 1 : hops) && leg != best.legs[i]; j++) {
                        Plan at = best.with(i, leg, j, -1);
                        next = at != null && at.miss() < Math.min(least, next.miss()) ? at : next;
                    }
                }
            }
            if (next == best) {
                return best;
            }
            best = next;
        }
        return best;
    }

    private RouteOrderLabel at(int[] runs, int[] legs) {
        List<Integer> key = new ArrayList<Integer>();
        Arrays.stream(runs).forEach(key::add);
        Arrays.stream(legs).forEach(key::add);
        RouteOrderLabel made = known.get(key);
        if (made != null) {
            return made;
        }
        tried++;
        RouteOrderLabel at = start;
        for (int i = 0; i < hops; i++) {
            RouteOrderLabel to = ways.get(i).get(legs[i]);
            RouteOrderLabel next = new RouteOrderLabel(at, to.surface, at.tick + runs[i] + time(i, legs[i]), runs[i], to.leg, to.cells, to.bounce, to.ends).like(to);
            next.node = to.node;
            next.left = to.left;
            at = next;
        }
        flight.presses = false;
        flight.solve(at, Integer.MAX_VALUE, 0.0, 0.0, goal, LOOSE);
        flight.presses = true;
        known.put(key, at);
        return at;
    }
}
