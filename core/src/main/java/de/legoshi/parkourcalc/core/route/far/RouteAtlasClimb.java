package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.route.model.Far;
import de.legoshi.parkourcalc.core.route.near.PlanLadder;
import de.legoshi.parkourcalc.core.route.near.PlanReach;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;

final class RouteAtlasClimb {

    private static final double LEAN = 1.5;
    private static final int ARRIVALS = 4;
    private static final int LATER = 14;
    private static final int MOST = 40;
    private static final int ALIKE = 2;
    private static final double HARD = 6.0;
    private static final double BESIDE = 4.0;
    private static final double MISSED = 1.0;
    private static final double HANGS = 4.0;
    private static final double AHEAD = 1.0;
    private static final double GOT = 3.0;
    private static final double HARD_FROM = 0.5 * 0.5;
    private static final double LANDS = 1.0e-6;
    private static final int HOPS = 5;
    private static final int HOP_TICKS = 40;
    private static final int CLIMBS_ON = 16;
    private static final int EXTRA = 4;
    private static final int SELF = 16;
    private static final int[] RUNS = {0, 3, 7, 12};
    private static final int[] STANDS = {0};
    private static final int[] NONE = {};

    private static final class Ask {
        final RouteOrderLabel at;
        final RouteOrder.Step step;
        final boolean ends;
        final double late;
        final RouteOrderLabel hard;
        final Set<List<Object>> seen = new HashSet<List<Object>>();
        final List<RouteOrderLabel> all = new ArrayList<RouteOrderLabel>();
        final int[] runs;
        int run;
        int flies;
        int tried;
        int got;
        double rank;

        private Ask(RouteOrderLabel at, RouteOrder.Step step, boolean ends, double late, RouteOrderLabel hard) {
            this.at = at;
            this.step = step;
            this.ends = ends;
            this.late = late;
            this.hard = hard;
            this.runs = hard != null ? NONE : at.surface < 0 || at.bounce > 0.0 ? STANDS : RUNS;
            this.flies = step.ticks;
        }
    }

    private RouteChainMap.Node first;
    private final RouteOrder order;
    final RouteChainMap chain;
    private final RouteOrderFlight flight;
    private final Set<RouteChainMap.Node> aims;
    private final List<RouteChainMap.Node> nodes;
    private final PriorityQueue<Ask> open = new PriorityQueue<Ask>(Comparator.comparingDouble((Ask ask) -> ask.rank));
    private final Map<Integer, List<RouteOrderLabel>> stood = new HashMap<Integer, List<RouteOrderLabel>>();
    BooleanSupplier stopped = () -> false;
    Predicate<RouteOrderLabel> ends = label -> true;
    int asked;
    int solves;
    int landed;
    int follow;
    int freely;
    int listed;
    long listing;
    long solving;
    long pricing;

    @SuppressWarnings("unchecked")
    RouteAtlasClimb(RouteOrder order, RouteChainMap chain) {
        this.order = order;
        this.chain = chain;
        this.flight = new RouteOrderFlight(order.scene, order.longest);
        flight.shuns = true;
        flight.wishes = 0.05;
        this.aims = new HashSet<RouteChainMap.Node>(chain.aims);
        this.nodes = new ArrayList<RouteChainMap.Node>(chain.nodes);
        int size = 0;
        for (RouteChainMap.Node node : nodes) {
            size = Math.max(size, node.id + 1);
        }
        this.steps = new List[size];
        this.costs = new double[size][];
        this.known = new boolean[size][];
        this.fails = new int[size][];
        this.lefts = new double[size];
        for (RouteChainMap.Node node : nodes) {
            List<RouteOrder.Step> steps = order.steps(node);
            this.steps[node.id] = steps;
            costs[node.id] = new double[steps.size()];
            known[node.id] = new boolean[steps.size()];
            fails[node.id] = new int[steps.size()];
            for (int i = 0; i < steps.size(); i++) {
                RouteChainMap.Hop hop = steps.get(i).ladder >= 0 ? null : node.hops.get(steps.get(i).to);
                costs[node.id][i] = steps.get(i).ticks + (hop != null && hop.refused ? REFUSED : 0.0);
            }
        }
        this.nodes.sort(Comparator.comparingDouble((RouteChainMap.Node node) -> node.left));
    }

