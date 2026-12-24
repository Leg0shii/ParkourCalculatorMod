package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.Far;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.near.WindowRows;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class RouteChainLate {

    static final class Step {
        final Object place;
        int tick;
        int lasts;
        RouteChain.Stop then;
        private final RouteChain.Stop at;
        private double rest;
        private double spans;

        private Step(Object place, RouteChain.Stop at) {
            this.place = place;
            this.at = at;
            this.tick = at.tick;
            this.rest = at.tick;
        }
    }

    private static final double MOST_LATE = 0.15;
    private static final double UNSEEN = 1.25;
    private static final int UNSEEN_TICKS = 2;
    private static final double AGAIN = 0.5;
    private static final double RUN = 0.28;
    private static final double CLIMB = 0.1176;
    private static final double SOONER = 0.5;

    private final Map<Object, Step> steps = new HashMap<Object, Step>();
    private RouteChainMap.Node door;
    private int ticks;

    boolean on() {
        return door != null;
    }

    boolean late(RouteChain.Stop stop, double by, List<RouteChain.Stop> stops) {
        boolean further = door == null || stop.node.left < door.left || stop.node == door && stop.tick < ticks;
        if (!further || stop.tick - by > MOST_LATE * stop.tick) {
            return false;
        }
        door = stop.node;
        ticks = stop.tick;
        steps.clear();
        List<RouteChain.Stop> way = way(stop, stops);
        Step before = null;
        int began = 0;
        for (RouteChain.Stop at : way) {
            Object place = place(at.node);
            if (before != null && before.place.equals(place)) {
                continue;
            }
            Step step = new Step(place, at);
            if (before != null) {
                before.then = at;
                before.rest = rest(before.at, at);
                RouteChain.Stop other = at.before.before == null ? walked(at, stops) : null;
                before.lasts = Math.max(1, (other == null ? at.tick : other.tick) - began);
                before.spans = before.lasts - before.rest + before.at.tick;
            }
            steps.put(place, step);
            before = step;
            began = at.tick;
        }
        return true;
    }

    private static List<RouteChain.Stop> way(RouteChain.Stop end, List<RouteChain.Stop> stops) {
        List<RouteChain.Stop> way = new ArrayList<RouteChain.Stop>();
        Set<RouteChainMap.Node> known = new HashSet<RouteChainMap.Node>();
        RouteChain.Stop at = end;
        while (at != null) {
            way.add(0, at);
            if (at.before != null && at.before.before == null) {
                RouteChain.Stop other = known.add(at.node) ? walked(at, stops) : null;
                at = other == null ? at.before : other.before;
            } else {
                at = at.before;
            }
        }
        return way;
    }

    private static RouteChain.Stop walked(RouteChain.Stop mended, List<RouteChain.Stop> stops) {
        RouteChain.Stop best = null;
        for (RouteChain.Stop stop : stops) {
            boolean walks = stop.node == mended.node && stop.before != null && stop.before.before != null;
            best = walks && (best == null || stop.tick < best.tick) ? stop : best;
        }
        return best;
    }

    String told() {
        StringBuilder out = new StringBuilder();
        List<Step> all = new ArrayList<Step>(steps.values());
        all.sort((a, b) -> Integer.compare(a.tick, b.tick));
        for (Step step : all) {
            out.append(step.tick).append(step.then == null ? "" : "+" + step.lasts + " ");
        }
        return out.toString();
    }

    void intime(RouteChain.Stop stop) {
        if (door != null && stop.node.left <= door.left) {
            door = null;
            steps.clear();
        }
    }

    Step sooner(RouteChain.Stop stop) {
        Step step = door == null ? null : steps.get(place(stop.node));
        if (step == null) {
            return null;
        }
        double rest = step.then == null ? stop.tick : rest(stop, step.then);
        if (rest > step.rest - SOONER) {
            return null;
        }
        step.rest = rest;
        step.tick = Math.min(step.tick, stop.tick);
        return step.then == null ? null : step;
    }

    double saves(RouteChain.Stop from, RouteChainMap.Node to, int least, int landed) {
        Step end = steps.get(place(to));
        Step start = steps.get(place(from.node));
        if (end == null || end == start) {
            return Double.NEGATIVE_INFINITY;
        }
        if (landed < Integer.MAX_VALUE) {
            return Math.min(landed - least, end.tick - from.tick - least) * AGAIN;
        }
        double aside = to == end.at.node ? 0.0 : Far.of(to.x - end.at.player.posX, to.z - end.at.player.posZ) / RUN;
        if (start != null && start.then != null && place(start.then.node).equals(end.place)) {
            return end.tick - Math.max(from.tick + least, rest(from, start.then) + start.spans) - aside;
        }
        return end.tick - from.tick - Math.max(least, UNSEEN * least + UNSEEN_TICKS) - aside;
    }

    private static double rest(RouteChain.Stop stop, RouteChain.Stop then) {
        FastPlayer p = stop.player;
        FastPlayer o = then.player;
        double away = Far.of(o.posX - p.posX - WindowRows.AHEAD * p.motionX, o.posZ - p.posZ - WindowRows.AHEAD * p.motionZ) / RUN;
        return stop.tick + away + (stop.node.stands() ? 0.0 : Math.max(0.0, o.posY - p.posY) / CLIMB);
    }

    private static Object place(RouteChainMap.Node node) {
        return node.stands() && node.bounce == 0.0 ? (Object) node.part : node;
    }
}
