package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.Movement189;
import de.legoshi.parkourcalc.core.fastsim.RowsReturn;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

final class RouteChainBeam {

    interface Joins {
        PlanSearch.Given back(FastPlayer at, int[] keys, float[] yaws, int onto, int spare);
    }

    interface Offers {
        boolean offer(int[] keys, float[] yaws);

        default boolean beside(int[] keys, float[] yaws) {
            return true;
        }

        default void hop(int[] keys, float[] yaws) {
        }

        default int ticks() {
            return Integer.MAX_VALUE;
        }

        default boolean full() {
            return false;
        }
    }

    static final class Asked {
        private final Set<List<Object>> known = new HashSet<List<Object>>();
        private final Map<List<Object>, Look> paused = new LinkedHashMap<List<Object>, Look>();

        private final double[] spent = new double[KINDS + 1];
        private final double[] found = new double[KINDS + 1];

        private synchronized void told(int kind, double seconds, double ticks) {
            for (int k : new int[]{kind, KINDS}) {
                spent[k] += seconds;
                found[k] += ticks;
            }
        }

        private synchronized double dearer(int kind) {
            double ratio = price(kind) / price(KINDS);
            return Math.max(-MOST_CHEAPER, Math.min(MOST_DEARER, YIELD * Math.log(ratio) / Math.log(2.0)));
        }

        private double price(int kind) {
            return (spent[kind] + FIRST_PRICE) / (found[kind] + 1.0);
        }

        private synchronized boolean settled(List<Object> place) {
            return known.contains(place);
        }

        private synchronized boolean unknown(List<Object> place) {
            return known.add(place);
        }

        private synchronized Look goesOn(List<Object> place) {
            return paused.remove(place);
        }

        private synchronized void pauses(List<Object> place, Look look, int most) {
            paused.put(place, look);
            while (paused.size() > most) {
                Look least = null;
                for (Look other : paused.values()) {
                    least = least == null || other.worked < least.worked ? other : least;
                }
                paused.values().remove(least);
            }
        }
    }

    private static final int KINDS = 22;
    private static final boolean KNOWN_ARRIVALS = !"false".equals(System.getProperty("pkc.beam.knownArrivals"));
    private static final int KNOWN_SHARE = Integer.getInteger("pkc.beam.knownShare", 1);
    private static final boolean KNOWN_WINDOWS = !"false".equals(System.getProperty("pkc.beam.knownWindows"));
    private static final boolean BY_ROOM = !"false".equals(System.getProperty("pkc.beam.byRoom"));
    private static final double TIGHT_ROOM = 6.0;
    private static final double WIDEST_ROOM = 22.0;
    private static final int LONG_SPAN = 45;
    private static final double FIRST_PRICE = 2.0;
    private static final double MOST_CHEAPER = 6.0;
    private static final double MOST_DEARER = 16.0;
    private static final double YIELD = Double.parseDouble(System.getProperty("pkc.beam.yield", "4"));
    private static final int LOOK = 2;
    private static final int SPARE = 6;
    private static final int LEAST_HOP = 5;
    private static final int LONGEST = 90;
    private static final int AHEAD = 24;
    private static final int FAR = Integer.getInteger("pkc.beam.far", 60);
    private static final int OWN_ORDERS = Integer.getInteger("pkc.beam.ownOrders", 50);
    private static final double WISHED = Double.parseDouble(System.getProperty("pkc.beam.wished", "12"));
    private static final int WISH_SPAN = Integer.getInteger("pkc.beam.wishSpan", 20);
    private static final boolean END_JOINS = !"false".equals(System.getProperty("pkc.beam.endJoins"));
    private static final int LOOSE_ENDS = Integer.getInteger("pkc.beam.looseEnds", 0);
    private static final int LOOSE_SPAN = Integer.getInteger("pkc.beam.looseSpan", 95);
    private static final double COVERED = Double.parseDouble(System.getProperty("pkc.beam.covered", "5"));
    private static final int LOOSE_LEAST = 20;
    private static final int LOOSE_GROUND = 4;
    private static final double LOOSE_SPEED = 0.12;
    private static final double LOOSE_QUICK = Double.parseDouble(System.getProperty("pkc.beam.looseQuick", "1.0"));
    private static final int GUIDED_LOOKS = Integer.getInteger("pkc.beam.guidedLooks", 0);
    private static final int[] LATE = steps(System.getProperty("pkc.beam.late", "4,12"));
    private static final double LEAST_REST = 0.1;
    private static final int LATE_LOOKS = 3;
    private static final double DEEP_SIDE = 0.3;
    private static final double DEEP = Double.parseDouble(System.getProperty("pkc.beam.deep", "0"));
    private static final int WIDE_ORDERS = Integer.getInteger("pkc.beam.wideOrders", 72);
    private static final double WIDE_ROOM = 10.0;
    private static final int NEXT_ORDERS = Integer.getInteger("pkc.beam.nextOrders", 100);
    private static final boolean FALLS = !"false".equals(System.getProperty("pkc.beam.falls"));
    private static final double FAR_FALL = 3.0;
    private static final double SECOND = 1.0e9;
    private static final double MOST = Double.parseDouble(System.getProperty("pkc.beam.most", "2.5"));
    private static final double MOST_WITH_REST = Double.parseDouble(System.getProperty("pkc.beam.rest", "2.5"));
    private static final double MOST_FURTHER = Double.parseDouble(System.getProperty("pkc.beam.further", "3.0"));
    private static final int FAR_LEAD = Integer.getInteger("pkc.beam.farLead", 4);
    private static final double QUIET = Double.parseDouble(System.getProperty("pkc.beam.quiet", "0.2"));
    private static final double QUIET_SHARE = Double.parseDouble(System.getProperty("pkc.beam.quietShare", "0.15"));
    private static final boolean REAL_LEAD = !"false".equals(System.getProperty("pkc.beam.realLead"));
    private static final double AGAIN = Double.parseDouble(System.getProperty("pkc.beam.again", "6"));
    private static final double WAITS = Double.parseDouble(System.getProperty("pkc.beam.waits", "5"));
    private static final double WORK = Double.parseDouble(System.getProperty("pkc.beam.work", "3.5e5"));
    private static final double SLOWER = WORK > 0.0 ? Double.parseDouble(System.getProperty("pkc.beam.slower", "6")) : 1.0;
    private static final int PAUSED = Integer.getInteger("pkc.beam.paused", 4);
    private static final double OVERRUN = 2.0;
    private static final double RUN = 0.36;
    private static final double VISIT = Double.parseDouble(System.getProperty("pkc.beam.visit", "1.5"));
    private static final int MOST_VISITS = Integer.getInteger("pkc.beam.visits", 48);
    private static final double TURN = Double.parseDouble(System.getProperty("pkc.beam.turn", "4"));
    private static final int[] REACH = reaches();
    private static final double[] PATIENCE = {1.0, 1.0, 1.5, 2.5};
    private static final double DETOUR = 1.5;
    private static final double HOPE = Double.parseDouble(System.getProperty("pkc.beam.hope", "0.2"));
    private static final int DEEPEST = Integer.getInteger("pkc.beam.deepest", 12);
    private static final int OLD_DEEPEST = Integer.getInteger("pkc.beam.oldDeepest", DEEPEST);
    private static final boolean ALL_WAYS = Boolean.getBoolean("pkc.beam.allWays");
    private static final boolean LED_FIRST = !"false".equals(System.getProperty("pkc.beam.ledFirst"));
    private static final double QUICK = Double.parseDouble(System.getProperty("pkc.beam.quick", "0.5"));
    private static final double QUICK_AHEAD = Double.parseDouble(System.getProperty("pkc.beam.quickAhead", "0.7"));
    private static final boolean FREE_FIRST = !"false".equals(System.getProperty("pkc.beam.freeFirst"));
    private static final double FREE_AHEAD = Double.parseDouble(System.getProperty("pkc.beam.freeAhead", "0.4"));
    private static final int SLOW_LOOK = 2;
    private static final int ASKED_LOOK = 2;
    private static final int ASKED_PATIENCE = 3;
    private static final int SETTLED = -1;
    private static final int MOST_LEVEL = Integer.getInteger("pkc.beam.levels", 6);
    private static final double MORE_PATIENCE = 2.5;
    private static final double ROOM = Double.parseDouble(System.getProperty("pkc.beam.room", "6"));
    private static final double USUAL_ROOM = 8.0;
    private static final double BEST_ROOM = Double.parseDouble(System.getProperty("pkc.beam.bestRoom", "12"));
    private static final double LEAST_ROOM = 0.5;
    private static final double OWN_LATER = 3.0;
    private static final int LOOSE = Integer.getInteger("pkc.beam.loose", 6);
    private static final boolean MEETS = !"false".equals(System.getProperty("pkc.beam.meets"));
    private static final boolean CLIMBS = !"false".equals(System.getProperty("pkc.beam.climbs"));
    private static final int LEAST_CLIMB = 8;
    private static final double OLD_FIRST = Double.parseDouble(System.getProperty("pkc.beam.oldFirst", "20"));
    private static final boolean OWN_HOPS = !"false".equals(System.getProperty("pkc.beam.ownHops"));
    private static final boolean FREE_ONLY = !"false".equals(System.getProperty("pkc.beam.freeOnly"));
    private static final boolean SAME_GOAL = !"false".equals(System.getProperty("pkc.beam.sameGoal"));
    private static final boolean LED_TOO = Boolean.getBoolean("pkc.beam.ledToo");
    private static final int AT_FIRST = Integer.getInteger("pkc.beam.atFirst", 45);
    private static final double TURN_AHEAD = Double.parseDouble(System.getProperty("pkc.beam.turnAhead", "4"));
    private static final double MET_GAIN = Double.parseDouble(System.getProperty("pkc.beam.metGain", "0.5"));
    private static final boolean WIDE_AT_FIRST = !"false".equals(System.getProperty("pkc.beam.wideAtFirst"));
    private static final int ALONE = Integer.getInteger("pkc.beam.alone", 15);
    private static final int FROM_HOPS = Integer.getInteger("pkc.beam.fromHops", 10);
    private static final int MOST_LATE = MEETS ? 1 : Integer.MIN_VALUE;
    private static final double BEHIND = 4.0;
    private static final double ALIKE_PLACE = 0.2;
    private static final double ALIKE_SPEED = 0.03;
    private static final int KEPT_WAYS = 2;
    private static final int WORSE_WAY = 2;
    private static final int REGROUPS = 16;
    private static final double SAME_STATE = 1.0e-3;
    private static final double OTHER_STATE = 0.1;
    private static final double CELL = 1.0e4;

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
    private final List<List<Passed>> seen = new ArrayList<List<Passed>>();
    private final List<Arrival> open = new ArrayList<Arrival>();
    private final List<Splice> splices = new ArrayList<Splice>();
    private final Set<List<Splice>> unfit = new HashSet<List<Splice>>();
    private final Map<Integer, Integer> quickest = new HashMap<Integer, Integer>();
    private final int[] saved;
    private final int[] flown;
    private final int[] fallen;
    private final int[] covered;
    private final Asked asked;
    private int busy;
    private RouteChainBeam heir;
    private int told;
    private int besideTicks = Integer.MAX_VALUE;
    private long nanos;
    private long work;
    private final StringBuilder note = new StringBuilder();
    private volatile List<double[]> wishes = new ArrayList<double[]>();

