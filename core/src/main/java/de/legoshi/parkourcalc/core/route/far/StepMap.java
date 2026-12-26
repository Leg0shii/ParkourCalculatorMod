package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

final class StepMap {

    static final double NEVER = 1.0e8;
    static final double UNKNOWN = 1.0e9;
    static final double STRONGER = 0.05;
    private static final double WIDEST = 70.0;
    private static final double SHARED = 0.7;
    private static final double FAILED = 3.0;
    private static final double SURELY = 0.8;
    private static final double CLOSER = 2.0;
    private static final double FAILED_ALIKE = 0.5;
    private static final double SPENT_ALIKE = 0.15;
    private static final double DOUBLES = 1.5;
    private static final double SHARE = 0.04;
    private static final double DEAREST = 10000.0;
    private static final int COUNTED = 8;
    private static final int ENOUGH = 3;
    private static final int HORIZON = 200;
    private static final int ASIDE = 5;
    private static final double WIDER = 0.5;
    private static final int SURE_AFTER = 3;
    static final int GONE = 1 << 20;
    private static final double QUIET = 10.0;
    private static final double TOO_LATE = 30.0;

    private volatile double doubles = DOUBLES;

    final class Step {
        final StepLand.Node from;
        final StepLand.Node to;
        final int ticks;
        final boolean swims;
        final boolean beside;
        final double bounce;
        final List<StepLand.Hop> springs;
        private final Alike alike;
        private double cost;
        private boolean asked;
        private final int[] missed = new int[StepSearch.MOST_LEVELS];
        private int failures;
        private long spent;
        private int starts;
        private int least;
        private volatile double beyond;
        private double weak = -UNKNOWN;