    private static final double REFUSED = 15.0;

    boolean dry() {
        return open.isEmpty();
    }

    void joins(RouteOrderLabel to) {
        stood.computeIfAbsent(to.node.id, k -> new ArrayList<RouteOrderLabel>()).add(to);
        opens(to, 0);
    }

    void begins() {
        RouteOrderLabel start = order.start();
        start.node = start.surface >= 0 ? chain.on(start.surface, start.x[0], start.z[0]) : chain.start;
        start.node = start.node == null ? chain.start : start.node;
        start.left = start.node.left;
        first = start.node;
        opens(start, 0);
    }

    RouteOrderLabel goes() {
        while (!open.isEmpty() && !stopped.getAsBoolean()) {
            RunGroup.check();
            boolean fore = ++turn % FORE == 0;
            Ask ask = fore ? foremost() : open.poll();
            double rank = rank(ask);
            if (!fore && rank > ask.rank + 0.5 && !open.isEmpty() && rank > open.peek().rank) {
                ask.rank = rank;
                open.add(ask);
                continue;
            }
            asked++;
            RouteOrderLabel to = null;
            if (ask.hard == null && ask.step.ladder >= 0 && ask.at.surface >= 0 && ask.run < ask.runs.length) {
                climbs(ask);
            } else {
                to = ask.hard != null ? ask.hard : next(ask);
                if (to != null) {
                    tries(ask, to);
                } else {
                    learns(ask, null, false);
                }
            }
            if (end != null) {
                return end;
            }
        }
        return end;
    }

    RouteOrderLabel end;
    private static final int MOST_EARLIER = 3;
    private int turn;
    private static final int FORE = 2;
    private static final double FORE_TRIED = 3.0;
    private static final double FORE_GOT = 6.0;
    private static final double FORE_TICK = 0.2;

    private void tries(Ask ask, RouteOrderLabel to) {
        ask.tried++;
        double was = Double.POSITIVE_INFINITY;
        int low = to.run - 1;
        RouteOrderLabel best = null;
        RouteOrderLabel first = to;
        double least = Double.POSITIVE_INFINITY;
        end = null;
        for (int more = 0; more < LATERS && to != null; more++) {
            boolean lands = lands(ask, to);
            if (lands) {
                best = to;
                if (to.run <= low + 1) {
                    break;
                }
                to = later(to, (low + 1 + to.run) / 2 - to.run);
                continue;
            }
            low = to.run;
            double miss = Math.sqrt(to.miss);
            least = Math.min(least, miss);
            if (best != null) {
                to = best.run > low + 1 ? later(to, (low + 1 + best.run) / 2 - to.run) : null;
                continue;
            }
            if (ask.at.surface < 0 || ask.at.bounce > 0.0 || miss > 0.92 * was || miss > FAR) {
                if (ask.hard == null && to.miss < HARD_FROM) {
                    Ask hard = new Ask(ask.at, ask.step, ask.ends, ask.late + HARD, to);
                    hard.rank = rank(hard);
                    open.add(hard);
                }
                learns(ask, to, false);
                break;
            }
            learns(ask, to, false);
            was = miss;
            to = later(to, Math.max(1, Math.min(4, (int) Math.round(miss / RUNS_EACH))));
        }
        for (int run = first.run - 1; best == null && ask.at.surface >= 0 && ask.at.bounce <= 0.0 && least < FAR && run >= Math.max(0, first.run - MOST_EARLIER); run--) {
            RouteOrderLabel sooner = later(first, run - first.run);
            boolean lands = lands(ask, sooner);
            if (lands) {
                best = sooner;
            } else if (Math.sqrt(sooner.miss) > least) {
                break;
            }
            least = Math.min(least, Math.sqrt(sooner.miss));
        }
        ends(ask, best);
    }

