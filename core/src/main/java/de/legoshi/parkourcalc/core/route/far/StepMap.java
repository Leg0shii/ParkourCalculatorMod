package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.near.PlanLadder;
import de.legoshi.parkourcalc.core.route.near.PlanTimed;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

final class StepMap {

    static final double NEVER = 1.0e8;
    static final double UNKNOWN = 1.0e9;
    static final double STRONGER = 0.05;
    private static final double WIDEST = 70.0;
    private static final double SHARED = 0.7;
    private static final double FAILED = 3.0;
    private static final double FAILED_ALIKE = 0.5;
    private static final double DOUBLES = 1.5;
    private static final double DEAREST = 10000.0;
    private static final int COUNTED = 8;
    private static final int ENOUGH = 3;
    private static final int HORIZON = 200;
    private static final int ASIDE = 5;
    private static final double WIDER = 0.5;
    private static final int SURE_AFTER = 3;
    private static final int GONE = 1 << 20;
    private static final double QUIET = 10.0;
    private static final double TOO_LATE = 30.0;
    private static final double WAITS_LONG = 8.0;
    private static final long LADDERS = 500_000L;

    static final class Step {
        final RouteChainMap.Node from;
        final RouteChainMap.Node to;
        final int ticks;
        final boolean swims;
        final boolean beside;
        final double bounce;
        final List<RouteChainMap.Hop> springs;
        private final Alike alike;
        private double cost;
        private boolean asked;
        private final int[] missed = new int[StepSearch.MOST_LEVELS];
        private int failures;
        private long spent;
        private int starts;
        private int least;
        private double beyond;
        private double weak = -UNKNOWN;

        private Step(RouteChainMap.Node from, RouteChainMap.Node to, Way way, Alike alike, boolean beside) {
            this.beside = beside;
            this.from = from;
            this.to = to;
            this.ticks = Math.max(1, (int) way.ticks);
            this.swims = way.swims;
            this.bounce = to.bounce > 0.0 ? strongest(from, to, swims) : 0.0;
            this.springs = way.springs;
            this.alike = alike;
            this.cost = this.ticks;
        }

        private static double strongest(RouteChainMap.Node from, RouteChainMap.Node to, boolean swims) {
            double out = 0.0;
            for (RouteChainMap.Hop hop : to.back) {
                if (hop.from == from || alongside(hop.from, from)) {
                    out = Math.max(out, swims ? Math.max(hop.wet, hop.bounce) : hop.bounce);
                }
            }
            return Math.min(out, to.bounce);
        }

        boolean carried(double speed) {
            for (RouteChainMap.Hop hop : springs) {
                if (!RouteChainMap.carries(speed, hop)) {
                    return false;
                }
            }
            return true;
        }

        void spends(long nanos) {
            if (!asked || cost >= NEVER) {
                spent += nanos;
                alike.spent += nanos;
            }
        }

        private double price() {
            double seconds = Math.max(spent, FAILED_ALIKE * alike.spent) / 1.0e9;
            return FAILED * Math.min(COUNTED, Math.max(failures, FAILED_ALIKE * alike.failures)) + Math.min(DEAREST, FAILED * (Math.pow(2.0, seconds / DOUBLES) - 1.0));
        }

        double cost(double speed) {
            return from.bounce > 0.0 && failures > 0 && speed > weak + STRONGER ? ticks : cost();
        }

        double cost() {
            return beside ? plain() + ASIDE : plain();
        }

        private double plain() {
            if (asked && cost < NEVER) {
                return cost;
            }
            double sure = Math.max(ticks, least);
            if (!alike.known) {
                return sure + price();
            }
            if (alike.more < NEVER) {
                return Math.max(sure, ticks + SHARED * alike.more) + price();
            }
            return Math.max(sure, ticks + SHARED * alike.least) + price();
        }

        int atLeast() {
            return starts < SURE_AFTER ? ticks : (int) Math.max(ticks, Math.min(least, cost));
        }

        void lands(double took) {
            double real = Math.max(1.0, took);
            cost = asked && cost < real ? cost : real;
            asked = true;
            alike.known = true;
            alike.more = Math.min(alike.more, real - ticks);
        }

        int deeper(int level) {
            int out = level;
            while ((!asked || cost >= NEVER) && out + 1 < missed.length && missed[out] >= ENOUGH) {
                out++;
            }
            return out;
        }

