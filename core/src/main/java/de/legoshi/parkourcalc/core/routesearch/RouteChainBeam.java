package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

final class RouteChainBeam {

    interface Joins {
        PlanSearch.Given back(FastPlayer at, int[] keys, float[] yaws, int onto);
    }

    interface Offers {
        boolean offer(int[] keys, float[] yaws);
    }

    private static final int LOOK = 2;
    private static final int SPARE = 6;
    private static final int LEAST_HOP = 5;
    private static final int LONGEST = 90;
    private static final int AHEAD = 24;
    private static final int FAR = 75;
    private static final int OWN_ORDERS = 50;
    private static final double SECOND = 1.0e9;
    private static final double MOST = Double.parseDouble(System.getProperty("pkc.beam.most", "5.0"));
    private static final double MOST_WITH_REST = Double.parseDouble(System.getProperty("pkc.beam.rest", "4.5"));
    private static final double MOST_FURTHER = Double.parseDouble(System.getProperty("pkc.beam.further", "3.0"));
    private static final int FAR_LEAD = Integer.getInteger("pkc.beam.farLead", 4);
    private static final double QUIET = 0.4;
    private static final double QUIET_SHARE = 0.35;
    private static final double VISIT = Double.parseDouble(System.getProperty("pkc.beam.visit", "1.5"));
    private static final int MOST_VISITS = Integer.getInteger("pkc.beam.visits", 24);
    private static final double TURN = Double.parseDouble(System.getProperty("pkc.beam.turn", "4"));
    private static final int[] REACH = {0, 45, 60, 75};
    private static final double[] PATIENCE = {1.0, 1.0, 1.5, 2.5};
    private static final double HOPE = Double.parseDouble(System.getProperty("pkc.beam.hope", "0.2"));
    private static final int DEEPEST = Integer.getInteger("pkc.beam.deepest", 12);
    private static final double BEHIND = 4.0;
    private static final double ALIKE_PLACE = 0.2;
    private static final double ALIKE_SPEED = 0.03;
    private static final int KEPT_WAYS = 2;
    private static final int WORSE_WAY = 2;

    private final IntFunction<FastWorld> worlds;
    private final IntFunction<FastWorld[]> later;
    private final RouteGoal goal;
    private final IntFunction<RouteGoal> landing;
    private final RouteChainWalk.Places places;
    private final BooleanSupplier stopped;
    private final Joins joins;
    private final Offers offers;
    private final FastPlayer[] states;
    private final int[] keys;
    private final float[] yaws;
    private final List<Integer> marks = new ArrayList<Integer>();
    private final Map<Integer, Integer> hopsBefore = new HashMap<Integer, Integer>();
    private final int[] visits;
    private final List<List<Arrival>> seen = new ArrayList<List<Arrival>>();
    private final List<Arrival> open = new ArrayList<Arrival>();
    private final List<Splice> splices = new ArrayList<Splice>();
    private final int[] saved;
    private final Set<List<Object>> known;
    private int busy;
    private int told;
    private long nanos;
    private long work;
    private final StringBuilder note = new StringBuilder();

    RouteChainBeam(IntFunction<FastWorld> worlds, IntFunction<FastWorld[]> later, RouteGoal goal, IntFunction<RouteGoal> landing, RouteChainWalk.Places places, BooleanSupplier stopped, Joins joins, Offers offers,
                   Set<List<Object>> known, FastPlayer[] states, int[] keys, float[] yaws) {
        this.worlds = worlds;
        this.later = later;
        this.goal = goal;
        this.landing = landing;
        this.places = places;
        this.stopped = stopped;
        this.joins = joins;
        this.offers = offers;
        this.states = states;
        this.keys = keys;
        this.yaws = yaws;
        this.told = keys.length;
        this.known = known;
        this.saved = new int[keys.length + 1];
        for (int t = LEAST_HOP; t < keys.length; t++) {
            FastPlayer p = states[t];
            if (p.onGround && !states[t - 1].onGround && p.motionY < PlanReach.BOUNCE && !p.inWater && (p.medium & ~Movement189.MEDIUM_LADDER) == 0) {
                if (!marks.isEmpty() && places.same(states[marks.get(marks.size() - 1)], p)) {
                    hopsBefore.put(t, marks.get(marks.size() - 1));
                    marks.remove(marks.size() - 1);
                }
                marks.add(t);
            }
        }
        if (!marks.isEmpty() && keys.length - marks.get(marks.size() - 1) < LEAST_HOP) {
            marks.remove(marks.size() - 1);
        }
        marks.add(keys.length);
        visits = new int[marks.size()];
        for (int i = 0; i < marks.size(); i++) {
            seen.add(new ArrayList<Arrival>());
            int passed = i == 0 ? 0 : marks.get(i - 1);
            open.add(new Arrival(states[passed].copy(), passed, i, Arrays.copyOf(keys, passed), Arrays.copyOf(yaws, passed), part(passed, marks.get(i), null), i, passed, 0));
        }
        for (Arrival a : open) {
            seen.get(a.next).add(a);
        }
    }