    private void climbs(Ask ask) {
        List<RouteOrderLabel> plain = new ArrayList<RouteOrderLabel>();
        while (plain.isEmpty() && ask.run < ask.runs.length) {
            lists(ask, ask.runs[ask.run++]);
            Map<Integer, RouteOrderLabel> touches = new TreeMap<Integer, RouteOrderLabel>();
            for (RouteOrderLabel to : ask.all) {
                if (to.leg.climb.enter == to.leg.climb.touch && !shut(ask, to)) {
                    touches.merge(to.leg.climb.touch, to, (a, b) -> b.tick < a.tick ? b : a);
                }
            }
            plain.addAll(touches.values());
        }
        ask.all.removeAll(plain);
        int low = -1;
        int high = plain.size();
        RouteOrderLabel best = null;
        RouteOrderLabel near = null;
        List<RouteOrderLabel> misses = new ArrayList<RouteOrderLabel>();
        for (int i = 2 * plain.size() / 3; high - low > 1; i = (low + high) / 2) {
            RouteOrderLabel to = plain.get(i);
            ask.tried++;
            boolean lands = lands(ask, to);
            if (lands) {
                best = to;
                high = i;
            } else {
                near = near == null || to.miss < near.miss ? to : near;
                misses.add(to);
                learns(ask, to, false);
                low = i;
            }
        }
        misses.sort(Comparator.comparingDouble((RouteOrderLabel to) -> to.miss));
        int asked = 0;
        for (RouteOrderLabel to : misses) {
            if (best != null || asked >= HARDS || Math.sqrt(to.miss) > FAR) {
                break;
            }
            asked++;
            long t0 = System.nanoTime();
            boolean lands = solves(to, ask.step, heads(ask.step.to), true);
            solving += System.nanoTime() - t0;
            if (lands) {
                if (!ask.ends) {
                    to.node = order.tile(to.surface, to.x[to.tick], to.z[to.tick]);
                    to.left = to.node.left;
                }
                best = to;
            }
        }
        if (best == null && catches != null && ask.at.left <= nearest + CATCHES_NEAR) {
            catches.accept(ask.at, ask.step);
        }
        if (best == null && near != null && Math.sqrt(near.miss) < FAR) {
            tries(ask, later(near, Math.max(1, Math.min(4, (int) Math.round(Math.sqrt(near.miss) / RUNS_EACH)))));
            return;
        }
        if (best == null && near == null) {
            learns(ask, null, false);
        }
        ends(ask, best);
    }

    private void ends(Ask ask, RouteOrderLabel best) {
        ask.got += best != null ? 1 : 0;
        if (best != null) {
            learns(ask, best, true);
            landed++;
            if (!ask.ends) {
                stands(best);
            } else if (ends.test(best)) {
                end = best;
            }
        }
        if (ask.hard == null) {
            again(ask);
        }
    }

    private static RouteOrderLabel later(RouteOrderLabel to, int more) {
        RouteOrderLabel out = new RouteOrderLabel(to.before, to.surface, to.tick + more, to.run + more, to.leg, to.cells, to.bounce, to.ends);
        out.node = to.node;
        out.left = to.left;
        return out;
    }

    private static final int HARDS = 1;
    private static final int LATERS = 6;
    private static final double FAR = 3.0;
    private static final double RUNS_EACH = 0.2;

    private void opens(RouteOrderLabel at, int before) {
        Map<List<Object>, RouteOrder.Step> best = new HashMap<List<Object>, RouteOrder.Step>();
        for (RouteOrder.Step step : steps[at.node.id]) {
            if (left(step.to) == Double.POSITIVE_INFINITY || at.bounce > 0.0 && at.node.height + peak(at.bounce) + (step.ladder >= 0 ? GRIPS : 0.0) < step.to.height) {
                continue;
            }
            if (aims.contains(step.to)) {
                again(new Ask(at, step, true, before * BESIDE, null));
            }
            if (left(step.to) > 0.0) {
                best.merge(Arrays.<Object>asList(step.to.surface, step.ladder), step, (a, b) -> cost(at.node, b) + LEAN * left(b.to) < cost(at.node, a) + LEAN * left(a.to) ? b : a);
            }
        }
        for (RouteOrder.Step step : best.values()) {
            double late = at.surface < 0 || at.before == null ? 0.0 : Math.max(-MUCH, Math.min(MUCH, ahead(at, step.to.x, step.to.z) + Far.of(step.to.x - at.node.x, step.to.z - at.node.z) / FLIES));
            again(new Ask(at, step, false, before * BESIDE - AHEAD * late, null));
        }
    }

    private static final double WEAKER = 0.05;
    private static final double GRIPS = 2.0;