        void misses(int possible, int level, double speed) {
            weak = Math.max(weak, speed);
            starts += level == 0 ? 1 : 0;
            missed[StepSearch.QUICK + level]++;
            cost = asked ? cost : UNKNOWN;
            asked = true;
            failures++;
            alike.known = true;
            alike.failures++;
            alike.least = Math.min(alike.least, Math.max(0, possible - ticks));
            if (possible > 0) {
                least = least == 0 ? possible : Math.min(least, possible);
            }
        }
    }

    private static final class Alike {
        private boolean known;
        private int failures;
        private long spent;
        private double more = UNKNOWN;
        private double least = UNKNOWN;
    }

    private static final class Way {
        private final double ticks;
        private final RouteChainMap.Node at;
        private final boolean swims;
        private final List<RouteChainMap.Hop> springs;

        private Way(RouteChainMap.Node at, double ticks) {
            this.ticks = ticks;
            this.at = at;
            this.swims = false;
            this.springs = Collections.emptyList();
        }

        private Way(Way before, RouteChainMap.Hop hop) {
            this.ticks = before.ticks + hop.ticks;
            this.at = hop.to;
            this.swims = before.swims || hop.swims;
            if (before.at.bounce > 0.0 && !hop.swims) {
                this.springs = new ArrayList<RouteChainMap.Hop>(before.springs);
                this.springs.add(hop);
            } else {
                this.springs = before.springs;
            }
        }
    }

    private final RouteChainMap map;
    private final Map<RouteChainMap.Node, List<Step>> steps = new HashMap<RouteChainMap.Node, List<Step>>();
    private final Map<Long, Alike> alike = new HashMap<Long, Alike>();
    private final List<List<Step>> back = new ArrayList<List<Step>>();
    private final boolean[][] there;
    private final Set<RouteChainMap.Node> wide;
    private double[] left;
    private double[] late;
    private float[][] guessed;
    private float[][] able;
    private Step[] lines;
    private int[] starts;
    private long spreadAt;
    private long spreadTook;

    StepMap(RouteChainMap map, AABB goal) {
        this.map = map;
        this.wide = wide(map, goal);
        this.there = there();
        for (int i = 0; i < map.nodes.size(); i++) {
            back.add(new ArrayList<Step>());
        }
        List<Step> all = new ArrayList<Step>();
        List<Integer> first = new ArrayList<Integer>();
        for (RouteChainMap.Node node : map.nodes) {
            if (near(node) && (node.stands() || node == map.start || node.ladder >= 0)) {
                first.add(all.size());
                all.addAll(from(node));
            }
        }
        first.add(all.size());
        for (Step step : all) {
            back.get(step.to.id).add(step);
        }
        if (there != null) {
            lines = all.toArray(new Step[0]);
            starts = first.stream().mapToInt(Integer::intValue).toArray();
        }
        spread();
    }

    private static boolean alongside(RouteChainMap.Node a, RouteChainMap.Node b) {
        return a.stands() && b.stands() && a.part == b.part && a.surface == b.surface;
    }

    private static Set<RouteChainMap.Node> wide(RouteChainMap map, AABB goal) {
        Set<RouteChainMap.Node> out = new HashSet<RouteChainMap.Node>();
        for (RouteChainMap.Node aim : map.aims) {
            AABB pad = StepGoals.over(map.map, aim).region();
            if (aim.stands() && aim != map.start && (goal.min.x - pad.min.x > WIDER || pad.max.x - goal.max.x > WIDER || goal.min.z - pad.min.z > WIDER || pad.max.z - goal.max.z > WIDER)) {
                out.add(aim);
            }
        }
        return out;
    }

    static boolean near(RouteChainMap.Node node) {
        return node.left < Double.POSITIVE_INFINITY;
    }

    double left(RouteChainMap.Node node) {
        return left[node.id];
    }

    double ends(RouteChainMap.Node node, double tick) {
        int at = (int) Math.round(tick);
        double plain = tick + left[node.id];
        if (guessed != null && at >= guessed.length) {
            return late[node.id] < NEVER ? tick + late[node.id] : plain + TOO_LATE;
        }
        return guessed == null ? plain : guessed[at][node.id] < NEVER ? Math.max(plain, guessed[at][node.id]) : plain + TOO_LATE;
    }