    boolean slice() {
        Arrival next;
        synchronized (this) {
            next = take();
            if (next == null) {
                return false;
            }
            busy++;
        }
        long began = System.nanoTime();
        try {
            extend(next);
        } finally {
            synchronized (this) {
                busy--;
                nanos += System.nanoTime() - began;
            }
        }
        return true;
    }

    synchronized boolean finished() {
        return busy == 0 && best() == null;
    }

    private Arrival best() {
        Arrival best = null;
        for (Arrival a : open) {
            if (visits[a.next] < MOST_VISITS && a.gain() > -BEHIND && (best == null || a.rank() < best.rank())) {
                best = a;
            }
        }
        return best;
    }

    private Arrival take() {
        Arrival next = stopped.getAsBoolean() ? null : best();
        if (next != null) {
            open.remove(next);
            visits[next.next]++;
            Arrival further = next.further();
            if (further != null) {
                open.add(further);
            }
        }
        return next;
    }

    private void extend(Arrival a) {
        int i = a.next;
        int j = a.aim(a.turn);
        PlanSearch.Given rest = a.rest;
        int reached = a.reached;
        List<PlanSearch.Given> ways = rest != null && j == reached && !a.old() ? new ArrayList<PlanSearch.Given>() : search(a, rest, reached, j);
        boolean nearby = !ways.isEmpty() || j == reached;
        if (ways.isEmpty() && rest != null) {
            ways.add(rest);
            j = reached;
        } else if (ways.isEmpty() && j > i) {
            j = i;
            ways = search(a, null, reached, j);
        }
        if (ways.isEmpty()) {
            say(String.format(Locale.ROOT, "%d/%d ends", a.keys.length, a.passed));
            return;
        }
        PlanSearch.Given way = ways.get(0);
        int far = nearby && a.keys.length + way.keys.length <= marks.get(j) - FAR_LEAD ? furthest(way.keys.length, j) : j;
        if (far > j) {
            List<PlanSearch.Given> further = search(a, way, j, far, false, MOST_FURTHER);
            if (!further.isEmpty()) {
                child(a, further.get(0), far);
            } else {
                child(a, way, j);
            }
        } else {
            child(a, way, j);
        }
        for (int k = 1; k < ways.size(); k++) {
            child(a, ways.get(k), j);
        }
    }