    private static double peak(double bounce) {
        double y = 0.0;
        for (double vy = Math.max(bounce, 0.42); vy > 0.0; vy = PlanReach.falling(vy)) {
            y += vy;
        }
        return y;
    }

    private boolean weak(RouteOrderLabel at) {
        return at.node.bounce > 0.0 && at.bounce < at.node.bounce - WEAKER;
    }

    private double rank(Ask ask) {
        if (ask.hard != null) {
            return ask.hard.tick + LEAN * left(ask) + ask.late;
        }
        double soonest = soonest(ask) - ask.at.tick;
        double cost = Math.max(soonest, cost(ask.at.node, ask.step));
        return ask.at.tick + cost + LEAN * left(ask) + ask.late + MISSED * ask.tried + GOT * ask.got;
    }

    private Ask foremost() {
        Ask best = null;
        double least = Double.POSITIVE_INFINITY;
        for (Ask ask : open) {
            double now = ask.step.ticks + (ask.ends ? 0.0 : ask.step.to.left) + ask.late + FORE_TRIED * ask.tried + FORE_GOT * ask.got + FORE_TICK * ask.at.tick;
            if (now < least) {
                least = now;
                best = ask;
            }
        }
        open.remove(best);
        return best;
    }

    private double left(Ask ask) {
        return ask.ends ? 0.0 : left(ask.step.to);
    }

    private double soonest(Ask ask) {
        double soonest = ask.run < ask.runs.length ? ask.at.tick + ask.runs[ask.run] + ask.flies : Double.POSITIVE_INFINITY;
        return ask.all.isEmpty() ? soonest : Math.min(soonest, worth(ask.all.get(0)));
    }

    private static double worth(RouteOrderLabel to) {
        PlanReach.Climb climb = to.leg.climb;
        return climb == null || climb.enter == climb.touch ? to.tick : to.tick + HANGS;
    }

    private void again(Ask ask) {
        if (soonest(ask) < Double.POSITIVE_INFINITY && ask.tried < MOST) {
            ask.rank = rank(ask);
            open.add(ask);
        }
    }

    private final List<RouteOrder.Step>[] steps;
    private final double[][] costs;
    private final boolean[][] known;
    private final int[][] fails;
    private final double[] lefts;
    private boolean stale = true;

    private void learns(Ask ask, RouteOrderLabel to, boolean lands) {
        int node = ask.at.node.id;
        int i = steps[node].indexOf(ask.step);
        double now = costs[node][i];
        int took = to == null ? 0 : to.tick - ask.at.tick;
        if (lands) {
            now = known[node][i] ? Math.min(now, took) : took;
            known[node][i] = true;
        } else if (!known[node][i] && !weak(ask.at)) {
            fails[node][i]++;
            now = to == null ? now + EMPTY : Math.max(now, Math.min(now + 10.0, took + Math.sqrt(to.miss) / RUNS_EACH) + 0.5 * fails[node][i]);
        }
        for (int k = 0; k < costs[node].length; k++) {
            RouteOrder.Step other = steps[node].get(k);
            if (other.to.surface == ask.step.to.surface && other.ladder == ask.step.ladder) {
                double cost = k == i ? now : lands ? Math.max(costs[node][k], other.ticks) : Math.max(costs[node][k], Math.max(other.ticks, now));
                stale |= cost != costs[node][k];
                costs[node][k] = cost;
            }
        }
    }

    private double cost(RouteChainMap.Node at, RouteOrder.Step step) {
        return costs[at.id][steps[at.id].indexOf(step)];
    }

    private double left(RouteChainMap.Node node) {
        if (stale) {
            stale = false;
            lefts();
        }
        return lefts[node.id];
    }

    private void lefts() {
        long t0 = System.nanoTime();
        Arrays.fill(lefts, Double.POSITIVE_INFINITY);
        for (RouteChainMap.Node aim : aims) {
            lefts[aim.id] = 0.0;
        }
        boolean goes = true;
        while (goes) {
            goes = false;
            for (RouteChainMap.Node node : nodes) {
                double best = lefts[node.id];
                List<RouteOrder.Step> steps = this.steps[node.id];
                for (int i = 0; i < steps.size(); i++) {
                    double left = lefts[steps.get(i).to.id] + costs[node.id][i];
                    if (left < best) {
                        best = left;
                        goes = true;
                    }
                }
                lefts[node.id] = best;
            }
        }
        pricing += System.nanoTime() - t0;
    }