    double ends(Step step, double tick) {
        return springs(step.to) ? Math.max(tick + step.beyond, ends(step.to, tick)) : ends(step.to, tick);
    }

    private boolean springs(RouteChainMap.Node node) {
        return node.bounce > 0.0 && !map.aims.contains(node);
    }

    boolean leads(RouteChainMap.Node node, double tick) {
        int at = (int) Math.round(tick);
        return able == null ? left[node.id] < NEVER : at >= able.length ? late[node.id] < NEVER : able[at][node.id] < NEVER;
    }

    int latest(RouteChainMap.Node node, int soonest) {
        for (int at = Math.max(1, soonest); able != null && at + 1 < able.length && able[at][node.id] < NEVER; at++) {
            if (able[at + 1][node.id] > able[at][node.id] + WAITS_LONG) {
                return at;
            }
        }
        return latest(node);
    }

    int latest(RouteChainMap.Node node) {
        if (able == null || able[able.length - 1][node.id] < NEVER) {
            return Integer.MAX_VALUE;
        }
        int at = able.length - 1;
        while (at >= 0 && able[at][node.id] >= NEVER) {
            at--;
        }
        return at;
    }

    List<Step> from(RouteChainMap.Node node) {
        List<Step> known = steps.get(node);
        if (known == null) {
            known = grow(node);
            steps.put(node, known);
        }
        return known;
    }

    Step into(RouteChainMap.Node from, RouteChainMap.Node to, boolean goesOn) {
        Step out = null;
        for (Step step : from(from)) {
            if (step.to == to && (out == null || step.beside == goesOn)) {
                out = step;
            }
        }
        if (out != null) {
            return out;
        }
        return back.get(to.id).isEmpty() ? null : back.get(to.id).get(0);
    }

    private List<Step> grow(RouteChainMap.Node from) {
        List<Step> out = new ArrayList<Step>();
        if (wide.contains(from)) {
            out.add(new Step(from, from, new Way(from, ASIDE), new Alike(), false));
        }
        Map<RouteChainMap.Node, Double> known = new HashMap<RouteChainMap.Node, Double>();
        PriorityQueue<Way> open = new PriorityQueue<Way>((a, b) -> Double.compare(a.ticks, b.ticks));
        Set<List<Integer>> rungs = new HashSet<List<Integer>>();
        rungs.add(rung(from));
        open.add(new Way(from, 0.0));
        known.put(from, 0.0);
        while (!open.isEmpty()) {
            Way way = open.poll();
            RouteChainMap.Node at = way.at;
            if (way.ticks > known.get(at)) {
                continue;
            }
            boolean same = at == from || alongside(at, from);
            boolean rung = !at.stands() && at.ladder >= 0 && !map.map.ladders[at.ladder].wet();
            if (at != from && (at.stands() ? !same || map.aims.contains(at) : rung && rungs.add(rung(at)))) {
                out.add(new Step(from, at, way, alike.computeIfAbsent(pair(from, at), k -> new Alike()), false));
                if (wide.contains(at)) {
                    out.add(new Step(from, at, way, new Alike(), true));
                }
            }
            if (at.stands() && !same) {
                continue;
            }
            for (RouteChainMap.Hop hop : at.hops.values()) {
                Way next = new Way(way, hop);
                if (next.ticks <= WIDEST && hop.to != map.start && next.ticks < known.getOrDefault(hop.to, Double.MAX_VALUE)) {
                    known.put(hop.to, next.ticks);
                    open.add(next);
                }
            }
        }
        return out;
    }

    private List<Integer> rung(RouteChainMap.Node node) {
        if (node.stands() || node.ladder < 0) {
            return Collections.emptyList();
        }
        PlanLadder ladder = map.map.ladders[node.ladder];
        return Arrays.asList(ladder.x, (int) Math.floor(node.height), ladder.z);
    }

    static long place(RouteChainMap.Node node) {
        return node.stands() ? node.surface : LADDERS + Math.max(0, node.ladder);
    }

    private static long pair(RouteChainMap.Node from, RouteChainMap.Node to) {
        return place(from) << 40 | (long) (from.part & 0xFFFFF) << 20 | place(to);
    }

    void respread() {
        long now = System.nanoTime();
        if (now - spreadAt < QUIET * spreadTook) {
            return;
        }
        spread();
        spreadAt = System.nanoTime();
        spreadTook = spreadAt - now;
    }