        private Step(StepLand.Node from, StepLand.Node to, Way way, Alike alike, boolean beside) {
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

        private double strongest(StepLand.Node from, StepLand.Node to, boolean swims) {
            double out = 0.0;
            for (StepLand.Hop hop : to.back) {
                if (hop.from == from || alongside(hop.from, from)) {
                    out = Math.max(out, hop.bounce);
                }
            }
            return Math.min(out, to.bounce);
        }

        boolean carried(double speed) {
            for (StepLand.Hop hop : springs) {
                if (!StepLand.carries(speed, hop)) {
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
            double seconds = Math.max(spent, SPENT_ALIKE * alike.spent) / 1.0e9;
            return FAILED * Math.min(COUNTED, Math.max(failures, FAILED_ALIKE * alike.failures)) + Math.min(DEAREST, FAILED * (Math.pow(2.0, seconds / doubles) - 1.0));
        }

        int failures() {
            return failures;
        }

        double cost(double speed) {
            return from.bounce > 0.0 && failures > 0 && speed > weak + STRONGER ? ticks : cost();
        }

        double cost(double speed, int expected) {
            return Math.max(cost(speed), asked && cost < NEVER ? expected : expected + price());
        }

        double paid() {
            return asked && cost < NEVER ? 0.0 : price();
        }

        int flies(double speed) {
            StepLand.Hop hop = springs.isEmpty() ? null : springs.get(0);
            return hop == null || hop.to.height - hop.from.height < StepFlight.apex(StepLand.JUMP) ? 0 : ticks - hop.ticks + StepLand.flies(speed, hop);
        }

        double cost() {
            return beside ? plain() + ASIDE : plain();
        }

        private double plain() {
            if (asked && cost < NEVER) {
                return cost;
            }
            double sure = ticks + trust(starts) * Math.max(0, least - ticks);
            if (!alike.known) {
                return sure + price();
            }
            if (alike.more < NEVER) {
                return Math.max(sure, ticks + SHARED * alike.more) + price();
            }
            return Math.max(sure, ticks + SHARED * trust(alike.failures) * alike.least) + price();
        }

        private double trust(int seen) {
            return Math.min(1.0, (double) seen / SURE_AFTER);
        }

        int atLeast() {
            return starts < SURE_AFTER ? ticks : (int) Math.max(ticks, Math.min(least, cost));
        }

        void lands(double took) {
            double real = Math.max(ticks, took);
            cost = asked && cost < real ? cost : real;
            asked = true;
            alike.known = true;
            alike.more = Math.min(alike.more, real - ticks);
        }

        private void forgets() {
            asked = false;
            cost = ticks;
            failures = 0;
            spent = 0L;
            starts = 0;
            least = 0;
            weak = -UNKNOWN;
            alike.forgets();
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
            missed[level]++;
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

    void worked(long nanos) {
        doubles = Math.max(DOUBLES, SHARE * nanos / 1.0e9);
    }

    private static final class Alike {
        private boolean known;
        private int failures;
        private long spent;
        private double more = UNKNOWN;
        private double least = UNKNOWN;

        private void forgets() {
            known = false;
            failures = 0;
            spent = 0L;
            more = UNKNOWN;
            least = UNKNOWN;
        }
    }

    private static final class Way {
        private final double ticks;
        private final StepLand.Node at;
        private final boolean swims;
        private final List<StepLand.Hop> springs;
        private final double speed;
        private final boolean over;

        private Way(StepLand.Node at, double ticks) {
            this.ticks = ticks;
            this.at = at;
            this.swims = false;
            this.springs = Collections.emptyList();
            this.speed = 0.0;
            this.over = false;
        }

        private Way(Way before, StepLand.Hop hop, boolean over) {
            this.ticks = before.ticks + hop.ticks;
            this.at = hop.to;
            this.swims = before.swims || hop.swims;
            this.speed = hop.bounce;
            this.over = over;
            if (before.at.bounce > 0.0 && !hop.swims && !over) {
                this.springs = new ArrayList<StepLand.Hop>(before.springs);
                this.springs.add(hop);
            } else {
                this.springs = before.springs;
            }
        }
    }

    private final StepLand map;
    private final Map<StepLand.Node, List<Step>> steps = new HashMap<StepLand.Node, List<Step>>();
    private final Map<Long, Alike> alike = new HashMap<Long, Alike>();
    private final List<List<Step>> back = new ArrayList<List<Step>>();
    private final boolean[][] there;
    private final Set<StepLand.Node> wide;
    private final AtomicBoolean spreading = new AtomicBoolean();
    private volatile double[] left;
    private final double[] plain;
    private volatile double[] late;
    private volatile float[][] guessed;
    private volatile float[][] able;
    private Step[] lines;
    private int[] starts;
    private volatile long spreadAt;
    private volatile long spreadTook;

    StepMap(StepLand map, AABB goal) {
        this.map = map;
        this.wide = wide(map, goal);
        this.there = there();
        for (int i = 0; i < map.nodes.size(); i++) {
            back.add(new ArrayList<Step>());
        }
        List<Step> all = new ArrayList<Step>();
        List<Integer> first = new ArrayList<Integer>();
        for (StepLand.Node node : map.nodes) {
            if (node.near && (!node.swims() || node.boosts())) {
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
        plain = left.clone();
    }

    private static boolean alongside(StepLand.Node a, StepLand.Node b) {
        return a.part == b.part;
    }

    private static Set<StepLand.Node> wide(StepLand map, AABB goal) {
        Set<StepLand.Node> out = new HashSet<StepLand.Node>();
        for (StepLand.Node aim : map.aims) {
            double[] pad = aim.region;
            if (aim.stands() && (goal.min.x - pad[0] > WIDER || pad[1] - goal.max.x > WIDER || goal.min.z - pad[2] > WIDER || pad[3] - goal.max.z > WIDER)) {
                out.add(aim);
            }
        }
        return out;
    }

    double left(StepLand.Node node) {
        return left[node.id];
    }

    double sure(StepLand.Node node) {
        return Math.max(0.0, SURELY * plain[node.id] - CLOSER);
    }

    boolean onward(Step step) {
        return plain[step.to.id] < plain[step.from.id];
    }

    double ends(StepLand.Node node, double tick) {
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

    private boolean springs(StepLand.Node node) {
        return node.bounce > 0.0 && !node.aim;
    }

    boolean leads(StepLand.Node node, double tick) {
        int at = (int) Math.round(tick);
        return able == null ? left[node.id] < NEVER : at >= able.length ? late[node.id] < NEVER : able[at][node.id] < NEVER;
    }

    int opens(Step step, int tick) {
        int least = step.atLeast();
        int at = tick + least;
        while (able != null && at < able.length && able[at][step.to.id] >= NEVER) {
            if (!there[at - least][step.from.id]) {
                return GONE;
            }
            at++;
        }
        return leads(step.to, at) ? at : GONE;
    }

    int latest(StepLand.Node node) {
        if (able == null || able[able.length - 1][node.id] < NEVER) {
            return Integer.MAX_VALUE;
        }
        int at = able.length - 1;
        while (at >= 0 && able[at][node.id] >= NEVER) {
            at--;
        }
        return at;
    }

    List<Step> known(StepLand.Node node) {
        return steps.getOrDefault(node, Collections.<Step>emptyList());
    }

    List<Step> from(StepLand.Node node) {
        List<Step> known = steps.get(node);
        if (known == null) {
            known = grow(node);
            steps.put(node, known);
        }
        return known;
    }

    Step into(StepLand.Node from, StepLand.Node to, boolean goesOn) {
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

    private List<Step> grow(StepLand.Node from) {
        List<Step> out = new ArrayList<Step>();
        if (wide.contains(from)) {
            out.add(new Step(from, from, new Way(from, ASIDE), new Alike(), false));
        }
        Map<StepLand.Node, Double> known = new HashMap<StepLand.Node, Double>();
        PriorityQueue<Way> open = new PriorityQueue<Way>((a, b) -> Double.compare(a.ticks, b.ticks));
        open.add(new Way(from, 0.0));
        known.put(from, 0.0);
        while (!open.isEmpty()) {
            Way way = open.poll();
            StepLand.Node at = way.at;
            if (way.ticks > known.get(at)) {
                continue;
            }
            boolean same = at == from || alongside(at, from);
            if (at != from && (at.stands() ? !same || at.aim : at.hangs() || at.boosts() || at.dips())) {
                out.add(new Step(from, at, way, alike.computeIfAbsent(pair(from, at), k -> new Alike()), false));
                if (wide.contains(at)) {
                    out.add(new Step(from, at, way, new Alike(), true));
                }
            }
            if (at != from && at.dips()) {
                continue;
            }
            boolean over = at.stands() && !same;
            if (over && (way.over || way.swims)) {
                continue;
            }
            for (StepLand.Hop hop : at.hops.values()) {
                Way next = new Way(way, hop, over || way.over);
                if (over && (springs(at) ? hop.swims || !StepLand.carries(way.speed, hop) : !hop.carried)) {
                    continue;
                }
                if (next.ticks <= WIDEST && hop.to != map.start && next.ticks < known.getOrDefault(hop.to, Double.MAX_VALUE)) {
                    known.put(hop.to, next.ticks);
                    open.add(next);
                }
            }
        }
        return out;
    }

    private static long pair(StepLand.Node from, StepLand.Node to) {
        return (long) (from.part & 0xFFFFF) << 24 | to.group & 0xFFFFFF;
    }

    void forgets() {
        back.forEach(all -> all.forEach(Step::forgets));
        spread();
    }

    void respread() {
        long now = System.nanoTime();
        if (now - spreadAt < QUIET * spreadTook || !spreading.compareAndSet(false, true)) {
            return;
        }
        spread();
        spreadAt = System.nanoTime();
        spreadTook = spreadAt - now;
        spreading.set(false);
    }

    private synchronized void spread() {
        left = spread(null);
        if (there != null) {
            late = spread(there[there.length - 1]);
            guessed = timely(false);
            able = timely(true);
        }
    }

    private double[] spread(boolean[] still) {
        double[] out = new double[map.nodes.size()];
        Arrays.fill(out, UNKNOWN);
        Map<Step, Double> after = new HashMap<Step, Double>();
        PriorityQueue<Spread> open = new PriorityQueue<Spread>(Comparator.comparingDouble((Spread one) -> one.ticks));
        for (StepLand.Node aim : map.aims) {
            if (still == null || still[aim.id]) {
                nearer(out, open, aim, 0.0);
            }
        }
        while (!open.isEmpty()) {
            Spread next = open.poll();
            if (next.ticks > (next.step == null ? out[next.at.id] : after.get(next.step))) {
                continue;
            }
            List<Step> all = next.step != null ? Collections.singletonList(next.step) : springs(next.at) ? Collections.<Step>emptyList() : back.get(next.at.id);
            for (Step step : all) {
                if (still != null && !still[step.from.id]) {
                    continue;
                }
                nearer(out, open, step.from, next.ticks + step.cost(step.from.bounce));
                if (springs(step.from)) {
                    for (Step into : back.get(step.from.id)) {
                        double ticks = next.ticks + step.cost(into.bounce);
                        if (step.carried(into.bounce) && (still == null || still[into.from.id]) && ticks < after.getOrDefault(into, UNKNOWN)) {
                            after.put(into, ticks);
                            open.add(new Spread(ticks, null, into));
                        }
                    }
                }
            }
        }
        if (still == null) {
            back.forEach(all -> all.forEach(step -> step.beyond = after.getOrDefault(step, UNKNOWN)));
        }
        return out;
    }

    private static final class Spread {
        private final double ticks;
        private final StepLand.Node at;
        private final Step step;

        private Spread(double ticks, StepLand.Node at, Step step) {
            this.ticks = ticks;
            this.at = at;
            this.step = step;
        }
    }

    private static void nearer(double[] left, PriorityQueue<Spread> open, StepLand.Node node, double ticks) {
        if (ticks < left[node.id]) {
            left[node.id] = ticks;
            open.add(new Spread(ticks, node, null));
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
            for (StepLand.Node aim : map.aims) {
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
        if (map.blocks.settled() == 0) {
            return null;
        }
        int last = Math.min(HORIZON, map.blocks.settled() + 1);
        boolean[][] out = new boolean[last + 1][map.nodes.size()];
        boolean any = false;
        for (int tick = 0; tick <= last; tick++) {
            int version = map.blocks.version(tick);
            for (StepLand.Node node : map.nodes) {
                out[tick][node.id] = node.when == null || node.when.get(version);
                any |= out[tick][node.id] != out[0][node.id] && node.near;
            }
        }
        return any ? out : null;
    }
}