    private RouteOrderLabel next(Ask ask) {
        while (ask.run < ask.runs.length && (ask.all.isEmpty() || ask.at.tick + ask.runs[ask.run] + ask.flies <= worth(ask.all.get(0)))) {
            lists(ask, ask.runs[ask.run++]);
        }
        while (!ask.all.isEmpty()) {
            RouteOrderLabel to = ask.all.remove(0);
            if (!shut(ask, to)) {
                return to;
            }
        }
        return null;
    }

    private void lists(Ask ask, int run) {
        long t0 = System.nanoTime();
        RouteOrderLabel at = ask.at;
        RouteOrder.Step step = ask.step;
        boolean self = at.surface == step.to.surface && step.ladder < 0;
        int limit = self ? SELF : step.ladder >= 0 || at.surface < 0 ? step.ticks + CLIMBS_ON : order.arcs(at, step) + EXTRA;
        List<RouteOrderLabel> all = order.flown(at, step, run, limit, ask.ends, true);
        listed += all.size();
        all.sort(Comparator.comparingInt((RouteOrderLabel to) -> to.tick));
        if (step.ladder < 0 && step.to.bounce > 0.0 && !self) {
            double least = chain.least(at.node, step.to);
            if (all.stream().anyMatch(to -> to.bounce >= least)) {
                all.removeIf(to -> to.bounce < least);
            }
        }
        Map<List<Object>, Integer> alike = new HashMap<List<Object>, Integer>();
        for (RouteOrderLabel to : all) {
            PlanReach.Climb climb = to.leg.climb;
            if (!ask.seen.add(climb == null ? Arrays.<Object>asList(to.leg.exit, to.leg.floor, to.leg.roof, to.tick - to.leaves()) : Arrays.<Object>asList(climb.touch, climb.enter, climb.presses, climb.release, to.tick - to.leaves()))) {
                continue;
            }
            List<Object> key = climb == null ? Arrays.<Object>asList(to.leg.exit, to.leg.floor, to.leg.roof) : Arrays.<Object>asList(climb.touch, climb.enter == climb.touch);
            if (alike.merge(key, 1, Integer::sum) <= (climb == null ? 2 : ALIKE)) {
                ask.all.add(to);
            }
        }
        if (!all.isEmpty()) {
            ask.flies = Math.max(1, all.get(0).tick - at.tick - run);
        }
        ask.all.sort(Comparator.comparingDouble(RouteAtlasClimb::worth).thenComparingInt(to -> to.run));
        long took = System.nanoTime() - t0;
        listing += took;
    }

    private boolean lands(Ask ask, RouteOrderLabel to) {
        long t0 = System.nanoTime();
        boolean out = solves(to, ask.step, heads(ask.step.to), ask.hard != null);
        if (out && !ask.ends) {
            to.node = order.tile(to.surface, to.x[to.tick], to.z[to.tick]);
            to.left = to.node.left;
        }
        PlanReach.Climb climb = to.leg.climb;
        if (!out && climb != null && to.miss > SPARES * SPARES) {
            int heavy = flight.heaviest();
            if (heavy >= 0 && heavy <= to.leaves() + climb.touch) {
                shut.add(key(ask, to));
            }
        }
        solving += System.nanoTime() - t0;
        if (!out && ask.hard == null && to.miss < AT_ONCE * AT_ONCE) {
            t0 = System.nanoTime();
            out = solves(to, ask.step, heads(ask.step.to), true);
            if (out && !ask.ends) {
                to.node = order.tile(to.surface, to.x[to.tick], to.z[to.tick]);
                to.left = to.node.left;
            }
            solving += System.nanoTime() - t0;
        }
        return out;
    }

    private List<Object> key(Ask ask, RouteOrderLabel to) {
        PlanLadder ladder = ask.step.ladder < 0 ? null : order.scene.map.ladders[ask.step.ladder];
        return Arrays.<Object>asList(ask.at, ladder == null ? 0 : ladder.x, ladder == null ? 0 : ladder.z, to.leaves(), to.leg.climb.touch);
    }

    private boolean shut(Ask ask, RouteOrderLabel to) {
        return to.leg.climb != null && shut.contains(key(ask, to));
    }