    private void spread() {
        left = spread(null);
        if (there != null) {
            late = spread(there[there.length - 1]);
            guessed = timely(false);
            able = timely(true);
        }
    }

    private double[] spread(boolean[] still) {
        for (List<Step> all : back) {
            for (Step step : all) {
                step.beyond = still == null ? UNKNOWN : step.beyond;
            }
        }
        double[] out = new double[map.nodes.size()];
        Arrays.fill(out, UNKNOWN);
        PriorityQueue<double[]> open = new PriorityQueue<double[]>((a, b) -> Double.compare(a[0], b[0]));
        for (RouteChainMap.Node aim : map.aims) {
            if (still == null || still[aim.id]) {
                nearer(out, open, aim, 0.0);
            }
        }
        while (!open.isEmpty()) {
            double[] next = open.poll();
            RouteChainMap.Node at = map.nodes.get((int) next[1]);
            if (next[0] > out[at.id] || springs(at)) {
                continue;
            }
            for (Step step : back.get(at.id)) {
                if (still != null && !still[step.from.id]) {
                    continue;
                }
                nearer(out, open, step.from, next[0] + step.cost(step.from.bounce));
                if (springs(step.from)) {
                    for (Step into : back.get(step.from.id)) {
                        if (step.carried(into.bounce) && (still == null || still[into.from.id])) {
                            double ticks = next[0] + step.cost(into.bounce);
                            into.beyond = Math.min(into.beyond, ticks);
                            nearer(out, open, into.from, ticks + into.cost());
                        }
                    }
                }
            }
        }
        return out;
    }

    private static void nearer(double[] left, PriorityQueue<double[]> open, RouteChainMap.Node node, double ticks) {
        if (ticks < left[node.id]) {
            left[node.id] = ticks;
            open.add(new double[]{ticks, node.id});
        }
    }

    private float[][] timely(boolean surely) {
        int last = there.length - 1;
        int[] took = new int[lines.length];
        for (int i = 0; i < took.length; i++) {
            double ticks = surely ? lines[i].atLeast() : lines[i].cost();
            took[i] = ticks >= NEVER ? GONE : Math.max(1, (int) Math.round(ticks));
        }
        float[][] out = new float[last + 1][];
        for (int tick = last; tick >= 0; tick--) {
            float[] now = new float[map.nodes.size()];
            Arrays.fill(now, (float) UNKNOWN);
            for (RouteChainMap.Node aim : map.aims) {
                if (tick == 0 || there[tick - 1][aim.id]) {
                    now[aim.id] = tick;
                }
            }
            for (int k = 0; k + 1 < starts.length; k++) {
                if (starts[k] < starts[k + 1]) {
                    int id = lines[starts[k]].from.id;
                    if (tick == 0 || there[tick - 1][id]) {
                        now[id] = Math.min(now[id], ends(out, took, tick, k, id));
                    }
                }
            }
            out[tick] = now;
        }
        return out;
    }

    private float ends(float[][] later, int[] took, int tick, int line, int id) {
        int last = there.length - 1;
        if (tick == last) {
            return (float) (tick + late[id]);
        }
        float out = there[tick][id] ? later[tick + 1][id] : (float) UNKNOWN;
        for (int i = starts[line]; i < starts[line + 1]; i++) {
            int at = tick + took[i];
            int to = lines[i].to.id;
            if (at < last) {
                out = Math.min(out, later[at][to]);
            } else if (there[last][to]) {
                out = Math.min(out, (float) (at + late[to]));
            }
        }
        return out;
    }

    private boolean[][] there() {
        PlanTimed timed = map.map.timed;
        if (timed == null) {
            return null;
        }
        int last = Math.min(HORIZON, timed.settled() + 1);
        boolean[][] out = new boolean[last + 1][map.nodes.size()];
        boolean any = false;
        for (int tick = 0; tick <= last; tick++) {
            for (RouteChainMap.Node node : map.nodes) {
                boolean still = !node.stands() || tick > 0 && timed.version(tick) == timed.version(tick - 1);
                out[tick][node.id] = still ? tick == 0 || out[tick - 1][node.id] : map.map.presentIn(node.surface, timed.version(tick));
                any |= out[tick][node.id] != out[0][node.id] && near(node);
            }
        }
        return any ? out : null;
    }
}