    RouteChainBeam(IntFunction<FastWorld> worlds, IntFunction<FastWorld[]> later, RouteGoal goal, IntFunction<RouteGoal> landing, RouteChainWalk.Places places, BooleanSupplier stopped, Joins joins, Offers offers,
                   Asked asked, FastPlayer[] states, int[] keys, float[] yaws) {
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
        this.asked = asked;
        this.saved = new int[keys.length + 1];
        this.flown = new int[keys.length + 1];
        this.covered = new int[keys.length + 1];
        for (int t = 1; t <= keys.length; t++) {
            flown[t] = flown[t - 1] + flown(states[t - 1], states[t]);
        }
        this.fallen = fallen(states, keys.length);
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
            seen.add(new ArrayList<Passed>());
            begin(i == 0 ? 0 : marks.get(i - 1), i);
        }
        for (int t = 1, i = 0; CLIMBS && t < keys.length; t++) {
            int climbs = 0;
            while (t + climbs < keys.length && WindowScene.holds(states[t + climbs])) {
                climbs++;
            }
            if (climbs >= LEAST_CLIMB) {
                for (int from : new int[]{t, t + climbs / 2}) {
                    while (marks.get(i) <= from) {
                        i++;
                    }
                    if (marks.get(i) - from >= LEAST_HOP) {
                        begin(from, i);
                    }
                }
            }
            t += climbs;
        }
        if (FROM_HOPS > 0) {
            beginBetween();
        }
        if (LOOSE_ENDS > 0) {
            beginLoose();
        }
        for (Arrival a : open) {
            seen.get(a.next).add(new Passed(a));
            a.flown = flown[a.passed];
        }
    }

    private void beginBetween() {
        List<Integer> between = new ArrayList<Integer>(hopsBefore.values());
        Collections.sort(between);
        int last = -FROM_HOPS;
        int i = 0;
        for (int from : between) {
            while (i < marks.size() && marks.get(i) - from < LEAST_HOP) {
                i++;
            }
            if (i == marks.size()) {
                return;
            }
            if (from - Math.max(last, i == 0 ? 0 : marks.get(i - 1)) >= FROM_HOPS) {
                begin(from, i);
                last = from;
            }
        }
    }

    private void begin(int passed, int i) {
        Arrival begun = begun(passed, i);
        open.add(begun);
        if (ALONE > 0 && begun.span(i) >= ALONE && begun.span(i) <= OWN_ORDERS && begun.span(begun.aim(0)) > OWN_ORDERS) {
            Arrival alone = begun(passed, i);
            alone.alone = true;
            alone.longest = marks.get(i) - passed;
            alone.least = least(passed, marks.get(i));
            open.add(alone);
        }
    }

    private Arrival begun(int passed, int i) {
        return new Arrival(states[passed].copy(), passed, i, Arrays.copyOf(keys, passed), Arrays.copyOf(yaws, passed), part(passed, marks.get(i), null), states[marks.get(i)], i, passed, 0, 0);
    }

    private void beginLoose() {
        List<Integer> ends = new ArrayList<Integer>(hopsBefore.values());
        ends.addAll(marks);
        Collections.sort(ends);
        List<Arrival> more = new ArrayList<Arrival>();
        for (Arrival a : open) {
            int left = LOOSE_ENDS;
            for (int k = ends.size() - 1; k >= 0 && left > 0; k--) {
                int to = ends.get(k);
                int span = to - a.passed;
                if (a.alone || span > LOOSE_SPAN || span < LOOSE_LEAST || to == marks.get(a.aim(0)) && span <= OWN_ORDERS || !loose(to)) {
                    continue;
                }
                int j = a.next;
                while (marks.get(j) < to) {
                    j++;
                }
                Arrival far = new Arrival(a.at, a.passed, a.next, a.keys, a.yaws, null, a.at, a.next, a.root, 0, 0);
                far.onto = j;
                far.until = to;
                far.longest = span;
                far.least = least(a.passed, to);
                more.add(far);
                left--;
            }
        }
        open.addAll(more);
    }

    private boolean loose(int mark) {
        if (mark == keys.length || Far.of(states[mark].motionX, states[mark].motionZ) < LOOSE_SPEED) {
            return true;
        }
        int t = mark;
        while (t < keys.length && states[t].onGround) {
            t++;
        }
        return t - mark >= LOOSE_GROUND;
    }

    private static int[] fallen(FastPlayer[] states, int n) {
        int[] out = new int[n + 1];
        double left = states[0].posY;
        for (int t = 1; t <= n; t++) {
            FastPlayer p = states[t];
            boolean stands = p.onGround || WindowScene.holds(p);
            left = stands ? p.posY : left;
            out[t] = out[t - 1] + (FALLS && !stands && Math.abs(p.posY - left) > FAR_FALL ? 1 : 0);
        }
        return out;
    }

    private double quickest(int from, int to) {
        return to > from ? Math.min(to - from, RouteChainSeams.quickest(states[from], states[to])) : 0.0;
    }

    private double least(int from, int to) {
        double straight = RouteChainSeams.quickest(states[from], states[to]);
        if (fallen[to] == fallen[from]) {
            return straight;
        }
        double sum = 0.0;
        int since = from;
        for (int t = from + 1; t <= to; t++) {
            if (fallen[t] > fallen[t - 1]) {
                sum += 1.0 + quickest(since, t - 1);
                since = t;
            }
        }
        return Math.max(straight, sum + quickest(since, to));
    }

    private static int flown(FastPlayer before, FastPlayer p) {
        return p.onGround && before.onGround ? 0 : 1;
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
        } catch (RuntimeException e) {
            say(String.format(Locale.ROOT, "%d/%d stopped by %s", next.keys.length, next.passed, e));
        } finally {
            synchronized (this) {
                busy--;
                nanos += System.nanoTime() - began;
            }
        }
        return true;
    }

    int ticks() {
        return keys.length;
    }

    synchronized void wish(List<double[]> places) {
        wishes = places;
    }

    private boolean wished(int from, int to) {
        for (double[] wish : wishes) {
            if (from <= wish[0] && to >= wish[1] && to - from <= wish[1] - wish[0] + WISH_SPAN) {
                return true;
            }
        }
        return false;
    }

    synchronized boolean idle() {
        return busy == 0;
    }

    synchronized boolean finished() {
        return busy == 0 && best() == null;
    }

    synchronized boolean tired() {
        Arrival next = best();
        return next == null || next.level() > 0;
    }

    private Arrival best() {
        Arrival best = null;
        for (Arrival a : open) {
            if ((a.repeats() || visits[a.next] < MOST_VISITS) && a.gain() > -BEHIND && (best == null || a.rank() < best.rank())) {
                best = a;
            }
        }
        return best;
    }

    private Arrival take() {
        Arrival next = stopped.getAsBoolean() || heir != null ? null : best();
        if (next != null) {
            open.remove(next);
            visits[next.next] += next.repeats() ? 0 : 1;
            for (int t = next.passed; next.onto >= 0 && t < next.until; t++) {
                covered[t]++;
            }
            Arrival further = next.look == 0 ? next.further() : null;
            if (further != null) {
                open.add(further);
            }
        }
        return next;
    }

    void handOver(RouteChainBeam next) {
        List<Arrival> ahead = new ArrayList<Arrival>();
        synchronized (this) {
            heir = next;
            for (Arrival a : open) {
                if (!a.old() && a.look == 0 && a.turn == 0) {
                    ahead.add(a);
                }
            }
            open.clear();
        }
        for (Arrival a : ahead) {
            next.meet(a.at, a.keys, a.yaws);
        }
    }

    private synchronized RouteChainBeam heir() {
        return heir;
    }

    synchronized boolean meet(FastPlayer p, int[] walkedKeys, float[] walkedYaws) {
        if (!p.onGround || p.motionY >= PlanReach.BOUNCE || OWN_HOPS && onRoute(p, walkedKeys.length)) {
            return false;
        }
        for (int i = marks.size() - 2; i >= 0; i--) {
            int mark = marks.get(i);
            if (walkedKeys.length - mark + saved[mark] <= MOST_LATE && places.same(p, states[mark])) {
                Arrival met = new Arrival(p.copy(), mark, i + 1, walkedKeys, walkedYaws, null, p, i + 1, 0, 0, 0);
                met.met = true;
                met.flown = walked(walkedKeys, walkedYaws);
                return met.gain() >= MET_GAIN && keep(met);
            }
        }
        return false;
    }

    private boolean onRoute(FastPlayer p, int tick) {
        if (tick > keys.length) {
            return false;
        }
        FastPlayer own = states[tick];
        return own.posY == p.posY && Far.of(own.posX - p.posX, own.posZ - p.posZ) < SAME_STATE && Far.of(own.motionX - p.motionX, own.motionZ - p.motionZ) < SAME_STATE;
    }

    private int walked(int[] walkedKeys, float[] walkedYaws) {
        FastPlayer p = states[0].copy();
        Movement189 movement = Movement189.on(worlds.apply(0));
        int air = 0;
        for (int t = 0; t < walkedKeys.length; t++) {
            boolean grounded = p.onGround;
            movement.world(worlds.apply(t));
            p.yaw = walkedYaws[t];
            movement.tick(p, walkedKeys[t]);
            air += p.onGround && grounded ? 0 : 1;
        }
        return air;
    }

    private void extend(Arrival a) {
        if (a.met && a.turn == 0 && a.look == 0 && ahead(a)) {
            PlanSearch.Given joined = joins.back(a.at.copy(), a.keys, a.yaws, a.passed, 0);
            say(String.format(Locale.ROOT, "%d/%d met lead %d%s", a.keys.length, a.passed, a.lead, joined == null ? "" : " joins " + joined.keys.length));
            if (joined != null) {
                arrived(joined);
            }
        }
        if (a.met && a.turn == 0 && a.look == 0 && LOOSE > 0 && a.flown < flown[a.passed]) {
            loose(a.at, a.keys, a.yaws, a.passed, flown[a.passed] - a.flown);
        }
        int i = a.next;
        int j = a.aim(a.turn);
        PlanSearch.Given rest = a.rest;
        int reached = a.reached;
        boolean goesOn = rest != null && j == reached && !a.old();
        List<PlanSearch.Given> ways = goesOn ? new ArrayList<PlanSearch.Given>() : search(a, rest, reached, j);
        if (ways.isEmpty() && !goesOn && !stopped.getAsBoolean()) {
            again(a, a.free(j, a.look + 1));
        }
        if (a.onto >= 0) {
            for (PlanSearch.Given way : ways) {
                endsAt(a, way, j, a.end(way));
            }
            return;
        }
        if (a.look > 0 && ways.isEmpty()) {
            return;
        }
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

    private static int[] reaches() {
        int[] all = {0, 45, 60, 75};
        return Arrays.copyOf(all, Math.min(all.length, Integer.getInteger("pkc.beam.reaches", 3)));
    }

    private static double brief(Arrival a) {
        return a.old() ? QUICK : QUICK_AHEAD;
    }

    private synchronized void again(Arrival a, boolean own) {
        if (!LED_FIRST) {
            return;
        }
        int look = a.look == 0 && a.briefly() ? SLOW_LOOK : a.look + 1;
        boolean led = !a.ledDone && (LED_TOO || !own || !a.old());
        boolean free = own && !a.ownDone;
        if (!led && !free || a.ownDone) {
            return;
        }
        while (look % 2 == 1 ? !free : !led) {
            look++;
        }
        Arrival again = new Arrival(a.at, a.passed, a.next, a.keys, a.yaws, a.rest, a.end, a.reached, a.root, a.turn, look);
        if (again.level() > MOST_LEVEL) {
            return;
        }
        again.onto = a.onto;
        again.until = a.until;
        again.flown = a.flown;
        again.met = a.met;
        again.alone = a.alone;
        again.ledDone = a.ledDone;
        again.ownDone = a.ownDone;
        again.stagedTo = a.stagedTo;
        again.stage = a.stage;
        again.closed = a.closed;
        again.least = a.least;
        again.longest = a.longest;
        again.slower = a.slower;
        System.arraycopy(a.paused, 0, again.paused, 0, a.paused.length);
        open.add(again);
    }

    private void child(Arrival a, PlanSearch.Given way, int j) {
        int i = a.next;
        int begins = a.keys.length;
        FastPlayer p = a.at.copy();
        Movement189 movement = Movement189.on(worlds.apply(begins));
        int used = 0;
        int air = a.flown;
        boolean there = false;
        while (used < way.keys.length && !there) {
            boolean grounded = p.onGround;
            movement.world(worlds.apply(begins + used));
            p.yaw = way.yaws[used];
            movement.tick(p, way.keys[used]);
            air += p.onGround && grounded ? 0 : 1;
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
        FastPlayer end = p.copy();
        play(movement, end, begins + used, way.keys, way.yaws, used, way.keys.length);
        offers.hop(together(a.keys, way.keys), together(a.yaws, way.yaws));
        Arrival child = new Arrival(p, passed, next, walkedKeys, walkedYaws, rest, end, whole ? next : j, a.root, 0, 0);
        child.flown = air;
        RouteChainBeam newer = heir();
        if (newer != null) {
            newer.meet(p, walkedKeys, walkedYaws);
        }
        if (END_JOINS && !whole && j < marks.size() - 1) {
            endsAt(a, way, j, end);
        }
        if (!keep(child)) {
            return;
        }
        PlanSearch.Given joined = ahead(child) ? joins.back(p, walkedKeys, walkedYaws, passed, 0) : null;
        if (joined == null && LOOSE > 0 && air < flown[passed]) {
            loose(p, walkedKeys, walkedYaws, passed, flown[passed] - air);
        }
        say(String.format(Locale.ROOT, "%d/%d lead %d%s%s", walkedKeys.length, passed, child.lead, child.behind == 0.0 ? "" : String.format(Locale.ROOT, " less %.1f", child.behind), joined == null ? "" : " joins " + joined.keys.length));
        if (joined != null) {
            arrived(joined);
        }
    }

    private void endsAt(Arrival a, PlanSearch.Given way, int j, FastPlayer end) {
        int[] allKeys = together(a.keys, way.keys);
        float[] allYaws = together(a.yaws, way.yaws);
        int passed = a.to(j);
        if (passed == keys.length) {
            arrived(new PlanSearch.Given(allKeys, allYaws));
            return;
        }
        if (a.onto >= 0) {
            offers.hop(allKeys, allYaws);
        }
        int next = passed == marks.get(j) ? j + 1 : j;
        Arrival there = new Arrival(end, passed, next, allKeys, allYaws, null, end, next, a.root, 0, 0);
        there.flown = a.flown + flown(a.at, way, a.keys.length);
        if (!ahead(there)) {
            return;
        }
        PlanSearch.Given joined = joins.back(end.copy(), allKeys, allYaws, passed, 0);
        if (joined == null && LOOSE > 0 && there.flown < flown[passed]) {
            loose(end, allKeys, allYaws, passed, flown[passed] - there.flown);
        }
        say(String.format(Locale.ROOT, "%d/%d at the end lead %d%s", allKeys.length, passed, there.lead, joined == null ? "" : " joins " + joined.keys.length));
        if (joined != null) {
            arrived(joined);
        } else if (a.onto >= 0) {
            keep(there);
        }
    }

    private int flown(FastPlayer from, PlanSearch.Given way, int tick) {
        FastPlayer p = from.copy();
        Movement189 movement = Movement189.on(worlds.apply(tick));
        int air = 0;
        for (int t = 0; t < way.keys.length; t++) {
            boolean grounded = p.onGround;
            movement.world(worlds.apply(tick + t));
            p.yaw = way.yaws[t];
            movement.tick(p, way.keys[t]);
            air += p.onGround && grounded ? 0 : 1;
        }
        return air;
    }

    private static int[] together(int[] a, int[] b) {
        int[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    private static float[] together(float[] a, float[] b) {
        float[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    private void loose(FastPlayer p, int[] walkedKeys, float[] walkedYaws, int passed, int quicker) {
        PlanSearch.Given joined = joins.back(p.copy(), walkedKeys, walkedYaws, passed, LOOSE);
        say(String.format(Locale.ROOT, "%d/%d flies %d less%s", walkedKeys.length, passed, quicker, joined == null ? "" : " joins loosely " + joined.keys.length));
        if (joined != null) {
            offers.beside(joined.keys, joined.yaws);
        }
    }

    private synchronized boolean ahead(Arrival child) {
        return saved[child.root] + child.passed - child.keys.length > saved[child.passed];
    }

    private synchronized boolean keep(Arrival child) {
        double most = -Double.MAX_VALUE;
        for (Passed other : seen.get(child.next)) {
            if (other.ticks - saved[other.root] <= child.keys.length - saved[child.root] && other.whole() >= child.whole() && alike(other.at, child.at)) {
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
        seen.get(child.next).add(new Passed(child));
        open.add(child);
        return true;
    }

    private static boolean alike(FastPlayer p, FastPlayer q) {
        return Math.abs(p.posY - q.posY) < ALIKE_PLACE && Far.of(p.posX - q.posX, p.posZ - q.posZ) < ALIKE_PLACE && Far.of(p.motionX - q.motionX, p.motionZ - q.motionZ) < ALIKE_SPEED;
    }

    void arrived(PlanSearch.Given route) {
        Splice splice = Splice.of(keys, yaws, route);
        if (splice != null) {
            synchronized (this) {
                splices.add(splice);
            }
            if (!wide(splice)) {
                beside();
            }
            for (int i = 0; i < REGROUPS && !stopped.getAsBoolean(); i++) {
                List<Splice> used;
                synchronized (this) {
                    used = together(true);
                }
                PlanSearch.Given way = rows(used);
                if (way.keys.length >= told() || offered(way) || way.keys.length >= offers.ticks() || used.size() < 2) {
                    break;
                }
                keepApart(used);
            }
        }
        if (route.keys.length < told()) {
            offered(route);
        }
    }

    void given(PlanSearch.Given route) {
        synchronized (this) {
            told = Math.min(told, route.keys.length);
        }
        arrived(route);
    }

    private boolean offered(PlanSearch.Given way) {
        boolean shorter = offers.offer(way.keys, way.yaws);
        if (shorter) {
            gained(way.keys.length);
        }
        return shorter;
    }

    private void keepApart(List<Splice> used) {
        FastPlayer p = states[0].copy();
        Movement189 movement = Movement189.on(worlds.apply(0));
        int tick = 0;
        int old = 0;
        int off = 0;
        for (boolean fits = true; fits && off < used.size(); off += fits ? 1 : 0) {
            Splice s = used.get(off);
            tick = play(movement, p, tick, keys, yaws, old, s.from);
            tick = play(movement, p, tick, s.keys, s.yaws, 0, s.keys.length);
            old = s.to;
            fits = near(p, states[s.to], SAME_STATE);
        }
        off = Math.min(off, used.size() - 1);
        Splice s = used.get(off);
        FastPlayer alone = states[s.from].copy();
        play(movement, alone, s.from, s.keys, s.yaws, 0, s.keys.length);
        int with = near(alone, states[s.to], SAME_STATE) && off > 0 || off == used.size() - 1 ? off - 1 : off;
        synchronized (this) {
            s.ends |= !near(alone, states[s.to], OTHER_STATE);
            unfit.add(Arrays.asList(used.get(with), used.get(with + 1)));
            say(String.format(Locale.ROOT, "%d to %d does not fit %d to %d%s", used.get(with + 1).from, used.get(with + 1).to, used.get(with).from, used.get(with).to, s.ends ? ", only ends" : ""));
        }
    }

    private int play(Movement189 movement, FastPlayer p, int tick, int[] pressed, float[] turned, int from, int to) {
        for (int t = from; t < to; t++) {
            movement.world(worlds.apply(tick + t - from));
            p.yaw = turned[t];
            movement.tick(p, pressed[t]);
        }
        return tick + to - from;
    }

    private static boolean near(FastPlayer p, FastPlayer q, double most) {
        return p.onGround == q.onGround && Math.abs(p.posY - q.posY) < most && Math.abs(p.motionY - q.motionY) < most
                && Far.of(p.posX - q.posX, p.posZ - q.posZ) < most && Far.of(p.motionX - q.motionX, p.motionZ - q.motionZ) < most;
    }

    private synchronized int told() {
        return told;
    }

    private synchronized void gained(int ticks) {
        told = Math.min(told, ticks);
        note.append(" -> ").append(ticks);
    }

    private boolean wide(Splice s) {
        return 2 * (s.to - s.from) > keys.length;
    }

    private void beside() {
        List<Splice> used;
        PlanSearch.Given way;
        synchronized (this) {
            used = together(false);
            way = rows(used);
            if (way.keys.length >= besideTicks || way.keys.length < told) {
                return;
            }
            besideTicks = way.keys.length;
        }
        if (!offers.beside(way.keys, way.yaws)) {
            synchronized (this) {
                besideTicks = Integer.MAX_VALUE;
            }
            if (used.size() > 1) {
                keepApart(used);
            }
        }
    }

    private List<Splice> together(boolean all) {
        splices.sort((a, b) -> Integer.compare(a.to, b.to));
        Arrays.fill(saved, 0);
        Splice last = null;
        for (int i = 0; i < splices.size(); i++) {
            Splice s = splices.get(i);
            if (!all && wide(s)) {
                continue;
            }
            s.before = null;
            s.sum = s.saved();
            for (int k = 0; k < i && splices.get(k).to <= s.from; k++) {
                Splice p = splices.get(k);
                if ((all || !wide(p)) && !p.ends && p.sum + s.saved() > s.sum && !unfit.contains(Arrays.asList(p, s))) {
                    s.sum = p.sum + s.saved();
                    s.before = p;
                }
            }
            last = last == null || s.sum > last.sum ? s : last;
            int since = s.ends ? keys.length : s.to;
            saved[since] = Math.max(saved[since], s.sum);
        }
        for (int t = 1; t <= keys.length; t++) {
            saved[t] = Math.max(saved[t], saved[t - 1]);
        }
        List<Splice> used = new ArrayList<Splice>();
        for (Splice s = last; s != null; s = s.before) {
            used.add(0, s);
        }
        return used;
    }

    private PlanSearch.Given rows(List<Splice> used) {
        int gain = 0;
        for (Splice s : used) {
            gain += s.saved();
        }
        int[] allKeys = new int[keys.length - gain];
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

    private RouteGoal goal(int to, boolean deep) {
        RouteGoal whole = to == keys.length ? goal : landing.apply(to);
        int next = to == keys.length || !deep ? -1 : marks.indexOf(to) + 1;
        if (next <= 0 || next >= marks.size()) {
            return whole;
        }
        FastPlayer there = states[to];
        FastPlayer on = states[marks.get(next)];
        AABB top = whole.region();
        double x = on.posX - there.posX;
        double z = on.posZ - there.posZ;
        double least = DEEP_SIDE * Far.of(x, z);
        return new RouteChainSeams.Landing(new AABB(
                new Vec3dCore(x > least ? Math.max(top.min.x, there.posX - DEEP) : top.min.x, top.min.y, z > least ? Math.max(top.min.z, there.posZ - DEEP) : top.min.z),
                new Vec3dCore(x < -least ? Math.min(top.max.x, there.posX + DEEP) : top.max.x, top.max.y, z < -least ? Math.min(top.max.z, there.posZ + DEEP) : top.max.z)));
    }

    private List<PlanSearch.Given> search(Arrival a, PlanSearch.Given rest, int reached, int j) {
        boolean own = a.free(j, a.look);
        double most = Math.pow(MORE_PATIENCE, a.level()) * PATIENCE[a.turn] * (rest == null ? MOST : MOST_WITH_REST);
        if (LED_FIRST) {
            if (!a.briefly() || a.look >= SLOW_LOOK) {
                return search(a, rest, reached, j, own && a.look % 2 == 1, most);
            }
            boolean ahead = j == a.aim(a.turn);
            double led = a.old() ? QUICK : ahead ? QUICK_AHEAD : most;
            double free = a.onto >= 0 ? LOOSE_QUICK : a.old() ? QUICK : ahead && own ? FREE_AHEAD : 0.0;
            boolean freeFirst = FREE_FIRST && a.old() && own;
            a.shares = own && free > 0.0;
            List<PlanSearch.Given> ways = new ArrayList<PlanSearch.Given>();
            if (freeFirst && a.onto < 0 && DEEP > 0.0 && marks.get(j) < keys.length) {
                a.deep = true;
                ways = search(a, rest, reached, j, true, Math.min(most, free));
                a.deep = false;
                a.mapped = null;
            }
            ways = freeFirst && ways.isEmpty() ? search(a, rest, reached, j, true, Math.min(most, free)) : ways;
            ways = ways.isEmpty() && a.onto < 0 && (LED_TOO || !freeFirst) ? search(a, rest, reached, j, false, Math.min(most, led)) : ways;
            ways = ways.isEmpty() && own && free > 0.0 && !freeFirst ? search(a, rest, reached, j, true, Math.min(most, free)) : ways;
            a.shares = false;
            a.mapped = null;
            return ways;
        }
        List<PlanSearch.Given> ways = search(a, rest, reached, j, own, most);
        return ways.isEmpty() && own ? search(a, rest, reached, j, false, most) : ways;
    }

    private List<PlanSearch.Given> search(Arrival a, PlanSearch.Given rest, int reached, int j, boolean own, double longest) {
        final List<PlanSearch.Given> ways = new ArrayList<PlanSearch.Given>();
        int to = a.to(j);
        int begins = a.keys.length;
        PlanSearch.Config c = new PlanSearch.Config();
        c.threads = 1;
        c.maxWork = Long.MAX_VALUE;
        boolean old = a.old() && (rest == null || rest == a.rest);
        boolean staged = old && own && !a.deep && to - begins <= WIDE_ORDERS;
        if (staged && a.stagedTo != to) {
            a.stagedTo = to;
            a.stage = 0;
            a.closed = 0;
        }
        c.maxTicks = to - begins + (old ? -1 : SPARE);
        c.mapTicks = Math.min(c.maxTicks + AHEAD, WindowRollout.MAX_TICKS);
        c.maxTicks -= staged ? a.closed : 0;
        List<Object> place = old ? asked(a.at, begins, to, own, a.look) : null;
        if (old && a.deep) {
            AABB region = goal(to, true).region();
            for (double side : new double[]{region.min.x, region.max.x, region.min.z, region.max.z}) {
                place.add(Math.round(side * CELL));
            }
        }
        if (c.maxTicks <= 0 || stopped.getAsBoolean()) {
            return ways;
        }
        List<Object> ends = old ? new ArrayList<Object>(place) : null;
        if (old) {
            ends.set(ASKED_LOOK, SETTLED);
            ends.set(ASKED_PATIENCE, 0.0);
            if (asked.settled(ends)) {
                a.exhausted(own && !a.deep, own);
                return ways;
            }
        }
        List<Object> all = ends;
        boolean late = staged && a.stage < LATE.length && to - begins - 1 > LATE[a.stage] && a.level() < LATE_LOOKS;
        if (late) {
            c.leastTicks = to - begins - LATE[a.stage];
            ends = new ArrayList<Object>(all);
            ends.add(c.leastTicks);
            if (asked.settled(ends)) {
                a.closed = LATE[a.stage++];
                return search(a, rest, reached, j, true, longest);
            }
            place.add(c.leastTicks);
        }
        if (old) {
            if (!asked.unknown(place)) {
                return ways;
            }
        }
        boolean guided = !own || !old || to - begins > WIDE_ORDERS || GUIDED_LOOKS > a.look;
        if (rest != null && guided) {
            c.given.add(j > reached ? rest.then(part(marks.get(reached), to, states[marks.get(reached)])) : rest);
        }
        for (Integer from = guided ? a.passed : null; from != null; from = a.passed < to ? hopsBefore.get(from) : null) {
            c.given.add(part(from, to, states[from]));
        }
        int away = rest == null || rest == a.rest && j > reached ? (int) Math.ceil(a.behind) : 0;
        c.expected = old ? to - begins - 1 : away + (rest == null || j <= reached ? to - a.passed : rest.keys.length + to - marks.get(reached));
        if (!own) {
            c.leastTicks = Math.max(1, c.expected - (old ? OLD_DEEPEST : DEEPEST));
        }
        if (c.leastTicks > WindowRollout.MAX_TICKS) {
            return ways;
        }
        c.ownOrders = own;
        c.whole = own;
        c.waterBeside = own;
        int kind = own ? 1 : 0;
        Look look = old ? asked.goesOn(ends) : a.paused[kind];
        if (look == null || !old && (look.to != to || look.rest != rest)) {
            look = new Look(to, rest, stopped);
        } else {
            a.paused[kind] = null;
            look.search.shorterThan(c.maxTicks + 1);
        }
        look.goesOn(longest);
        c.pauses = PAUSED > 0;
        c.knownShare = KNOWN_WINDOWS && old ? KNOWN_SHARE : c.knownShare;
        c.knownGiven = KNOWN_WINDOWS && KNOWN_ARRIVALS;
        c.cancelled = look;
        c.onRoute = look;
        double drawing = 0.0;
        if (look.search == null && !PlanMedium.holds(a.at)) {
            c.mapped = a.mapped;
            look.drawer = a.mapped != null ? a.drawer : new Drawer();
            look.drawer.now = look;
            if (c.mapped == null) {
                look.draws = true;
                c.cancelled = look.drawer;
                c.mapped = PlanSearch.mapped(worlds.apply(begins), later.apply(begins), a.at.copy(), goal(to, a.deep), c);
                c.cancelled = look;
                look.draws = false;
            }
            a.mapped = a.shares ? c.mapped : null;
            a.drawer = look.drawer;
            drawing = look.busy();
            if (c.mapped == null) {
                asked.told(kind(a, own, to - begins), drawing, 0.0);
                if (!stopped.getAsBoolean() && j == a.aim(a.turn)) {
                    a.exhausted(own && !a.deep, own);
                    if (old) {
                        asked.unknown(all);
                    }
                }
                return ways;
            }
            look.map = c.mapped;
            look.goesOn(longest);
        }
        if (look.search == null) {
            look.search = new PlanSearch(worlds.apply(begins), later.apply(begins), a.at.copy(), goal(to, a.deep), c);
            if (KNOWN_WINDOWS && old && own) {
                PlanSearch.Given known = part(begins, to, a.at);
                look.search.offer(known.keys, known.yaws);
            }
        }
        if (look.drawer != null) {
            look.drawer.now = look;
        }
        long before = look.search.work();
        PlanSearch.Result hit = PAUSED > 0 ? look.search.slice(Math.max(1L, (long) (WORK * longest) - before)) : look.search.run();
        look.worked = look.search.work();
        synchronized (this) {
            work += look.search.work() - before;
        }
        asked.told(kind(a, own, to - begins), drawing + look.busy(), hit.keys == null || hit.keys.length > to - begins ? 0.0 : BY_ROOM && old ? to - begins - hit.keys.length : 1.0);
        say(String.format(Locale.ROOT, "%d/%d possible %d (%d to %d%s%s%s%s in %.1f s of %.1f)", begins, a.passed, hit.firstPossibleTick, hit.keys == null ? 0 : hit.keys.length, to - begins, a.deep ? " deep" : own ? "" : " led", rest == null ? "" : " rest " + rest.keys.length, before > 0L ? " again" : "", look.cut ? " cut" : "", look.last, look.seconds()));
        if (!a.deep && j == a.aim(a.turn) && hit.firstPossibleTick > 0) {
            rated(a, to, hit.firstPossibleTick);
        }
        boolean over = !look.cut && !stopped.getAsBoolean() && (PAUSED <= 0 || look.search.idle());
        if (over && late && c.leastTicks > hit.firstPossibleTick) {
            asked.unknown(ends);
            a.closed = LATE[a.stage++];
            double left = longest - look.worked / WORK;
            if (WORK > 0.0 && left > LEAST_REST * longest) {
                PlanForward shared = a.mapped;
                a.mapped = look.map;
                a.drawer = look.drawer;
                List<PlanSearch.Given> shorter = search(a, rest, reached, j, true, left);
                a.mapped = shared;
                if (hit.keys == null || !shorter.isEmpty()) {
                    return shorter;
                }
            }
        }
        if (hit.keys == null) {
            if (over && late && c.leastTicks > hit.firstPossibleTick) {
                return new ArrayList<PlanSearch.Given>();
            }
            if (over && j == a.aim(a.turn)) {
                a.exhausted(own && !a.deep, own);
                if (old) {
                    asked.unknown(all);
                }
            } else if (!over && j == a.aim(a.turn) && PAUSED > 0 && !look.cut && !stopped.getAsBoolean()) {
                int most = offers.full() ? 0 : PAUSED;
                if (old) {
                    asked.pauses(ends, look, most);
                } else if (pausing() < most) {
                    a.paused[kind] = look;
                }
            }
            return new ArrayList<PlanSearch.Given>();
        }
        List<PlanSearch.Given> kept = new ArrayList<PlanSearch.Given>();
        kept.add(new PlanSearch.Given(hit.keys, hit.yaws));
        for (PlanSearch.Given way : look.ways) {
            if (kept.size() < KEPT_WAYS && way.keys.length > hit.keys.length && way.keys.length <= hit.keys.length + WORSE_WAY) {
                kept.add(way);
            } else if (ALL_WAYS && way.keys.length > hit.keys.length) {
                offers.hop(together(a.keys, way.keys), together(a.yaws, way.yaws));
            }
        }
        return kept;
    }

    private static int[] steps(String text) {
        String[] parts = text.split(",");
        int[] out = new int[parts.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = Integer.parseInt(parts[i].trim());
        }
        return out;
    }

    private static final class Drawer implements BooleanSupplier {
        private volatile Look now;

        @Override
        public boolean getAsBoolean() {
            return now.getAsBoolean();
        }
    }

    private static int kind(Arrival a, boolean own, int span) {
        int first = (a.old() ? 4 : 0) + (own ? 2 : 0) + (span > LONG_SPAN ? 1 : 0);
        if (a.onto >= 0) {
            first = KINDS / 2 - 1;
        } else if (BY_ROOM && a.old()) {
            first = 4 + (own ? 3 : 0) + (a.room() < TIGHT_ROOM ? 0 : a.room() <= WIDEST_ROOM ? 1 : 2);
        }
        return a.look >= SLOW_LOOK ? KINDS / 2 + first : first;
    }

    private List<Object> asked(FastPlayer at, int from, int to, boolean own, int look) {
        boolean anyLength = SAME_GOAL && own;
        List<Object> out = new ArrayList<Object>(Arrays.<Object>asList(anyLength ? 0 : to - from, own, look, Math.pow(MORE_PATIENCE, look / 2)));
        if (anyLength) {
            AABB region = (to == keys.length ? goal : landing.apply(to)).region();
            for (double v : new double[]{region.min.x, region.min.y, region.min.z, region.max.x, region.max.y, region.max.z}) {
                out.add(Math.round(v * CELL));
            }
        }
        for (FastPlayer p : anyLength ? new FastPlayer[]{at} : new FastPlayer[]{at, states[to]}) {
            for (double v : new double[]{p.posX, p.posY, p.posZ, p.motionX, p.motionZ}) {
                out.add(Math.round(v * CELL));
            }
        }
        FastWorld before = null;
        for (int t = from; t < to; t++) {
            FastWorld now = worlds.apply(t);
            if (now != before) {
                out.add(t - from);
                out.add(now);
            }
            before = now;
        }
        return out;
    }

    private synchronized void rated(Arrival a, int to, int least) {
        if (a.old()) {
            quickest.put(a.passed * (keys.length + 1) + to, least);
        }
        a.longest = to - a.passed;
        a.least = least;
        Integer from = quickest.get(a.passed * (keys.length + 1) + to);
        a.slower = from == null || a.old() ? 0.0 : Math.max(0.0, least - from - a.behind);
    }

    private synchronized int pausing() {
        int pausing = 0;
        for (Arrival a : open) {
            for (Look look : a.paused) {
                pausing += look == null ? 0 : 1;
            }
        }
        return pausing;
    }

    private static final class Look implements BooleanSupplier, BiConsumer<int[], float[]> {
        final int to;
        final PlanSearch.Given rest;
        final BooleanSupplier stopped;
        final List<PlanSearch.Given> ways = new ArrayList<PlanSearch.Given>();
        PlanSearch search;
        volatile boolean cut;
        volatile boolean draws;
        Drawer drawer;
        PlanForward map;
        volatile double last = Double.NaN;
        volatile double lastWork;
        long worked;
        double longest;
        long began;
        long beganCpu;

        Look(int to, PlanSearch.Given rest, BooleanSupplier stopped) {
            this.stopped = stopped;
            this.rest = rest;
            this.to = to;
        }

        void goesOn(double longest) {
            this.longest = longest;
            this.began = System.nanoTime();
            this.beganCpu = RowsReturn.cpu();
        }

        double seconds() {
            return (System.nanoTime() - began) / SECOND;
        }

        private double busy() {
            return (RowsReturn.cpu() - beganCpu) / SECOND;
        }

        @Override
        public boolean getAsBoolean() {
            if (draws) {
                return stopped.getAsBoolean();
            }
            boolean none = Double.isNaN(last);
            double limit = none ? longest : last + QUIET_SHARE * last + QUIET;
            double mostWork = none ? (PAUSED > 0 ? OVERRUN : 1.0) * WORK * longest : lastWork + QUIET_SHARE * lastWork + QUIET * WORK;
            double since = seconds();
            cut |= WORK > 0.0 && search != null && search.work() > mostWork || since > SLOWER * limit && (since > WAITS * SLOWER * limit || busy() > SLOWER * limit);
            return stopped.getAsBoolean() || cut;
        }

        @Override
        public void accept(int[] k, float[] y) {
            last = WAITS > 1.0 ? busy() : seconds();
            lastWork = search.work();
            ways.add(0, new PlanSearch.Given(k, y));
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

    private final class Passed {
        final FastPlayer at;
        final int ticks;
        final int root;
        final double lead;

        Passed(Arrival a) {
            this.at = a.at;
            this.ticks = a.keys.length;
            this.root = a.root;
            this.lead = a.lead - a.behind;
        }

        double whole() {
            return saved[root] + lead;
        }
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
        final int look;
        final FastPlayer end;
        final double behind;
        int longest;
        double least;
        double slower;
        boolean ledDone;
        boolean ownDone;
        int stagedTo;
        int stage;
        int closed;
        Drawer drawer;
        boolean shares;
        boolean deep;
        int onto = -1;
        int until;
        PlanForward mapped;
        final Look[] paused = new Look[2];
        boolean met;
        boolean alone;
        int flown;

        Arrival(FastPlayer at, int passed, int next, int[] keys, float[] yaws, PlanSearch.Given rest, FastPlayer end, int reached, int root, int turn, int look) {
            this.at = at;
            this.passed = passed;
            this.next = next;
            this.keys = keys;
            this.yaws = yaws;
            this.rest = rest;
            this.reached = reached;
            this.root = root;
            this.turn = turn;
            this.look = look;
            this.end = end;
            int on = rest == null ? next : reached + 1;
            FastPlayer there = states[rest == null ? passed : marks.get(reached)];
            this.behind = REAL_LEAD && on < marks.size() ? Math.max(0.0, Math.max(away(end, marks.get(on)) - away(there, marks.get(on)), detour(end, there))) : 0.0;
            this.lead = rest == null ? passed - keys.length : marks.get(reached) - keys.length - rest.keys.length;
            int to = marks.get(Math.min(Math.min(next + LOOK, marks.size()) - 1, FALLS ? aim(turn) : marks.size()));
            this.longest = to - passed;
            this.least = least(passed, to);
        }

        private double away(FastPlayer p, int mark) {
            return Far.of(states[mark].posX - p.posX, states[mark].posZ - p.posZ) / RUN;
        }

        private double detour(FastPlayer p, FastPlayer there) {
            double more = p == there ? 0.0 : places.left(p) - places.left(there) - DETOUR;
            return more > 0.0 && more < keys.length + FAR ? more : 0.0;
        }

        boolean old() {
            return keys.length == passed;
        }

        int aim(int turn) {
            if (onto >= 0) {
                return onto;
            }
            if (alone) {
                return next;
            }
            int j = Math.min(next + LOOK, marks.size()) - 1;
            while (j + 1 < marks.size() && span(j + 1) <= REACH[turn]) {
                j++;
            }
            while (j > next && span(j) - fallen(j) > (turn == 0 ? AT_FIRST : LONGEST)) {
                j--;
            }
            return rest == null ? j : Math.max(j, reached);
        }

        Arrival further() {
            if (onto >= 0) {
                return null;
            }
            for (int t = turn + 1; t < REACH.length; t++) {
                if (aim(t) != aim(turn)) {
                    Arrival further = new Arrival(at, passed, next, keys, yaws, rest, end, reached, root, t, 0);
                    further.flown = flown;
                    return further;
                }
            }
            return null;
        }

        double whole() {
            return saved[root] + lead - behind - slower;
        }

        double gain() {
            return whole() - saved[rest == null ? passed : marks.get(reached)];
        }

        double rank() {
            boolean own = look == 0 ? old() && free(aim(turn), 0) : look % 2 == 1;
            double wished = old() && WISHED > 0.0 && wished(passed, to(aim(turn))) ? WISHED : 0.0;
            return order() + cover() - wished + (YIELD > 0.0 ? asked.dearer(kind(this, own, span(aim(turn)))) : 0.0);
        }

        private double cover() {
            if (onto < 0) {
                return 0.0;
            }
            int sum = 0;
            for (int t = passed; t < until; t++) {
                sum += covered[t];
            }
            return COVERED * sum / (until - passed);
        }

        private double order() {
            double room = room();
            if (old() && look >= SLOW_LOOK) {
                return turn * TURN + (SLOW_LOOK + level()) * AGAIN + look % 2 * OWN_LATER - gain() + ROOM * tight(room);
            }
            return (old() && look == 0 && (turn == 0 || WIDE_AT_FIRST) && (!FREE_ONLY || free(aim(turn), 0)) ? turn == 0 ? -OLD_FIRST : -OLD_FIRST / 2.0 : 0.0) + visits[next] * VISIT + turn * (old() ? TURN : TURN_AHEAD) + (briefly() && look > 0 ? look - 1 : look) * AGAIN - gain() - HOPE * (BEST_ROOM > 0.0 && old() ? BEST_ROOM - Math.abs(room - BEST_ROOM) : room);
        }

        private double tight(double room) {
            double from = Math.max(LEAST_ROOM, room);
            return BEST_ROOM > 0.0 ? (Math.abs(Math.log(from / BEST_ROOM)) - Math.log(BEST_ROOM / USUAL_ROOM)) / Math.log(2.0) : Math.log(USUAL_ROOM / from) / Math.log(2.0);
        }

        private double room() {
            return longest - least;
        }

        boolean free(int j, int look) {
            boolean wide = old() && (look == 0 ? WIDE_AT_FIRST : room() >= WIDE_ROOM);
            return onto >= 0 || span(j) - fallen(j) <= (old() && j == next ? Math.max(WIDE_ORDERS, NEXT_ORDERS) : wide ? WIDE_ORDERS : OWN_ORDERS);
        }

        boolean briefly() {
            return brief(this) > 0.0;
        }

        int level() {
            return Math.max(0, look / 2 - (briefly() ? 1 : 0));
        }

        boolean repeats() {
            return look >= SLOW_LOOK && (old() || level() > 0);
        }

        FastPlayer end(PlanSearch.Given way) {
            FastPlayer p = at.copy();
            play(Movement189.on(worlds.apply(keys.length)), p, keys.length, way.keys, way.yaws, 0, way.keys.length);
            return p;
        }

        void exhausted(boolean free, boolean own) {
            ledDone |= !own;
            ownDone |= free;
        }

        int to(int j) {
            return j == onto ? until : marks.get(j);
        }

        private int fallen(int j) {
            return span(j) <= LOOSE_SPAN ? Math.max(0, fallen[to(j)] - fallen[rest == null || old() ? passed : marks.get(reached)]) : 0;
        }

        int span(int j) {
            return rest == null || j <= reached ? to(j) - passed : rest.keys.length + marks.get(j) - marks.get(reached);
        }
    }

    static final class Splice {
        final int from;
        final int to;
        final int[] keys;
        final float[] yaws;
        boolean ends;
        int sum;
        Splice before;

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