    private final Set<List<Object>> shut = new HashSet<List<Object>>();
    private static final double SPARES = 0.01;

    private double ahead(RouteOrderLabel at, double x, double z) {
        double dx = x - at.x[at.tick];
        double dz = z - at.z[at.tick];
        double far = Far.of(dx, dz);
        double speed = far < 1.0e-9 ? 0.0 : (at.moveX * dx + at.moveZ * dz) / far;
        return (CARRIES * (speed - EASY) - far) / FLIES;
    }

    private double ahead(RouteOrderLabel to) {
        RouteChainMap.Node next = next(to.node);
        return next == null ? 0.0 : ahead(to, next.x, next.z);
    }

    private RouteChainMap.Node next(RouteChainMap.Node node) {
        RouteChainMap.Node at = node;
        for (int i = 0; i < ALONG; i++) {
            RouteChainMap.Node best = null;
            double least = Double.POSITIVE_INFINITY;
            for (RouteOrder.Step step : steps[at.id]) {
                double now = cost(at, step) + left(step.to);
                if (step.to != at && now < least) {
                    least = now;
                    best = step.to;
                }
            }
            if (best == null || best.surface != node.surface) {
                return best == null && at != node ? at : best;
            }
            at = best;
        }
        return at;
    }

    RouteOrderLabel hastens(RouteOrderLabel at, double x, double z) {
        RouteOrder.Step step = null;
        for (RouteOrder.Step one : at.before == null || at.before.node == null || at.leg == null || at.surface < 0 ? Collections.<RouteOrder.Step>emptyList() : steps[at.before.node.id]) {
            step = one.to.surface == at.surface && one.ladder < 0 && at.leg.climb == null ? one : step;
        }
        double far = Far.of(x - at.x[at.tick], z - at.z[at.tick]);
        if (step == null || far < 1.0e-9) {
            return null;
        }
        RouteOrderLabel to = later(at, 0);
        double had = flight.wishes;
        flight.wishes = HASTE;
        try {
            if (!solves(to, step, new double[]{(x - at.x[at.tick]) / far, (z - at.z[at.tick]) / far}, false)) {
                return null;
            }
        } finally {
            flight.wishes = had;
        }
        to.node = order.tile(to.surface, to.x[to.tick], to.z[to.tick]);
        to.left = to.node.left;
        return to;
    }

    private static final double HASTE = 1.0;

    boolean names;

