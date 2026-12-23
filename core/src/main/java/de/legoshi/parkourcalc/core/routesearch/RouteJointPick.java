package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

final class RouteJointPick {

    private static final int MOST_LOOKS = 400000;
    private static final double RUSH = Double.parseDouble(System.getProperty("pkc.route.jointRush", "1.01"));
    private static final double CLOSED = 1.0e9;
    private static final int BITS = 8;
    private static final int LOW = (1 << BITS) - 1;
    private static final int[] NONE = new int[0];
    private static final double[] EMPTY = new double[0];

    private final RouteJointPool pool;
    private final List<RouteJointCut> cuts;
    private final double price;
    private final int below;
    private final Map<Long, List<double[]>> pairs = new HashMap<Long, List<double[]>>();
    private final Set<Integer> single = new HashSet<Integer>();
    private final Set<RouteJointPool.Leg> sure = new HashSet<RouteJointPool.Leg>();
    private final Map<Integer, State> begins = new HashMap<Integer, State>();
    private final Map<Integer, List<Label>> seen = new HashMap<Integer, List<Label>>();
    private final PriorityQueue<Label> open = new PriorityQueue<Label>(64, (a, b) -> a.guess != b.guess ? Double.compare(a.guess, b.guess) : b.depth - a.depth);
    private static final double CHANGE = 1.0;
    private static final double DEEPER = Double.parseDouble(System.getProperty("pkc.route.jointNearDeeper", "0.5"));
    private static final double STRANGE = 0.5;
    private static final double TICK = 0.02;
    private final Map<Long, Integer> base;
    int looks;

    private static final class State {
        final int[] halves;
        final double[] sums;

        State(int[] halves, double[] sums) {
            this.halves = halves;
            this.sums = sums;
        }

        boolean freer(State other) {
            int j = 0;
            for (int i = 0; i < halves.length; i++) {
                while (j < other.halves.length && other.halves[j] < halves[i]) {
                    j++;
                }
                if (j >= other.halves.length || other.halves[j] != halves[i] || sums[i] > other.sums[j]) {
                    return false;
                }
            }
            return true;
        }
    }

    private static final State FREE = new State(NONE, EMPTY);

    private static final class Label {
        final Label before;
        final RouteJointPool.Leg leg;
        final int count;
        final int depth;
        final double cost;
        final double guess;
        final int ticks;
        final State state;
        boolean beaten;

        Label(Label before, RouteJointPool.Leg leg, int count, double cost, int ticks, State state, double rush) {
            this.before = before;
            this.leg = leg;
            this.count = count;
            this.depth = before == null ? 0 : before.depth + 1;
            this.cost = cost;
            this.guess = cost + rush * leg.rest;
            this.ticks = ticks;
            this.state = state;
        }

        RouteJointPool.Row row() {
            RouteJointPool.Leg[] legs = new RouteJointPool.Leg[depth + 1];
            int[] counts = new int[depth];
            Label at = this;
            for (int i = depth; i >= 0; i--) {
                legs[i] = at.leg;
                if (i > 0) {
                    counts[i - 1] = at.count;
                }
                at = at.before;
            }
            return new RouteJointPool.Row(legs, counts);
        }
    }

    RouteJointPick(RouteJointPool pool, List<RouteJointCut> cuts, double price, int below) {
        this(pool, cuts, price, below, null);
    }

    RouteJointPick(RouteJointPool pool, List<RouteJointCut> cuts, double price, int below, RouteJointPool.Row near) {
        this.base = near == null ? null : base(near);
        this.pool = pool;
        this.cuts = cuts;
        this.price = price;
        this.below = below;
        index();
        for (RouteJointPool.Leg leg : pool.source.out) {
            ahead(leg);
        }
    }

    private static Map<Long, Integer> base(RouteJointPool.Row row) {
        Map<Long, Integer> out = new HashMap<Long, Integer>();
        for (int i = 0; i < row.counts.length; i++) {
            out.put((long) row.legs[i].id << 32 | row.legs[i + 1].id, row.counts[i]);
        }
        return out;
    }