    private void child(Arrival a, PlanSearch.Given way, int j) {
        int i = a.next;
        int begins = a.keys.length;
        FastPlayer p = a.at.copy();
        Movement189 movement = Movement189.on(worlds.apply(begins));
        int used = 0;
        boolean there = false;
        while (used < way.keys.length && !there) {
            boolean grounded = p.onGround;
            movement.world(worlds.apply(begins + used));
            p.yaw = way.yaws[used];
            movement.tick(p, way.keys[used]);
            used++;
            there = j > i && p.onGround && !grounded && p.motionY < PlanReach.BOUNCE && places.same(p, states[marks.get(i)]);
        }
        int[] walkedKeys = Arrays.copyOf(a.keys, begins + used);
        float[] walkedYaws = Arrays.copyOf(a.yaws, begins + used);
        System.arraycopy(way.keys, 0, walkedKeys, begins, used);
        System.arraycopy(way.yaws, 0, walkedYaws, begins, used);
        boolean whole = used == way.keys.length;
        int passed = marks.get(whole ? j : i);
        if (passed == keys.length) {
            arrived(new PlanSearch.Given(walkedKeys, walkedYaws));
            return;
        }
        int next = whole ? j + 1 : i + 1;
        PlanSearch.Given rest = whole ? null : new PlanSearch.Given(Arrays.copyOfRange(way.keys, used, way.keys.length), Arrays.copyOfRange(way.yaws, used, way.keys.length));
        if (rest != null && j == marks.size() - 1) {
            int[] wholeKeys = Arrays.copyOf(a.keys, begins + way.keys.length);
            float[] wholeYaws = Arrays.copyOf(a.yaws, wholeKeys.length);
            System.arraycopy(way.keys, 0, wholeKeys, begins, way.keys.length);
            System.arraycopy(way.yaws, 0, wholeYaws, begins, way.keys.length);
            arrived(new PlanSearch.Given(wholeKeys, wholeYaws));
        }
        Arrival child = new Arrival(p, passed, next, walkedKeys, walkedYaws, rest, whole ? next : j, a.root, 0);
        if (!keep(child)) {
            return;
        }
        PlanSearch.Given joined = ahead(child) ? joins.back(p, walkedKeys, walkedYaws, passed) : null;
        say(String.format(Locale.ROOT, "%d/%d lead %d%s", walkedKeys.length, passed, child.lead, joined == null ? "" : " joins " + joined.keys.length));
        if (joined != null) {
            arrived(joined);
        }
    }

    private synchronized boolean ahead(Arrival child) {
        return saved[child.root] + child.passed - child.keys.length > saved[child.passed];
    }

    private synchronized boolean keep(Arrival child) {
        int most = Integer.MIN_VALUE;
        for (Arrival other : seen.get(child.next)) {
            if (other.keys.length - saved[other.root] <= child.keys.length - saved[child.root] && other.whole() >= child.whole() && alike(other.at, child.at)) {
                return false;
            }
            most = Math.max(most, other.whole());
        }
        if (child.whole() < most - BEHIND) {
            return false;
        }
        for (Iterator<Arrival> others = open.iterator(); others.hasNext(); ) {
            Arrival other = others.next();
            if (other.next == child.next && child.keys.length - saved[child.root] <= other.keys.length - saved[other.root] && child.whole() >= other.whole() && alike(other.at, child.at)) {
                others.remove();
            }
        }
        seen.get(child.next).add(child);
        open.add(child);
        return true;
    }

    private static boolean alike(FastPlayer p, FastPlayer q) {
        return Math.hypot(p.posX - q.posX, p.posZ - q.posZ) < ALIKE_PLACE && Math.hypot(p.motionX - q.motionX, p.motionZ - q.motionZ) < ALIKE_SPEED;
    }

    void arrived(PlanSearch.Given route) {
        List<PlanSearch.Given> offered = new ArrayList<PlanSearch.Given>();
        synchronized (this) {
            Splice splice = Splice.of(keys, yaws, route);
            if (splice != null) {
                splices.add(splice);
                offered.add(together());
            }
            offered.add(route);
        }
        for (PlanSearch.Given way : offered) {
            if (way.keys.length < told() && offers.offer(way.keys, way.yaws)) {
                gained(way.keys.length);
            }
        }
    }

    private synchronized int told() {
        return told;
    }

    private synchronized void gained(int ticks) {
        told = Math.min(told, ticks);
        note.append(" -> ").append(ticks);
    }

    private PlanSearch.Given together() {
        Splice[] by = new Splice[keys.length + 1];
        for (int t = 1; t <= keys.length; t++) {
            saved[t] = saved[t - 1];
            for (Splice s : splices) {
                if (s.to == t && saved[s.from] + s.saved() > saved[t]) {
                    saved[t] = saved[s.from] + s.saved();
                    by[t] = s;
                }
            }
        }
        List<Splice> used = new ArrayList<Splice>();
        for (int t = keys.length; t > 0; ) {
            if (by[t] == null) {
                t--;
            } else {
                used.add(0, by[t]);
                t = by[t].from;
            }
        }
        int[] allKeys = new int[keys.length - saved[keys.length]];
        float[] allYaws = new float[allKeys.length];
        int at = 0;
        int old = 0;
        for (Splice s : used) {
            System.arraycopy(keys, old, allKeys, at, s.from - old);
            System.arraycopy(yaws, old, allYaws, at, s.from - old);
            at += s.from - old;
            System.arraycopy(s.keys, 0, allKeys, at, s.keys.length);
            System.arraycopy(s.yaws, 0, allYaws, at, s.keys.length);
            at += s.keys.length;
            old = s.to;
        }
        System.arraycopy(keys, old, allKeys, at, keys.length - old);
        System.arraycopy(yaws, old, allYaws, at, keys.length - old);
        return new PlanSearch.Given(allKeys, allYaws);
    }