    String onward(RouteChainMap.Node node) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; names && i < 5 && node != null && left(node) < Double.POSITIVE_INFINITY && left(node) > 0.0; i++) {
            node = next(node);
            out.append(node == null ? "" : " > " + chain.name(node));
        }
        return out.toString();
    }

    private double[] heads(RouteChainMap.Node node) {
        RouteChainMap.Node next = left(node) == Double.POSITIVE_INFINITY ? null : next(node);
        double far = next == null ? 0.0 : Far.of(next.x - node.x, next.z - node.z);
        return far < 1.0e-9 ? wish(node) : new double[]{(next.x - node.x) / far, (next.z - node.z) / far};
    }

    private static final int ALONG = 12;
    private static final double CARRIES = 7.0;
    private static final double EASY = 0.2;
    private static final double FLIES = 0.28;
    private static final double MUCH = 8.0;

    private void stands(RouteOrderLabel to) {
        List<RouteOrderLabel> before = stood.computeIfAbsent(to.node.id, k -> new ArrayList<RouteOrderLabel>());
        double ahead = ahead(to);
        int springs = springs(to);
        if (springs > 0 && springs <= SPRINGS && sprung.merge(to.node.id, 1, Integer::sum) <= SPRUNG) {
            opens(to, 0);
            return;
        }
        for (RouteOrderLabel other : before) {
            if (other.bounce >= to.bounce - WEAKER && to.tick - ahead > other.tick - ahead(other) + LATER || other.tick <= to.tick && other.bounce >= to.bounce - WEAKER && (other.differs(to) < 0.05 || ahead(other) >= ahead + 0.2 * (other.tick - to.tick) - 0.3 && other.tick < to.tick)) {
                return;
            }
        }
        if (before.stream().filter(other -> other.bounce >= to.bounce - WEAKER).count() >= ARRIVALS) {
            return;
        }
        int sooner = 0;
        for (RouteOrderLabel other : before) {
            sooner += other.tick <= to.tick ? 1 : 0;
        }
        before.add(to);
        if (further != null && to.left < nearest && to.bounce <= 0.0) {
            nearest = to.left;
            further.accept(to);
        }
        opens(to, sooner);
    }

    private static final int SPRINGS = 2;
    private static final int SPRUNG = 6;
    private static final double EMPTY = 5.0;
    private final Map<Integer, Integer> sprung = new HashMap<Integer, Integer>();

    private static int springs(RouteOrderLabel to) {
        int springs = 0;
        for (RouteOrderLabel at = to; at.before != null && at.surface == at.before.surface && at.leg.climb == null && at.before.bounce <= 0.0; at = at.before) {
            springs++;
        }
        return springs;
    }

    Consumer<RouteOrderLabel> further;
    BiConsumer<RouteOrderLabel, RouteOrder.Step> catches;
    private static final double CATCHES_NEAR = 15.0;
    double nearest = Double.POSITIVE_INFINITY;

    private static final double AT_ONCE = 0.03;
    long sweeping;

    private boolean solves(RouteOrderLabel to, RouteOrder.Step step, double[] wish, boolean hard) {
        RouteOrderLabel at = to.before;
        double[][] known = new double[to.tick + 1][];
        for (int t = 0; at.x != null && t <= at.tick; t++) {
            known[t] = new double[]{at.x[t], at.z[t]};
        }
        flight.follows = known;
        try {
            if (solved(to, step, wish, hard)) {
                return true;
            }
            double first = to.miss;
            flight.follows = null;
            if (solved(to, step, wish, false)) {
                freely++;
                return true;
            }
            to.miss = Math.min(first, to.miss);
            flight.follows = known;
            long t0 = System.nanoTime();
            double[][] led = flight.led(to);
            sweeping += System.nanoTime() - t0;
            if (led == null) {
                return false;
            }
            for (int t = 0; t <= to.tick; t++) {
                known[t] = led[t] == null ? known[t] : led[t];
            }
            double miss = to.miss;
            List<RouteOrderLabel.Turn> turns = to.turns;
            List<RouteOrderLabel.Bump> bumps = to.bumps;
            to.turns = Collections.<RouteOrderLabel.Turn>emptyList();
            to.bumps = Collections.<RouteOrderLabel.Bump>emptyList();
            boolean out = solved(to, step, wish, hard);
            if (out) {
                follow++;
            } else if (to.miss > miss) {
                to.miss = miss;
                to.turns = turns;
                to.bumps = bumps;
            }
            return out;
        } finally {
            flight.follows = null;
        }
    }

    private boolean solved(RouteOrderLabel to, RouteOrder.Step step, double[] wish, boolean hard) {
        solves++;
        to.node = step.to;
        to.left = step.to.left;
        flight.hard = hard;
        int hops = 1;
        for (RouteOrderLabel from = to.before; from.before != null && (hops < HOPS || from.x == null || to.tick - from.tick < HOP_TICKS); from = from.before) {
            hops++;
        }
        if (to.ends) {
            return flight.solve(to, Integer.MAX_VALUE, 0.0, 0.0, order.goalRects(), LANDS);
        }
        return flight.solve(to, hops, wish[0], wish[1], null, LANDS);
    }

    private static double[] wish(RouteChainMap.Node node) {
        RouteChainMap.Hop best = null;
        for (RouteChainMap.Hop hop : node.hops.values()) {
            best = hop.to != node && (best == null || hop.ticks + hop.to.left < best.ticks + best.to.left) ? hop : best;
        }
        if (best == null) {
            return new double[]{0.0, 0.0};
        }
        double dx = best.to.x - node.x;
        double dz = best.to.z - node.z;
        double far = Far.of(dx, dz);
        return far < 1.0e-9 ? new double[]{0.0, 0.0} : new double[]{dx / far, dz / far};
    }

    String text() {
        return String.format(Locale.ROOT, "asked %d landed %d listed %d in %.2f s, solves %d (%d led, %d free) in %.2f s, pricing %.2f s, sweeping %.2f s, left now %.0f, open %d", asked, landed, listed, listing / 1.0e9, solves, follow, freely, solving / 1.0e9, pricing / 1.0e9, sweeping / 1.0e9, left(first), open.size());
    }
}