    private int usual(RouteJointPool.Leg leg, RouteJointPool.Leg next) {
        Integer count = base == null ? null : base.get((long) leg.id << 32 | next.id);
        return count == null ? 0 : count;
    }

    int least() {
        int out = RouteJointPool.NEVER;
        for (RouteJointPool.Leg leg : pool.source.out) {
            out = single.contains(leg.id) ? out : Math.min(out, leg.steps.length + leg.ticks);
        }
        return out;
    }

    RouteJointPool.Row row() {
        for (RouteJointPool.Leg leg : pool.source.out) {
            if (leg.rest < CLOSED && !single.contains(leg.id) && leg.steps.length + leg.ticks < below) {
                offer(new Label(null, leg, 0, base == null ? leg.steps.length : 0.0, leg.steps.length, begin(leg), base == null ? RUSH : 1.0));
            }
        }
        for (looks = 0; !open.isEmpty() && looks < MOST_LOOKS; looks++) {
            Label now = open.poll();
            if (now.beaten) {
                continue;
            }
            if (now.leg.to == pool.sink) {
                return now.row();
            }
            for (RouteJointPool.Leg next : now.leg.to.out) {
                int highest = Math.min(now.leg.to.highest, below - 1 - now.ticks - next.steps.length - next.ticks + 1);
                if (next.rest < CLOSED && !single.contains(next.id)) {
                    follow(now, next, highest);
                }
            }
        }
        return null;
    }

    private void follow(Label now, RouteJointPool.Leg next, int highest) {
        int known = seen(now.leg, next);
        int usual = usual(now.leg, next);
        State last = null;
        for (int c = 1; c <= highest; c++) {
            State state = step(now.state, next, c);
            if (state != null && (c == 1 || c == known || c <= usual || last == null || !last.freer(state))) {
                offer(new Label(now, next, c, now.cost + after(now.leg, c, next), now.ticks + c - 1 + next.steps.length, state, base == null ? RUSH : 1.0));
                last = state;
            }
            if (state != null && c >= known && c >= usual && state.halves.length == begin(next).halves.length) {
                return;
            }
        }
    }

    private State step(State from, RouteJointPool.Leg next, int count) {
        State own = begin(next);
        int[] halves = null;
        double[] sums = null;
        int size = 0;
        for (int i = 0; i < from.halves.length; i++) {
            RouteJointCut cut = cuts.get(from.halves[i] >> BITS);
            int slot = (from.halves[i] & LOW) + 1;
            int k = cut.at(slot, next.id);
            if (k < 0) {
                continue;
            }
            double sum = from.sums[i] + cut.value(slot, k, count);
            if (sum + cut.later[slot] <= 0.0) {
                continue;
            }
            if (slot == cut.legs.length - 1) {
                return null;
            }
            if (halves == null) {
                halves = new int[from.halves.length + own.halves.length];
                sums = new double[halves.length];
            }
            halves[size] = from.halves[i] + 1;
            sums[size++] = sum;
        }
        return halves == null ? own : merge(halves, sums, size, own);
    }

    private static State merge(int[] halves, double[] sums, int size, State own) {
        int[] outHalves = new int[size + own.halves.length];
        double[] outSums = new double[outHalves.length];
        int i = 0;
        int j = 0;
        for (int k = 0; k < outHalves.length; k++) {
            boolean first = j >= own.halves.length || i < size && halves[i] < own.halves[j];
            outHalves[k] = first ? halves[i] : own.halves[j];
            outSums[k] = first ? sums[i++] : own.sums[j++];
        }
        return new State(outHalves, outSums);
    }

    private State begin(RouteJointPool.Leg leg) {
        State out = begins.get(leg.id);
        return out == null ? FREE : out;
    }

    private void offer(Label label) {
        List<Label> had = seen.get(label.leg.id);
        if (had == null) {
            had = new ArrayList<Label>();
            seen.put(label.leg.id, had);
        }
        for (int i = had.size() - 1; i >= 0; i--) {
            Label other = had.get(i);
            if (other.cost <= label.cost && other.ticks <= label.ticks && other.state.freer(label.state)) {
                return;
            }
            if (label.cost <= other.cost && label.ticks <= other.ticks && label.state.freer(other.state)) {
                other.beaten = true;
                had.set(i, had.get(had.size() - 1));
                had.remove(had.size() - 1);
            }
        }
        had.add(label);
        open.add(label);
    }