    private int furthest(int ticks, int j) {
        int far = j;
        while (far + 1 < marks.size() && ticks + marks.get(far + 1) - marks.get(j) <= FAR) {
            far++;
        }
        return far;
    }

    private PlanSearch.Given part(int from, int to, FastPlayer start) {
        return new PlanSearch.Given(Arrays.copyOfRange(keys, from, to), Arrays.copyOfRange(yaws, from, to), start);
    }

    private List<PlanSearch.Given> search(Arrival a, PlanSearch.Given rest, int reached, int j) {
        boolean own = a.span(j) <= OWN_ORDERS;
        double most = PATIENCE[a.turn] * (rest == null ? MOST : MOST_WITH_REST);
        List<PlanSearch.Given> ways = search(a, rest, reached, j, own, most);
        return ways.isEmpty() && own ? search(a, rest, reached, j, false, most) : ways;
    }

    private List<PlanSearch.Given> search(Arrival a, PlanSearch.Given rest, int reached, int j, boolean own, double longest) {
        final List<PlanSearch.Given> ways = new ArrayList<PlanSearch.Given>();
        int to = marks.get(j);
        int begins = a.keys.length;
        PlanSearch.Config c = new PlanSearch.Config();
        c.threads = 1;
        c.maxWork = Long.MAX_VALUE;
        boolean old = a.old() && (rest == null || rest == a.rest);
        c.maxTicks = to - begins + (old ? -1 : SPARE);
        List<Object> place = old ? Arrays.<Object>asList(a.at.posX, a.at.posZ, a.at.motionX, a.at.motionZ, states[to].posX, states[to].posZ, states[to].motionX, states[to].motionZ, own) : null;
        if (c.maxTicks <= 0 || stopped.getAsBoolean() || old && !unknown(place)) {
            return ways;
        }
        c.mapTicks = Math.min(c.maxTicks + AHEAD, WindowRollout.MAX_TICKS);
        if (rest != null) {
            c.given.add(j > reached ? rest.then(part(marks.get(reached), to, states[marks.get(reached)])) : rest);
        }
        for (Integer from = a.passed; from != null; from = a.passed < to ? hopsBefore.get(from) : null) {
            c.given.add(part(from, to, states[from]));
        }
        c.expected = old ? c.maxTicks : rest == null || j <= reached ? to - a.passed : rest.keys.length + to - marks.get(reached);
        if (!own) {
            c.leastTicks = Math.max(1, c.expected - DEEPEST);
        }
        c.ownOrders = own;
        c.whole = own;
        c.waterBeside = own;
        final long began = System.nanoTime();
        final double[] last = {Double.NaN};
        c.cancelled = () -> {
            double since = (System.nanoTime() - began) / SECOND;
            return stopped.getAsBoolean() || (Double.isNaN(last[0]) ? since > longest : since > last[0] + QUIET_SHARE * last[0] + QUIET);
        };
        c.onRoute = (k, y) -> {
            last[0] = (System.nanoTime() - began) / SECOND;
            ways.add(0, new PlanSearch.Given(k, y));
        };
        PlanSearch.Result hit = new PlanSearch(worlds.apply(begins), later.apply(begins), a.at.copy(), to == keys.length ? goal : landing.apply(to), c).run();
        synchronized (this) {
            work += hit.work;
        }
        say(String.format(Locale.ROOT, "%d/%d (%d to %d%s%s in %.1f s of %.1f)", begins, a.passed, hit.keys == null ? 0 : hit.keys.length, to - begins, own ? "" : " led", rest == null ? "" : " rest " + rest.keys.length, last[0], (System.nanoTime() - began) / SECOND));
        if (hit.keys == null) {
            return new ArrayList<PlanSearch.Given>();
        }
        List<PlanSearch.Given> kept = new ArrayList<PlanSearch.Given>();
        kept.add(new PlanSearch.Given(hit.keys, hit.yaws));
        for (PlanSearch.Given way : ways) {
            if (kept.size() < KEPT_WAYS && way.keys.length > hit.keys.length && way.keys.length <= hit.keys.length + WORSE_WAY) {
                kept.add(way);
            }
        }
        return kept;
    }

    private boolean unknown(List<Object> place) {
        synchronized (known) {
            return known.add(place);
        }
    }

    private synchronized void say(String text) {
        note.append("\n        ").append(text);
    }

    synchronized long work() {
        return work;
    }

    synchronized String note() {
        return String.format(Locale.ROOT, "beam over %d, %.1f s, %d open, %d splices, now %d:%s", keys.length, nanos / SECOND, open.size(), splices.size(), told, note);
    }

    private final class Arrival {
        final FastPlayer at;
        final int passed;
        final int next;
        final int[] keys;
        final float[] yaws;
        final PlanSearch.Given rest;
        final int reached;
        final int lead;
        final int root;
        final int turn;
        final double slack;

        Arrival(FastPlayer at, int passed, int next, int[] keys, float[] yaws, PlanSearch.Given rest, int reached, int root, int turn) {
            this.at = at;
            this.passed = passed;
            this.next = next;
            this.keys = keys;
            this.yaws = yaws;
            this.rest = rest;
            this.reached = reached;
            this.root = root;
            this.turn = turn;
            this.lead = rest == null ? passed - keys.length : marks.get(reached) - keys.length - rest.keys.length;
            int to = marks.get(Math.min(next + LOOK, marks.size()) - 1);
            this.slack = to - passed - RouteChainSeams.quickest(states[passed], states[to]);
        }

        boolean old() {
            return keys.length == passed;
        }

        int aim(int turn) {
            int j = Math.min(next + LOOK, marks.size()) - 1;
            while (j + 1 < marks.size() && span(j + 1) <= REACH[turn]) {
                j++;
            }
            while (j > next && span(j) > LONGEST) {
                j--;
            }
            return rest == null ? j : Math.max(j, reached);
        }

        Arrival further() {
            for (int t = turn + 1; t < REACH.length; t++) {
                if (aim(t) != aim(turn)) {
                    return new Arrival(at, passed, next, keys, yaws, rest, reached, root, t);
                }
            }
            return null;
        }

        int whole() {
            return saved[root] + lead;
        }

        int gain() {
            return whole() - saved[rest == null ? passed : marks.get(reached)];
        }

        double rank() {
            return visits[next] * VISIT + turn * TURN - gain() - HOPE * slack;
        }

        int span(int j) {
            return rest == null || j <= reached ? marks.get(j) - passed : rest.keys.length + marks.get(j) - marks.get(reached);
        }
    }

    static final class Splice {
        final int from;
        final int to;
        final int[] keys;
        final float[] yaws;

        private Splice(int from, int to, int[] keys, float[] yaws) {
            this.from = from;
            this.to = to;
            this.keys = keys;
            this.yaws = yaws;
        }

        static Splice of(int[] keys, float[] yaws, PlanSearch.Given route) {
            int from = 0;
            int shorter = Math.min(keys.length, route.keys.length);
            while (from < shorter && keys[from] == route.keys[from] && yaws[from] == route.yaws[from]) {
                from++;
            }
            int tail = 0;
            while (tail < shorter - from && keys[keys.length - 1 - tail] == route.keys[route.keys.length - 1 - tail] && yaws[yaws.length - 1 - tail] == route.yaws[route.yaws.length - 1 - tail]) {
                tail++;
            }
            int to = keys.length - tail;
            Splice s = new Splice(from, to, Arrays.copyOfRange(route.keys, from, route.keys.length - tail), Arrays.copyOfRange(route.yaws, from, route.yaws.length - tail));
            return s.saved() > 0 && to > from ? s : null;
        }

        int saved() {
            return to - from - keys.length;
        }
    }
}