    private double after(RouteJointPool.Leg leg, int count, RouteJointPool.Leg next) {
        int known = seen(leg, next);
        if (base != null) {
            int usual = usual(leg, next);
            double change = usual == 0 ? CHANGE : count >= usual ? 0.0 : CHANGE + DEEPER * (usual - count - 1);
            return change + TICK * (count - 1 + next.steps.length) + (known > 0 && count >= known ? 0.0 : STRANGE);
        }
        return count - 1 + next.steps.length + (known > 0 && count >= known ? 0.0 : price * pool.doubt(leg, next));
    }

    private static int seen(RouteJointPool.Leg leg, RouteJointPool.Leg next) {
        int[] least = leg.least;
        return next.place < least.length ? least[next.place] : 0;
    }

    private void index() {
        Map<Integer, List<Integer>> starts = new HashMap<Integer, List<Integer>>();
        for (int c = 0; c < cuts.size(); c++) {
            RouteJointCut cut = cuts.get(c);
            for (int i = 0; i < cut.legs[0].length; i++) {
                int id = cut.legs[0][i];
                if (cut.legs.length == 1) {
                    single.add(id);
                    continue;
                }
                List<Integer> at = starts.get(id);
                if (at == null) {
                    at = new ArrayList<Integer>();
                    starts.put(id, at);
                }
                at.add(c);
                for (int j = 0; cut.legs.length == 2 && j < cut.legs[1].length; j++) {
                    long key = (long) id << 32 | cut.legs[1][j];
                    List<double[]> pair = pairs.get(key);
                    if (pair == null) {
                        pair = new ArrayList<double[]>(2);
                        pairs.put(key, pair);
                    }
                    double[] over = cut.value[1][j].clone();
                    for (int n = 0; n < over.length; n++) {
                        over[n] += cut.value[0][i][0];
                    }
                    pair.add(over);
                }
            }
        }
        for (Map.Entry<Integer, List<Integer>> e : starts.entrySet()) {
            int[] halves = new int[e.getValue().size()];
            double[] sums = new double[halves.length];
            for (int i = 0; i < halves.length; i++) {
                RouteJointCut cut = cuts.get(e.getValue().get(i));
                halves[i] = e.getValue().get(i) << BITS;
                sums[i] = cut.value(0, cut.at(0, e.getKey()), 0);
            }
            begins.put(e.getKey(), new State(halves, sums));
        }
    }

    private static boolean refused(List<double[]> pair, int count) {
        for (int i = 0; pair != null && i < pair.size(); i++) {
            double[] over = pair.get(i);
            if (count <= over.length && over[count - 1] > 0.0) {
                return true;
            }
        }
        return false;
    }

    private void ahead(RouteJointPool.Leg leg) {
        if (!sure.add(leg)) {
            return;
        }
        leg.rest = leg.to == pool.sink ? 0.0 : CLOSED;
        leg.ticks = leg.to == pool.sink ? 0 : RouteJointPool.NEVER;
        for (RouteJointPool.Leg next : leg.to.out) {
            ahead(next);
            if (next.rest >= CLOSED || single.contains(next.id)) {
                continue;
            }
            List<double[]> pair = pairs.get((long) leg.id << 32 | next.id);
            int known = Math.max(seen(leg, next), usual(leg, next));
            boolean any = false;
            for (int c = 1; c <= leg.to.highest; c = any && c < known && base == null ? known : c + 1) {
                if (refused(pair, c)) {
                    continue;
                }
                leg.rest = Math.min(leg.rest, after(leg, c, next) + next.rest);
                leg.ticks = Math.min(leg.ticks, c - 1 + next.steps.length + next.ticks);
                if (c >= known) {
                    break;
                }
                any = true;
            }
        }
    }
}
