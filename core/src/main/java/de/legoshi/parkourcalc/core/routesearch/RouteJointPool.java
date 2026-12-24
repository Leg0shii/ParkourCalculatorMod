package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.Far;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.MovementRules;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;

final class RouteJointPool {

    int betweens;
    int nudges;
    int nudgeLands;
    private static final int NUDGES = Integer.getInteger("pkc.route.jointNudges", 24);
    private static final int NUDGE_BACK = 12;
    private static final double NUDGE = 1.0e-4;
    private static final double NUDGE_UNDER = 3.0e-4;
    int masked;
    private static final int MASKS = Integer.getInteger("pkc.route.jointMasks", 8);
    private static final int BACKS = Integer.getInteger("pkc.route.jointBacks", 4);
    private static final int MASK_TICKS = Integer.getInteger("pkc.route.jointMaskTicks", 80);
    private static final int BACK_TICKS = 12;
    private static final double BACK_WIDE = 0.02;
    private static final boolean BETWEEN = !"false".equals(System.getProperty("pkc.route.jointBetween"));
    private static final boolean LINKS = Boolean.getBoolean("pkc.route.jointLinks");
    int links;
    private static final int SAME_CLIMBS = Integer.getInteger("pkc.route.jointSameClimbs", 0);
    private static final double[] PRICES = prices(System.getProperty("pkc.route.jointPrices", "9,30"));
    private static final boolean STEPPED = !"false".equals(System.getProperty("pkc.route.jointStepped"));
    private static final boolean HELD = !"false".equals(System.getProperty("pkc.route.jointHeld"));
    private static final boolean SOFTER = !"false".equals(System.getProperty("pkc.route.jointSofter"));
    private static final boolean LIFTS = Boolean.getBoolean("pkc.route.jointLifts");
    private long lookSum;
    private final Object picking = new Object();
    private int seenCuts;
    final int[] widths = new int[9];
    private static final boolean FAMILIES = !"false".equals(System.getProperty("pkc.route.jointFamilies"));
    private static final boolean SPLITS = !"false".equals(System.getProperty("pkc.route.jointSplits"));
    private static final boolean STRETCHED = !"false".equals(System.getProperty("pkc.route.jointStretched"));
    private static final int FAMILY_LOOKS = 3;
    private static final double FAR_OFF = Double.parseDouble(System.getProperty("pkc.route.jointFarOff", "0.01"));
    int families;
    private final List<Row> landed = new ArrayList<Row>();
    private static final double KIN = Double.parseDouble(System.getProperty("pkc.route.jointKin", "0"));
    private static final double MOST_KIN = 4.0;
    private final Map<Long, int[]> kin = new ConcurrentHashMap<Long, int[]>();
    boolean hops = Boolean.getBoolean("pkc.route.jointHops");
    boolean catches = !"false".equals(System.getProperty("pkc.route.jointCatches"));
    boolean roofs = !"false".equals(System.getProperty("pkc.route.jointRoofs"));
    static final double CLEAN = 1.0e-10;
    static final double ENOUGH = 1.0e-13;
    static double hopeless = 0.02;
    static double leaning = Double.parseDouble(System.getProperty("pkc.route.jointLeaning", "5.0e-3"));
    static final int SPREADS = 25;
    static final int LEANS = 3;
    private static final int FIXES = 12;
    private static final int MORE = Integer.getInteger("pkc.route.jointMore", 12);
    private static final double SAME_PLACE = 2.5;
    private static final int MOST_BESIDE = Integer.getInteger("pkc.route.jointMostBeside", 6);
    private static final boolean RUNS = !"false".equals(System.getProperty("pkc.route.jointRuns"));
    private static final double ODD = Double.parseDouble(System.getProperty("pkc.route.jointOdd", "3"));
    private static final int LEAST_HOP = 9;
    private static final boolean ONCE = !"false".equals(System.getProperty("pkc.route.jointOnce"));
    private static final boolean LEAPS = !"false".equals(System.getProperty("pkc.route.jointLeaps"));
    private static final boolean HALVES = !"false".equals(System.getProperty("pkc.route.jointHalves"));
    private static final int STUCK = Integer.getInteger("pkc.route.jointStuck", 2);
    private static final int SUSPECTS = Integer.getInteger("pkc.route.jointSuspects", 2);
    private static final int REPEATS = Integer.getInteger("pkc.route.jointRepeats", 5);
    private static final double SAME_HEIGHT = 1.0e-6;
    private static final int AHEAD = 2;
    private static final double HIGHEST = 1.3;
    private static final double APART = 1.0;
    private static final double FARTHEST = 12.0;
    static final int NEVER = 1 << 20;

    static final class Node {
        final int id;
        final double height;
        final boolean springs;
        final double x;
        final double z;
        final RouteJointScript.Step run;
        final List<Leg> out = new CopyOnWriteArrayList<Leg>();
        int highest = 1;
        int soonest = NEVER;
        int rest = NEVER;
        int visited;

        Node(int id, double height, boolean springs, double x, double z, RouteJointScript.Step run) {
            this.id = id;
            this.height = height;
            this.springs = springs;
            this.x = x;
            this.z = z;
            this.run = run;
        }
    }

    static final class Leg {
        final int id;
        final Node from;
        final Node to;
        final RouteJointScript.Step[] steps;
        final double[][] path;
        final double[][] thrust;
        final int like;
        boolean varied;
        volatile boolean odd;
        final List<double[][][]> shapes = new CopyOnWriteArrayList<double[][][]>();
        final List<RouteJointPlan.Choice> lessons = new CopyOnWriteArrayList<RouteJointPlan.Choice>();
        private RouteJointScript.Step[] walked;
        int place;
        int[] least = new int[4];
        double rest;
        int ticks;

        Leg(int id, int like, Node from, Node to, RouteJointScript.Step[] steps, double[][] path, double[][] thrust) {
            this.id = id;
            this.like = like;
            this.from = from;
            this.to = to;
            this.steps = steps;
            this.path = path;
            this.thrust = thrust;
            shapes.add(new double[][][]{path, thrust});
        }

        RouteJointScript.Step[] walked(FastPlayer start) {
            if (walked == null) {
                walked = RouteJointScript.paced(start, steps, true);
            }
            return walked;
        }

        boolean shape(double[][] otherPath, double[][] otherThrust) {
            if (shapes.size() >= MOST_SHAPES) {
                return false;
            }
            for (double[][][] had : shapes) {
                double far = 0.0;
                for (int t = 0; t < otherPath.length; t++) {
                    far = Math.max(far, Far.of(otherPath[t][0] - had[0][t][0], otherPath[t][1] - had[0][t][1]));
                }
                if (far < OTHER_SHAPE) {
                    return false;
                }
            }
            shapes.add(new double[][][]{otherPath, otherThrust});
            return true;
        }
    }

    static final class Row {
        boolean beside;
        final Leg[] legs;
        final int[] counts;
        final int offset;
        RouteJointCut claim;

        Row(Leg[] legs, int[] counts) {
            this(legs, counts, 0);
        }

        private Row(Leg[] legs, int[] counts, int offset) {
            this.legs = legs;
            this.counts = counts;
            this.offset = offset;
        }

        Row part(int a, int b) {
            int sum = 0;
            for (int i = 0; i < a; i++) {
                sum += legs[i].steps.length + counts[i] - 1;
            }
            return new Row(Arrays.copyOfRange(legs, a, b + 1), Arrays.copyOfRange(counts, a, b), sum);
        }

        int ticks() {
            int sum = 0;
            for (Leg leg : legs) {
                sum += leg.steps.length;
            }
            for (int c : counts) {
                sum += c - 1;
            }
            return sum;
        }

        @Override
        public String toString() {
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < legs.length; i++) {
                out.append(i == 0 ? "" : " " + counts[i - 1] + " ").append('#').append(legs[i].id).append(':').append(legs[i].steps.length);
            }
            return out.toString();
        }
    }

    final FastWorld world;
    final FastWorld[] worlds;
    final FastPlayer start;
    private final double[] goal;
    final Node source = new Node(0, 0.0, false, 0.0, 0.0, null);
    final Node sink = new Node(1, 0.0, false, 0.0, 0.0, null);
    private final List<Node> nodes = new ArrayList<Node>();
    private final Map<String, Leg> known = new HashMap<String, Leg>();
    private final List<RouteJointCut> firstCuts = new ArrayList<RouteJointCut>();
    private final List<RouteJointCut> thinCuts = new ArrayList<RouteJointCut>();
    private List<RouteJointCut> cuts = firstCuts;
    private boolean thin;
    private final Map<List<Integer>, List<int[]>> open = new HashMap<List<Integer>, List<int[]>>();
    final Map<List<Integer>, double[][][]> ground = new ConcurrentHashMap<List<Integer>, double[][][]>();
    private final List<Leg> byId = new ArrayList<Leg>();
    private int asked;
    private static final int NEAR_EACH = Integer.getInteger("pkc.route.jointNearEach", 2);
    volatile Row near;
    private static final int STRIDE_MOST = Integer.getInteger("pkc.route.jointStride", 32);
    private static final int STRIDE_TRIES = Integer.getInteger("pkc.route.jointStrideTries", 3);
    private int stride = 1;
    private int strideMisses;
    int nearAsked;
    int askedAgain;
    int shaken;
    int putOff;
    private final List<Row> hopped = new ArrayList<Row>();
    private final Map<String, int[][]> repeated = new HashMap<String, int[][]>();
    int level;
    boolean looking;
    private int visit;
    private final ThreadLocal<Boolean> exact = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private final ThreadLocal<RouteJointPlan> refused = new ThreadLocal<RouteJointPlan>();
    final RouteJointLift lift = new RouteJointLift(this);
    private final List<RouteJointCut> taken = new ArrayList<RouteJointCut>();
    int cutCount;
    int freshTried;
    int freshKept;
    int catchTried;
    int catchKept;
    private final Set<PlanKey> tried = new HashSet<PlanKey>();
    final AtomicLong wholeNanos = new AtomicLong();
    final AtomicLong freshNanos = new AtomicLong();
    final AtomicLong learnNanos = new AtomicLong();
    final AtomicLong varyNanos = new AtomicLong();
    long solves;
    long windows;
    long fixes;
    BooleanSupplier over = () -> false;

    RouteJointPool(FastWorld world, FastWorld[] worlds, FastPlayer start, double[] goal) {
        this.world = world;
        this.worlds = worlds;
        this.start = start.copy();
        this.goal = goal;
        nodes.add(source);
        nodes.add(sink);
    }

    private static double[] prices(String told) {
        String[] parts = told.isEmpty() ? new String[0] : told.split(",");
        double[] out = new double[parts.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = Double.parseDouble(parts[i]);
        }
        return out;
    }

    String pass() {
        return thin ? "thin " : "first ";
    }

    boolean exact() {
        return exact.get();
    }

    void exact(boolean to) {
        exact.set(to);
    }

    long lookSum() {
        return lookSum;
    }

    int legs() {
        return known.size();
    }

    int nodes() {
        return nodes.size();
    }

    boolean add(int[] keys, float[] yaws, boolean arrives) {
        return row(keys, yaws, arrives) != null;
    }

    Predicate<FastPlayer> reached = p -> true;

    synchronized Row row(int[] keys, float[] yaws, boolean arrives) {
        RouteJointScript s = new RouteJointScript(world, worlds, start, keys, yaws);
        if (!s.whole || s.stays.isEmpty() || !arrives && s.last == null || arrives && !reached.test(s.end)) {
            return null;
        }
        int m = s.stays.size();
        Leg[] legs = new Leg[m + 1];
        int[] counts = new int[m];
        Node at = source;
        int from = 0;
        int n = s.steps.length;
        for (int k = 0; k <= m; k++) {
            RouteJointScript.Stay stay = k < m ? s.stays.get(k) : null;
            int to = stay == null ? n : stay.first;
            Node next;
            if (looking && stay != null) {
                Node there = node(at, stay.height, stay.springs, s.path[to][0], s.path[to][1], stay.run);
                if (there.highest < stay.ticks) {
                    System.out.println("LOW " + k + " highest " + there.highest + " of " + stay.ticks);
                }
            }
            if (stay != null) {
                next = node(at, stay.height, stay.springs, s.path[to][0], s.path[to][1], stay.run);
                next.highest = Math.max(next.highest, stay.springs ? 1 : stay.ticks + MORE);
                counts[k] = stay.ticks;
            } else if (arrives) {
                next = sink;
            } else {
                next = node(at, s.last.from, s.last.bounces, s.path[n][0], s.path[n][1], s.last);
                next.highest = Math.max(next.highest, s.last.bounces ? 1 : MORE);
            }
            legs[k] = leg(at, next, s, from, to);
            if (stay != null) {
                from = stay.first + stay.ticks - 1;
            }
            at = next;
        }
        Row row = new Row(legs, counts);
        if (RUNS && !looking) {
            synchronized (hopped) {
                hopped.add(row);
            }
        }
        for (int k = 0; k < m; k++) {
            RouteJointScript.Stay stay = s.stays.get(k);
            List<Integer> key = names(row, k, k + 1);
            if (!ground.containsKey(key)) {
                ground.put(key, new double[][][]{Arrays.copyOfRange(s.path, stay.first, stay.first + stay.ticks), Arrays.copyOfRange(s.thrust, stay.first, stay.first + stay.ticks)});
            }
        }
        exact(true);
        holds(row);
        exact(false);
        if (!looking) {
            landed.add(row);
            wrong(firstCuts, row);
            wrong(thinCuts, row);
        }
        return row;
    }

    synchronized int beside(FastPlayer from, int[] keys, float[] yaws, boolean arrives) {
        RouteJointScript s = new RouteJointScript(world, worlds, from, keys, yaws);
        int m = s.stays.size();
        if (!s.whole || m == 0) {
            return 0;
        }
        Node[] at = new Node[m + 1];
        for (int k = 0; k < m; k++) {
            RouteJointScript.Stay stay = s.stays.get(k);
            at[k] = near(null, stay.height, stay.springs, s.path[stay.first][0], s.path[stay.first][1]);
        }
        at[m] = arrives && reached.test(s.end) ? sink : null;
        int before = legs();
        int last = -1;
        for (int k = 0; k <= m; k++) {
            if (at[k] == null) {
                continue;
            }
            if (last >= 0 && k - last <= MOST_BESIDE && at[k] != at[last] && !reaches(at[k], at[last])) {
                beside(s, last, k, at[last], at[k]);
            }
            last = k;
        }
        return legs() - before;
    }

    private void beside(RouteJointScript s, int a, int b, Node first, Node end) {
        Node at = first;
        for (int k = a; k < b; k++) {
            RouteJointScript.Stay stay = s.stays.get(k);
            at.highest = Math.max(at.highest, at.springs ? 1 : stay.ticks + MORE);
            RouteJointScript.Stay after = k + 1 < b ? s.stays.get(k + 1) : null;
            int to = k + 1 < s.stays.size() ? s.stays.get(k + 1).first : s.steps.length;
            Node next = after == null ? end : node(at, after.height, after.springs, s.path[to][0], s.path[to][1], after.run);
            if (next == at || reaches(next, at)) {
                return;
            }
            leg(at, next, s, stay.first + stay.ticks - 1, to);
            at = next;
        }
    }

    boolean runs() {
        List<Row> rows;
        synchronized (hopped) {
            rows = new ArrayList<Row>(hopped);
            hopped.clear();
        }
        int before = legs();
        for (Row row : rows) {
            runs(row);
        }
        return legs() > before;
    }

    private synchronized void runs(Row row) {
        for (int k = 1; k < row.legs.length - 1; k++) {
            Node from = row.legs[k].from;
            int over = row.counts[k - 1];
            for (int i = k; i < row.legs.length - 1 && flat(from, row.legs[i]); i++) {
                Leg next = row.legs[i + 1];
                over += row.legs[i].steps.length + row.counts[i];
                if (next.to != from && !reaches(next.to, from)) {
                    int had = byId.size();
                    Leg leg = leg(from, next.to, next.steps, next.path, next.thrust, -1);
                    leg.odd |= byId.size() > had;
                    from.highest = Math.max(from.highest, over);
                }
            }
        }
    }

    synchronized boolean chains(Row row) {
        int before = legs();
        int stays = row.counts.length;
        for (int i = 0; i < stays; ) {
            Node a = row.legs[i].to;
            int j = i;
            while (j + 1 < stays && level(a, row.legs[j + 1])) {
                j++;
            }
            if (!a.springs && a.run != null) {
                chain(row, i, j);
            }
            i = j + 1;
        }
        if (LINKS) {
            Set<Node> on = new HashSet<Node>();
            for (int i = 0; i < stays; i++) {
                on.add(row.legs[i].to);
            }
            hop(new ArrayList<Leg>(known.values()), row.ticks(), on);
        }
        return legs() > before;
    }

    private static boolean level(Node from, Leg hop) {
        if (hop.to.springs || hop.to.run == null || from.run == null || from.run.drag != hop.to.run.drag || Math.abs(from.height - hop.to.height) > SAME_HEIGHT) {
            return false;
        }
        for (RouteJointScript.Step s : hop.steps) {
            if (s.wet || s.ladder || s.climbs) {
                return false;
            }
        }
        return true;
    }

    private void chain(Row row, int i, int j) {
        List<double[]> way = new ArrayList<double[]>();
        int ticks = 0;
        for (int k = i; k <= j; k++) {
            double[][][] walked = ground(row.legs[k], row.legs[k + 1]);
            way.add(row.legs[k].path[row.legs[k].steps.length]);
            if (walked != null) {
                way.addAll(Arrays.asList(walked[0]));
            }
            way.add(row.legs[k + 1].path[0]);
            if (k < j) {
                way.addAll(Arrays.asList(row.legs[k + 1].path));
            }
            ticks += row.counts[k] + (k < j ? row.legs[k + 1].steps.length : 0);
        }
        double far = 0.0;
        double[] along = new double[way.size()];
        for (int k = 1; k < along.length; k++) {
            far += Far.of(way.get(k)[0] - way.get(k - 1)[0], way.get(k)[1] - way.get(k - 1)[1]);
            along[k] = far;
        }
        Node at = row.legs[i].to;
        Leg next = row.legs[j + 1];
        for (double s = 0.0; s < far - CHAIN_LEAST; ) {
            double[] from = place(way, along, s);
            double[] to = place(way, along, Math.min(far, s + CHAIN_STEP));
            List<RouteJointCatch.Way> hops = new ArrayList<RouteJointCatch.Way>();
            RouteJointHop.ways(hops, world, at.run, at.height, RouteJointHop.line(from, to), 0);
            if (hops.isEmpty()) {
                s += CHAIN_RUN;
                continue;
            }
            Node c = near(at, at.height, false, to[0], to[1], CHAIN_NEAR);
            if (c == null) {
                c = new Node(nodes.size(), at.height, false, to[0], to[1], at.run);
                nodes.add(c);
            }
            if (c == at || c == next.to || reaches(c, at) || reaches(next.to, c)) {
                return;
            }
            c.highest = Math.max(c.highest, ticks);
            for (RouteJointCatch.Way hop : hops) {
                odd(leg(at, c, hop.steps, hop.path, hop.thrust, -1));
            }
            odd(leg(c, next.to, next.steps, next.path, next.thrust, -1));
            at = c;
            s += CHAIN_STEP;
        }
    }

    private void odd(Leg leg) {
        if (leg.id == byId.size() - 1 && !leg.varied) {
            leg.odd = true;
            chained++;
        }
    }

    private static double[] place(List<double[]> way, double[] along, double s) {
        int k = 1;
        while (k < along.length - 1 && along[k] < s) {
            k++;
        }
        double part = along[k] - along[k - 1] < 1.0e-9 ? 1.0 : Math.max(0.0, Math.min(1.0, (s - along[k - 1]) / (along[k] - along[k - 1])));
        double[] a = way.get(k - 1);
        double[] b = way.get(k);
        return new double[]{a[0] + part * (b[0] - a[0]), a[1] + part * (b[1] - a[1])};
    }

    int chained;
    private static final double CHAIN_LEAST = 0.4;
    private static final double CHAIN_STEP = 1.45;
    private static final double CHAIN_NEAR = 0.7;
    private static final double CHAIN_RUN = 0.7;

    private static boolean flat(Node from, Leg hop) {
        return !from.springs && !hop.to.springs && Math.abs(from.height - hop.to.height) <= SAME_HEIGHT && hop.steps.length >= LEAST_HOP
                && from.run != null && hop.to.run != null && from.run.drag == hop.to.run.drag && plain(hop.steps);
    }

    private static boolean plain(RouteJointScript.Step[] steps) {
        for (RouteJointScript.Step s : steps) {
            if (s.wet || s.ladder || s.climbs || s.bumps) {
                return false;
            }
        }
        return true;
    }

    private void wrong(List<RouteJointCut> all, Row row) {
        for (int c = all.size() - 1; c >= 0; c--) {
            if (all.get(c).forbids(row)) {
                all.remove(c);
                askedAgain++;
            }
        }
    }

    private int shapes(int[][] legs) {
        int sum = 0;
        for (int[] ids : legs) {
            for (int id : ids) {
                sum += byId.get(id).shapes.size();
            }
        }
        return sum;
    }

    synchronized boolean outdated() {
        int before = cuts.size();
        for (int c = cuts.size() - 1; c >= 0; c--) {
            if (shapes(cuts.get(c).legs) > cuts.get(c).shapes) {
                cuts.remove(c);
                askedAgain++;
            }
        }
        return cuts.size() < before;
    }

    List<RouteJointCut> refusals(Row row) {
        List<RouteJointCut> out = new ArrayList<RouteJointCut>();
        for (int kind = 0; kind < 2; kind++) {
            for (RouteJointCut cut : kind == 0 ? firstCuts : thinCuts) {
                if (cut.forbids(row)) {
                    out.add(cut);
                }
            }
        }
        return out;
    }

    String forbids(Row row) {
        StringBuilder out = new StringBuilder(thin ? " thin pass" : " first pass");
        for (int kind = 0; kind < 2; kind++) {
            for (RouteJointCut cut : kind == 0 ? firstCuts : thinCuts) {
                if (cut.forbids(row)) {
                    out.append(kind == 0 ? " first" : " thin").append(cut).append(';');
                }
            }
        }
        return out.toString();
    }

    private Leg leg(Node from, Node to, RouteJointScript s, int a, int b) {
        RouteJointScript.Step[] steps = Arrays.copyOfRange(s.steps, a, b);
        Leg leg = leg(from, to, from == source ? steps : RouteJointScript.paced(start, steps, false), Arrays.copyOfRange(s.path, a, b + 1), Arrays.copyOfRange(s.thrust, a, b), -1);
        leg.odd = false;
        return leg;
    }

    private boolean untried(String way) {
        PlanKey.Ink ink = new PlanKey.Ink();
        for (int i = 0; i < way.length(); i++) {
            ink.add(way.charAt(i));
        }
        return tried.add(ink.key());
    }

    private static String sign(Node from, Node to, RouteJointScript.Step[] steps) {
        StringBuilder sign = new StringBuilder().append(from.id).append('>').append(to.id);
        for (RouteJointScript.Step step : steps) {
            step.sign(sign);
        }
        return sign.toString();
    }

    private synchronized Leg leg(Node from, Node to, RouteJointScript.Step[] steps, double[][] path, double[][] thrust, int like) {
        String key = sign(from, to, steps);
        Leg leg = known.get(key);
        if (leg == null) {
            leg = new Leg(known.size(), like < 0 ? known.size() : like, from, to, steps, path, thrust);
            known.put(key, leg);
            leg.place = from.out.size();
            from.out.add(leg);
            byId.add(leg);
        } else if (like < 0) {
            leg.shape(path, thrust);
        }
        return leg;
    }

    synchronized boolean deeper() {
        if (!thin || level >= DEEPEST) {
            return false;
        }
        level++;
        thinCuts.clear();
        return true;
    }

    synchronized boolean thin(boolean to) {
        level = to ? level : 0;
        if (thin == to || to && THIN_MARGIN <= 0.0) {
            return false;
        }
        thin = to;
        cuts = to ? thinCuts : firstCuts;
        return true;
    }

    private static Leg into(List<Leg> all, Node node) {
        for (Leg leg : all) {
            if (leg.to == node) {
                return leg;
            }
        }
        return null;
    }

    private static final class Climbs {
        final Node from;
        final Node to;
        final int like;
        final List<RouteJointCatch.Way> ways;
        int asks = PATIENT_CLIMBS;
        int usual;
        int rank;
        boolean on;
        boolean link;
        private int failed = -1;
        private int passed;
        private int left;
        private final boolean[] asked;

        Climbs(Node from, Node to, int like, List<RouteJointCatch.Way> ways) {
            this.from = from;
            this.to = to;
            this.like = like;
            this.ways = new ArrayList<RouteJointCatch.Way>(ways);
            this.ways.sort((a, b) -> a.steps.length - b.steps.length);
            this.passed = ways.size();
            this.left = ways.size();
            this.asked = new boolean[ways.size()];
        }

        int next(int below) {
            int end = 0;
            while (end < asked.length && ways.get(end).steps.length < below) {
                end++;
            }
            int high = Math.min(passed, end);
            if (HALVES) {
                int middle = (failed + high) / 2;
                for (int off = 0; off < high - failed; off++) {
                    if (middle - off > failed && middle - off < high && !asked[middle - off]) {
                        return middle - off;
                    }
                    if (middle + off > failed && middle + off < high && !asked[middle + off]) {
                        return middle + off;
                    }
                }
                for (int i = high - 1; i >= 0; i--) {
                    if (!asked[i]) {
                        return i;
                    }
                }
            }
            for (int i = HALVES ? high : 0; i < end; i++) {
                if (!asked[i]) {
                    return i;
                }
            }
            return -1;
        }

        void ask(int i) {
            asked[i] = true;
            left--;
        }

        void told(int i, boolean lands) {
            if (i > failed && i < passed) {
                failed = lands ? failed : i;
                passed = lands ? i : passed;
            }
        }
    }

    private boolean climb(Climbs c, RouteJointCatch.Way way) {
        Leg in;
        Leg out;
        synchronized (this) {
            in = c.from == source ? null : into(new ArrayList<Leg>(known.values()), c.from);
            out = c.to == sink || c.to.out.isEmpty() ? null : c.to.out.get(0);
        }
        catchTried++;
        Leg now = new Leg(-1, -1, c.from, c.to, way.steps, way.path, way.thrust);
        Leg[] legs = in == null ? out == null ? new Leg[]{now} : new Leg[]{now, out} : out == null ? new Leg[]{in, now} : new Leg[]{in, now, out};
        int[] counts = new int[legs.length - 1];
        Arrays.fill(counts, 2);
        exact(false);
        Row part = new Row(legs, counts);
        int a = in == null ? 0 : 1;
        if (holds(part, a, a - 1, false) || c.asks-- > 0 && holds(part, a, a - 1, true)) {
            leg(c.from, c.to, way.steps, way.path, way.thrust, c.like).varied |= c.like < 0;
            catchKept++;
            return true;
        }
        return false;
    }

    private void reach(List<Leg> found) {
        for (Node node : nodes) {
            node.soonest = node == source ? 0 : NEVER;
            node.rest = node == sink ? 0 : NEVER;
        }
        for (boolean more = true; more; ) {
            more = false;
            for (Leg leg : found) {
                int ticks = leg.steps.length;
                if (leg.from.soonest + ticks < leg.to.soonest) {
                    leg.to.soonest = leg.from.soonest + ticks;
                    more = true;
                }
                if (leg.to.rest + ticks < leg.from.rest) {
                    leg.from.rest = leg.to.rest + ticks;
                    more = true;
                }
            }
        }
    }

    private Climbs nearest(int below) {
        Climbs best = null;
        for (Iterator<Climbs> it = climbs.iterator(); it.hasNext(); ) {
            Climbs c = it.next();
            if (c.left == 0) {
                it.remove();
                continue;
            }
            int i = c.next(below - c.from.soonest - c.to.rest);
            if (i < 0) {
                continue;
            }
            c.rank = c.ways.get(i).steps.length - c.usual + (c.on ? 0 : OFF_ROW);
            best = best == null || c.rank < best.rank ? c : best;
        }
        return best;
    }

    private void rank(List<Leg> found, Row row) {
        reach(found);
        Set<Node> on = new HashSet<Node>();
        for (int i = 0; row != null && i < row.legs.length; i++) {
            on.add(row.legs[i].from);
            on.add(row.legs[i].to);
        }
        for (Climbs c : climbs) {
            c.on = c.link || on.contains(c.from) && on.contains(c.to);
            c.usual = NEVER;
            for (Leg leg : c.from.out) {
                c.usual = leg.to == c.to ? Math.min(c.usual, leg.steps.length) : c.usual;
            }
            c.usual = c.usual >= NEVER ? c.ways.isEmpty() ? 0 : c.ways.get(0).steps.length : c.usual;
        }
    }

    private synchronized void hop(List<Leg> found, int below, Set<Node> on) {
        reach(found);
        for (Node a : nodes) {
            for (Node b : nodes) {
                int at = a.soonest;
                if (a == b || on != null && on.contains(a) == on.contains(b) || a.run == null || b.run == null || a.springs || b.springs || at >= NEVER || b.rest >= NEVER || at + b.rest >= below || reaches(b, a)) {
                    continue;
                }
                double[] from = {a.x, a.z};
                double[] to = {b.x, b.z};
                double far = Double.MAX_VALUE;
                for (Leg out : a.out) {
                    for (Leg in : found) {
                        double[] p = out.path[0];
                        double[] q = in.path[in.steps.length];
                        double d = in.to == b ? Far.of(p[0] - q[0], p[1] - q[1]) : far;
                        if (d < far) {
                            far = d;
                            from = p;
                            to = q;
                        }
                    }
                }
                if (far > FARTHEST) {
                    continue;
                }
                List<RouteJointCatch.Way> ways = new ArrayList<RouteJointCatch.Way>();
                for (int jumps = 0; jumps < 2; jumps++) {
                    RouteJointCatch.Way way = RouteJointHop.way(a.run, b.height, jumps == 1, from, to);
                    if (way != null) {
                        ways.add(way);
                    }
                }
                if (roofs) {
                    RouteJointHop.ways(ways, world, a.run, b.height, RouteJointHop.line(from, to), 0);
                }
                for (int i = ways.size() - 1; i >= 0; i--) {
                    RouteJointCatch.Way way = ways.get(i);
                    String key = sign(a, b, way.steps);
                    if (at + way.steps.length + b.rest >= below || known.containsKey(key) || !untried(key)) {
                        ways.remove(i);
                    }
                }
                if (!ways.isEmpty()) {
                    Climbs link = new Climbs(a, b, -1, ways);
                    link.link = on != null;
                    links += on == null ? 0 : ways.size();
                    climbs.add(link);
                }
            }
        }
    }

    boolean vary(int below, boolean last, Row row) {
        int before;
        List<Leg> found;
        List<Leg> plain = new ArrayList<Leg>();
        synchronized (this) {
            before = known.size();
            found = new ArrayList<Leg>(known.values());
            for (Leg leg : found) {
                if (catches && leg.like == leg.id && !leg.varied && !leg.to.springs) {
                    leg.varied = true;
                    plain.add(leg);
                }
            }
        }
        for (Leg leg : plain) {
            vary(leg);
        }
        synchronized (this) {
            rank(new ArrayList<Leg>(known.values()), row);
        }
        long began = System.nanoTime();
        long until = began + (last ? VARY_NANOS : VARY_NANOS / 5);
        while (System.nanoTime() < until && !over.getAsBoolean()) {
            Climbs c;
            int i;
            synchronized (this) {
                c = nearest(below);
                if (c == null) {
                    break;
                }
                i = c.next(below - c.from.soonest - c.to.rest);
                c.ask(i);
            }
            boolean lands = climb(c, c.ways.get(i));
            synchronized (this) {
                c.told(i, lands);
            }
        }
        varyNanos.addAndGet(System.nanoTime() - began);
        synchronized (this) {
            if (last && hops && nearest(below) == null) {
                hop(found, below, null);
            }
            return known.size() > before || nearest(below) != null;
        }
    }

    private void vary(Leg leg) {
        RouteJointCatch.Way bare = RouteJointCatch.bare(leg.steps, leg.path, leg.thrust);
        List<RouteJointCatch.Way> ways = RouteJointCatch.others(world, leg.steps, leg.path, leg.thrust, leg.from == source && start.motionY < 0.0 && !start.onGround ? start.motionY : Double.NaN, leg.steps.length - 1 + SAME_CLIMBS);
        List<RouteJointCatch.Way> same = new ArrayList<RouteJointCatch.Way>();
        for (RouteJointCatch.Way way : ways) {
            if (way.steps.length >= leg.steps.length) {
                same.add(way);
            }
        }
        ways.removeAll(same);
        if (roofs && leg.from != source) {
            ways.addAll(RouteJointHop.roofed(world, leg.steps, leg.path, leg.from.run));
        }
        synchronized (this) {
            if (bare != null) {
                leg(leg.from, leg.to, bare.steps, bare.path, bare.thrust, leg.id).varied = true;
            }
            List<RouteJointCatch.Way> holds = HELD ? RouteJointCatch.holds(leg.steps, leg.path, leg.thrust) : new ArrayList<RouteJointCatch.Way>();
            for (Iterator<RouteJointCatch.Way> it = holds.iterator(); it.hasNext(); ) {
                String key = sign(leg.from, leg.to, it.next().steps);
                if (known.containsKey(key) || !untried(key)) {
                    it.remove();
                }
            }
            if (!holds.isEmpty()) {
                holds.sort((p, q) -> p.steps.length - q.steps.length);
                climbs.add(new Climbs(leg.from, leg.to, leg.id, holds));
            }
            RouteJointScript.Step[] soft = SOFTER && leg.from != source ? RouteJointScript.soft(start, leg.steps) : null;
            if (soft != null) {
                List<RouteJointCatch.Way> one = new ArrayList<RouteJointCatch.Way>();
                one.add(new RouteJointCatch.Way(soft, leg.path, leg.thrust));
                climbs.add(new Climbs(leg.from, leg.to, leg.id, one));
            }
            ways.removeIf(way -> ONCE && (known.containsKey(sign(leg.from, leg.to, way.steps)) || !untried(sign(leg.from, leg.to, way.steps))));
            if (!ways.isEmpty()) {
                climbs.add(new Climbs(leg.from, leg.to, leg.id, ways));
            }
            same.removeIf(way -> known.containsKey(sign(leg.from, leg.to, way.steps)) || !untried(sign(leg.from, leg.to, way.steps)));
            if (!same.isEmpty()) {
                climbs.add(new Climbs(leg.from, leg.to, leg.id, same));
            }
        }
    }

    boolean fresh(Row row, int most, long until) {
        long began = System.nanoTime();
        try {
            return places(row, most, until);
        } finally {
            freshNanos.addAndGet(System.nanoTime() - began);
        }
    }

    private boolean places(Row row, int most, long until) {
        int before = known.size();
        List<double[]> tops = new ArrayList<double[]>();
        int stays = row.counts.length;
        int[] arrives = new int[stays + 1];
        int t = 0;
        for (int i = 0; i <= stays; i++) {
            t += row.legs[i].steps.length;
            arrives[i] = t;
            t += i < stays ? row.counts[i] - 1 : 0;
        }
        for (int i = 1; i < stays; i++) {
            Node a = row.legs[i].from;
            Leg in = row.legs[i - 1];
            if (a.springs || a.run == null) {
                continue;
            }
            tops.clear();
            int till = Math.min(stays - 1, i + AHEAD);
            double lowest = a.height;
            for (int j = i; j <= till; j++) {
                lowest = Math.min(lowest, row.legs[j].to.height);
            }
            int at = arrives[i - 1] + row.counts[i - 1] - 1;
            FastWorld now = worlds == null ? world : worlds[Math.min(at, worlds.length - 1)];
            for (int j = i; j <= till; j++) {
                for (int k = 0; k < row.legs[j].path.length; k += 2) {
                    surfaces(now, row.legs[j].path[k], lowest - 1.0, a.height + HIGHEST, tops);
                }
            }
            for (double[] top : tops) {
                for (int j = i; j <= till && !over.getAsBoolean(); j++) {
                    if (System.nanoTime() > until) {
                        return true;
                    }
                    Leg out = row.legs[j + 1];
                    Node d = row.legs[j].to;
                    if (d.springs || d == a || Math.abs(top[0] - a.height) < SAME_HEIGHT && Far.of(top[1] - a.x, top[2] - a.z) < SAME_PLACE
                            || Math.abs(top[0] - d.height) < SAME_HEIGHT && Far.of(top[1] - d.x, top[2] - d.z) < SAME_PLACE
                            || !untried(a.id + " " + d.id + " " + Math.round(top[0] * 1000.0) + " " + Math.round(top[1]) + " " + Math.round(top[2]))) {
                        continue;
                    }
                    int room = arrives[j] - at + most;
                    passes(in, a, top, d, out, row.legs[i].path[0], row.legs[j].path[row.legs[j].steps.length], room);
                }
            }
        }
        return known.size() > before;
    }

    private List<RouteJointCatch.Way> hops(RouteJointScript.Step run, double height, double[] from, double[] to) {
        List<RouteJointCatch.Way> out = new ArrayList<RouteJointCatch.Way>();
        for (int jumps = 1; jumps >= 0; jumps--) {
            RouteJointCatch.Way way = RouteJointHop.way(run, height, jumps == 1, from, to);
            if (way != null) {
                out.add(way);
            }
        }
        if (roofs) {
            RouteJointHop.ways(out, world, run, height, RouteJointHop.line(from, to), 0);
        }
        return out;
    }

    private void passes(Leg in, Node a, double[] top, Node d, Leg out, double[] from, double[] to, int room) {
        double[] middle = {top[1], top[2]};
        RouteJointScript.Step run = RouteJointScript.ground(start, top[0], top[3], in.steps.length == 0 ? 0 : in.steps[in.steps.length - 1].tick);
        List<RouteJointCatch.Way> seconds = hops(run, d.height, middle, to);
        for (RouteJointCatch.Way one : hops(a.run, top[0], from, middle)) {
            for (RouteJointCatch.Way two : seconds) {
                int spare = room - one.steps.length - two.steps.length;
                if (spare < 1) {
                    continue;
                }
                freshTried++;
                Node c = new Node(-1, top[0], false, top[1], top[2], run);
                Leg ac = new Leg(-1, -1, a, c, one.steps, one.path, one.thrust);
                Leg cd = new Leg(-2, -2, c, d, two.steps, two.path, two.thrust);
                exact(false);
                if (holds(new Row(new Leg[]{in, ac, cd, out}, new int[]{2, spare, 1}), 1, 1)) {
                    Node real = node(a, top[0], false, top[1], top[2], run);
                    if (reaches(d, real) || reaches(real, a)) {
                        continue;
                    }
                    real.highest = Math.max(real.highest, spare);
                    leg(a, real, one.steps, one.path, one.thrust, -1).varied = true;
                    leg(real, d, two.steps, two.path, two.thrust, -1).varied = true;
                    freshKept++;
                }
            }
        }
    }

    private void surfaces(FastWorld now, double[] p, double low, double high, List<double[]> out) {
        for (double[] b : RouteJointScript.boxes(now, RouteJointScript.floor(p[0]), RouteJointScript.floor(p[1]), low, high)) {
            if (b[4] > high || b[4] < low) {
                continue;
            }
            double[] w = RouteJointScript.wide(b);
            double x = Math.max(w[0] + 0.05, Math.min(w[1] - 0.05, p[0]));
            double z = Math.max(w[2] + 0.05, Math.min(w[3] - 0.05, p[1]));
            boolean seen = false;
            for (double[] o : out) {
                seen |= Math.abs(o[0] - b[4]) < SAME_HEIGHT && Far.of(o[1] - x, o[2] - z) < APART;
            }
            if (!seen) {
                int cx = RouteJointScript.floor(0.5 * (b[0] + b[3]));
                int cz = RouteJointScript.floor(0.5 * (b[2] + b[5]));
                out.add(new double[]{b[4], x, z, (double) now.at(cx, RouteJointScript.floor(b[4]) - 1, cz).slipperiness * (double) MovementRules.AIR_DRAG});
            }
        }
    }

    private Node node(Node before, double height, boolean springs, double x, double z, RouteJointScript.Step run) {
        Node near = near(before, height, springs, x, z);
        if (near == null) {
            near = new Node(nodes.size(), height, springs, x, z, run);
            nodes.add(near);
        }
        return near;
    }

    private Node near(Node before, double height, boolean springs, double x, double z) {
        return near(before, height, springs, x, z, SAME_PLACE);
    }

    private Node near(Node before, double height, boolean springs, double x, double z, double most) {
        Node near = null;
        double best = most;
        for (Node node : nodes) {
            if (node == source || node == sink || node == before || node.springs != springs || Math.abs(node.height - height) > SAME_HEIGHT) {
                continue;
            }
            double far = Far.of(node.x - x, node.z - z);
            if (far < best && (before == null || !reaches(node, before))) {
                best = far;
                near = node;
            }
        }
        return near;
    }

    private boolean reaches(Node a, Node b) {
        visit++;
        return ahead(a, b);
    }

    private boolean ahead(Node a, Node b) {
        if (a == b) {
            return true;
        }
        if (a.visited == visit) {
            return false;
        }
        a.visited = visit;
        for (Leg leg : a.out) {
            if (ahead(leg.to, b)) {
                return true;
            }
        }
        return false;
    }

    double doubt(Leg leg, Leg next) {
        if (leg.odd || next.odd) {
            return ODD;
        }
        int[] had = KIN <= 0.0 ? null : kin.get(kin(leg, next));
        return had == null ? 1.0 : Math.min(MOST_KIN, 1.0 + KIN * had[0] / (1.0 + had[1]));
    }

    private static long kin(Leg leg, Leg next) {
        return (long) leg.like << 32 | next.like;
    }

    private void kin(Leg leg, Leg next, int which) {
        long key = kin(leg, next);
        synchronized (kin) {
            int[] had = kin.get(key);
            int[] now = had == null ? new int[2] : had.clone();
            now[which]++;
            kin.put(key, now);
        }
    }

    int least() {
        synchronized (picking) {
            return new RouteJointPick(this, all(), 0.0, NEVER).least();
        }
    }

    Row next(int below) {
        synchronized (picking) {
            Row told = suggested(below);
            if (told != null) {
                return told;
            }
            Row beside = NEAR_EACH > 0 && asked % NEAR_EACH == NEAR_EACH - 1 ? near : null;
            double price = PRICES[asked++ % PRICES.length];
            while (true) {
                List<RouteJointCut> all = all();
                int under = beside == null ? below : Math.min(below, beside.ticks() + 1 - stride);
                RouteJointPick pick = new RouteJointPick(this, all, price, under, beside);
                Row row = pick.row();
                lookSum += pick.looks;
                if (beside != null) {
                    nearAsked++;
                    if (row == null && stride > 1 && beside.ticks() + 1 - stride < below) {
                        strides(false, STRIDE_TRIES);
                        continue;
                    }
                    if (row == null) {
                        beside = null;
                        continue;
                    }
                    row.beside = true;
                }
                if (row == null) {
                    return null;
                }
                synchronized (this) {
                    if (cutCount == seenCuts || open(row)) {
                        row.claim = claim(row, 0, row.counts.length - 1);
                        taken.add(row.claim);
                        return row;
                    }
                }
            }
        }
    }

    void strides(Row row, boolean solved) {
        if (row.beside) {
            synchronized (picking) {
                strides(solved, 1);
            }
        }
    }

    private void strides(boolean solved, int misses) {
        strideMisses = solved ? 0 : strideMisses + misses;
        if (solved) {
            stride = Math.min(STRIDE_MOST, 2 * stride);
        } else if (strideMisses >= STRIDE_TRIES) {
            stride = Math.max(1, stride / 2);
            strideMisses = 0;
        }
    }

    synchronized List<Leg> flights() {
        return new ArrayList<Leg>(byId);
    }

    private synchronized List<RouteJointCut> all() {
        List<RouteJointCut> all = new ArrayList<RouteJointCut>(taken);
        all.addAll(cuts);
        seenCuts = cutCount;
        return all;
    }

    private boolean open(Row row) {
        for (RouteJointCut cut : cuts) {
            if (cut.forbids(row)) {
                return false;
            }
        }
        return true;
    }

    private static RouteJointCut claim(Row row, int a, int b) {
        int[] legs = new int[b - a + 2];
        for (int i = 0; i < legs.length; i++) {
            legs[i] = row.legs[a + i].id;
        }
        int[] least = new int[b - a + 1];
        Arrays.fill(least, 1);
        return new RouteJointCut(legs, least, Arrays.copyOfRange(row.counts, a, b + 1));
    }

    private synchronized void suspect(Row row, int[] spot) {
        if (row.claim != null && row.counts.length > 0) {
            taken.remove(row.claim);
            row.claim = claim(row, spot[0], Math.max(spot[0], spot[1]));
            taken.add(row.claim);
        }
    }

    synchronized void leave(Row row) {
        taken.remove(row.claim);
        row.claim = null;
    }

    private synchronized void cut(RouteJointCut told) {
        RouteJointCut cut = told;
        while (cut.own != null && real(cut)) {
            cut = cut.own;
        }
        cut.shapes = shapes(cut.legs);
        if (cut.own != null) {
            cut.own.shapes = shapes(cut.own.legs);
        }
        widths[Math.min(widths.length - 1, cut.legs.length)]++;
        if (cut.legs.length == 2) {
            kin(byId.get(cut.legs[0][0]), byId.get(cut.legs[1][0]), 0);
        }
        cuts.add(cut);
        cutCount++;
    }

    RouteJointPlan plan(Row row, int lean) {
        RouteJointScript script = new RouteJointScript(this, row, lean);
        RouteJointPlan plan = new RouteJointPlan(script, goal, script.steps.length + 2);
        plan.margin = thin ? THIN_MARGIN : RouteJointPlan.MARGIN;
        plan.begin(RouteJointPlan.ownCounts(script), null);
        return plan;
    }

    RouteJointPlan whole(Row row) {
        return whole(row, false);
    }

    RouteJointPlan whole(Row row, boolean patient) {
        solves++;
        List<RouteJointPlan.Choice> told = lessons(row);
        RouteJointPlan p = null;
        for (int kind = 0; kind < 2; kind++) {
            exact(kind == 1);
            if (kind == 1 && p.jumpsFull(ENOUGH) < CLEAN) {
                break;
            }
            p = best(row, FREE, told, patient);
            if (p.cost >= CLEAN) {
                return p;
            }
        }
        holds(row);
        return p;
    }

    private List<RouteJointPlan.Choice> lessons(Row row) {
        List<RouteJointPlan.Choice> out = new ArrayList<RouteJointPlan.Choice>();
        int t = 0;
        for (int k = 0; k < row.legs.length; k++) {
            for (RouteJointPlan.Choice c : row.legs[k].lessons) {
                if (t + c.tick > 0) {
                    out.add(new RouteJointPlan.Choice(t + c.tick, c.kind, c.rect));
                }
            }
            t += row.legs[k].steps.length + (k < row.counts.length ? row.counts[k] - 1 : 0);
        }
        return out;
    }

    private void lesson(Row row, List<RouteJointPlan.Choice> found) {
        for (RouteJointPlan.Choice c : found) {
            int t = 0;
            int k = 0;
            while (k < row.counts.length && c.tick > t + row.legs[k].steps.length) {
                t += row.legs[k].steps.length + row.counts[k] - 1;
                k++;
            }
            List<RouteJointPlan.Choice> list = row.legs[k].lessons;
            boolean had = false;
            for (RouteJointPlan.Choice old : list) {
                had |= old.is(c.tick - t, c.kind, c.rect);
            }
            if (!had && list.size() < MOST_LESSONS) {
                list.add(new RouteJointPlan.Choice(c.tick - t, c.kind, c.rect));
            }
        }
    }

    RouteJointLand land(Row row, RouteJointPlan plan, RouteGoal to) {
        return land(row, plan, to, true);
    }

    RouteJointLand land(Row row, RouteJointPlan plan, RouteGoal to, boolean deep) {
        RouteJointLand land = land(row, plan, to, 0, FIXES);
        if (!deep) {
            return land;
        }
        if (WALKS > FIXES && land != null && !land.landed && !land.land(to) && !over.getAsBoolean()) {
            RouteJointLand wide = land(row, plan, to, 0, WALKS);
            branched += wide != null && (wide.landed || wide.land(to)) ? 1 : 0;
            land = wide != null && wide.landed ? wide : land;
        }
        if (MASKS > 0 && plan.n <= MASK_TICKS && land != null && !land.landed && land.broke >= 0 && !land.land(to) && !over.getAsBoolean()) {
            RouteJointLand full = fullLand(row, land.broke, to);
            masked += full != null ? 1 : 0;
            land = full != null ? full : land;
        }
        for (int lean = 1; lean < LEANS && land != null && !land.landed && !land.land(to) && !over.getAsBoolean(); lean++) {
            RouteJointPlan other = plan(row, lean);
            if (other.settle(ENOUGH) < CLEAN && other.jumpsFull(ENOUGH) < CLEAN) {
                land = land(row, other, to, lean, FIXES);
            }
        }
        if (GENTLE_LANDS && land != null && !land.landed && !land.land(to) && !over.getAsBoolean()) {
            RouteJointPlan other = plan(row, 0);
            other.gentle = true;
            if (other.settle(ENOUGH) < CLEAN && other.jumpsFull(ENOUGH) < CLEAN) {
                RouteJointLand soft = land(row, other, to, 0, FIXES);
                gentleLands += soft != null && (soft.landed || soft.land(to)) ? 1 : 0;
                land = soft != null && soft.landed ? soft : land;
            }
        }
        return land;
    }

    private RouteJointLand fullLand(Row row, int broke, RouteGoal to) {
        RouteJointPlan like = plan(row, 0);
        like.gentle = true;
        if (like.settle(ENOUGH) >= CLEAN || like.jumpsFull(ENOUGH) >= CLEAN) {
            return null;
        }
        List<Integer> parts = new ArrayList<Integer>();
        for (int t = Math.max(0, broke - BACK_TICKS); t < like.n && t <= broke + BACK_TICKS; t++) {
            RouteJointScript.Step s = like.steps[t];
            double push = Far.of(like.chain.thrustX[t], like.chain.thrustZ[t]) / Math.max(1.0e-9, like.chain.radius[t]);
            if (s.grounded && !s.jump && !s.sneaks && !s.wet && push < 0.995 && like.chain.radius[t] > 0.0) {
                parts.add(t);
            }
        }
        parts.sort((a, b) -> Math.abs(a - broke) - Math.abs(b - broke));
        int m = Math.min(2, parts.size());
        for (int mask = 0; m > 0 && mask < Math.pow(MASKS, m) && !over.getAsBoolean(); mask++) {
            RouteJointPlan p = plan(row, 0);
            p.from(like, null);
            p.gentle = true;
            for (int i = 0, k = mask; i < m; i++, k /= MASKS) {
                p.forced.put(parts.get(i), 2.0 * Math.PI * (k % MASKS) / MASKS);
            }
            p.settle(ENOUGH);
            p.jumpsFull(ENOUGH);
            fixes++;
            if (p.cost >= CLEAN) {
                continue;
            }
            RouteJointLand land = land(row, p, to, 0, FIXES);
            if (land != null && (land.landed || land.land(to))) {
                return land;
            }
        }
        return null;
    }

    private final class Broken {
        final Row row;
        final int lean;
        final RouteJointPlan plan;
        final RouteJointLand land;
        final List<double[]> values = new ArrayList<double[]>();
        int at;

        Broken(Row row, int lean, RouteJointPlan plan, RouteJointLand land, int backs) {
            this.row = row;
            this.lean = lean;
            this.plan = plan;
            this.land = land;
            if (!plan.forced.containsKey(land.broke)) {
                for (double v : values(plan, land, lean)) {
                    values.add(new double[]{land.broke, v});
                }
            }
            int left = backs;
            for (int t = land.broke - 1; t >= 0 && t >= land.broke - BACK_TICKS && left > 0; t--) {
                if (land.openWide[t] < BACK_WIDE || plan.forced.containsKey(t)) {
                    continue;
                }
                left--;
                for (int side = -1; side <= 1; side += 2) {
                    double v = land.openAt[t] + side * land.openWide[t];
                    if (!(Math.abs(Math.IEEEremainder(v - land.turned(t), 2.0 * Math.PI)) < BACK_WIDE)) {
                        values.add(new double[]{t, v});
                    }
                }
                if (land.openRests[t]) {
                    values.add(new double[]{t, RouteJointPlan.RESTS});
                }
            }
        }

        RouteJointPlan next() {
            while (at < values.size() && !over.getAsBoolean()) {
                RouteJointPlan p = plan(row, lean);
                p.from(plan, null);
                p.gentle = SOFT_FIXES || plan.gentle;
                p.forced.putAll(plan.forced);
                double[] value = values.get(at++);
                p.forced.put((int) value[0], value[1]);
                p.settle(ENOUGH);
                p.jumpsFull(ENOUGH);
                fixes++;
                if (p.cost < CLEAN) {
                    return p;
                }
            }
            return null;
        }
    }

    private static double[] values(RouteJointPlan plan, RouteJointLand land, int lean) {
        List<Double> out = new ArrayList<Double>();
        List<Double> slim = new ArrayList<Double>();
        RouteJointScript.Step s = plan.steps[land.broke];
        if (RouteJointLand.SLIMS && land.brokePart > RouteJointLand.SLIM_FROM && !s.jump && !s.sneaks) {
            double wide = Math.acos(Math.min(1.0, land.brokePart / RouteJointPlan.SLIM_PART));
            slim.add(RouteJointPlan.SLIM + land.brokeAt - wide);
            if (wide > 1.0e-6) {
                slim.add(RouteJointPlan.SLIM + land.brokeAt + wide);
            }
        }
        boolean slimFirst = land.brokePart > SLIM_FIRST;
        if (slimFirst) {
            out.addAll(slim);
        }
        boolean rests = REST_FIXES && land.brokeRests;
        boolean restFirst = rests && lean % 2 == 0 && land.brokePart < REST_UNDER;
        if (restFirst) {
            out.add(RouteJointPlan.RESTS);
        }
        out.add(land.brokeAt - land.brokeWide);
        if (land.brokeWide > 1.0e-6) {
            out.add(land.brokeAt + land.brokeWide);
        }
        if (rests && !restFirst) {
            out.add(RouteJointPlan.RESTS);
        }
        if (!slimFirst) {
            out.addAll(slim);
        }
        double[] all = new double[out.size()];
        for (int i = 0; i < all.length; i++) {
            all[i] = out.get(i);
        }
        return all;
    }

    private RouteJointLand land(Row row, RouteJointPlan plan, RouteGoal to, int lean, int walks) {
        RouteJointPlan now = plan;
        RouteJointLand last = null;
        RouteJointLand farthest = null;
        Map<Integer, Integer> broken = new HashMap<Integer, Integer>();
        List<Broken> open = new ArrayList<Broken>();
        for (int round = 0; round < walks && !over.getAsBoolean(); round++) {
            now.spread(SPREADS);
            RouteJointLand land = new RouteJointLand(now);
            if (land.walk(to, last) || land.broke < 0) {
                return land.landed || NUDGES <= 0 ? land : nudged(now, land, to);
            }
            farthest = farthest == null || land.broke > farthest.broke ? land : farthest;
            Integer times = broken.get(land.broke);
            broken.put(land.broke, times == null ? 1 : times + 1);
            if (walks > FIXES ? BACKS > 0 || !now.forced.containsKey(land.broke) : STUCK <= 0 || times == null || times < STUCK) {
                open.add(new Broken(row, lean, now, land, walks > FIXES ? BACKS : 0));
            } else if (walks <= FIXES) {
                return land;
            }
            now = null;
            while (now == null && !open.isEmpty() && !over.getAsBoolean()) {
                Broken least = open.get(open.size() - 1);
                last = least.land;
                now = least.next();
                if (now == null) {
                    if (walks <= FIXES) {
                        return land;
                    }
                    open.remove(open.size() - 1);
                }
            }
            if (now == null) {
                break;
            }
        }
        return farthest;
    }

    private RouteJointLand nudged(RouteJointPlan plan, RouteJointLand land, RouteGoal to) {
        if (land.land(to)) {
            return land;
        }
        RouteJointLand now = land;
        for (int i = 0; i < NUDGES && now.miss < NUDGE_UNDER && now.wrong > 0 && !over.getAsBoolean(); i++) {
            int at = now.wrong - 1 - i / 2 % NUDGE_BACK;
            if (at < 0) {
                at = i % now.wrong;
            }
            RouteJointLand next = new RouteJointLand(plan);
            nudges++;
            if (next.nudged(to, now, at, (i % 2 == 0 ? NUDGE : -NUDGE) * (1 + i / 2)) || next.land(to)) {
                nudgeLands++;
                return next;
            }
            now = next.broke < 0 && next.miss < now.miss ? next : now;
        }
        return now;
    }

    private static List<Integer> names(Row row, int a, int b) {
        List<Integer> out = new ArrayList<Integer>();
        for (int i = a; i <= b; i++) {
            out.add(row.legs[i].id);
        }
        return out;
    }

    private void knows(Row row, int a, int b) {
        List<Integer> key = names(row, a, b);
        key.add((exact() ? -1 : -2) - (thin ? 2 : 0));
        int[] own = Arrays.copyOfRange(row.counts, a, b);
        synchronized (open) {
            if (!knows(key, own)) {
                return;
            }
        }
        if (b == a + 1) {
            Leg leg = row.legs[a];
            int place = row.legs[b].place;
            synchronized (leg) {
                if (place >= leg.least.length) {
                    leg.least = Arrays.copyOf(leg.least, 2 * place + 4);
                }
                if (leg.least[place] == 0 && leg.id >= 0 && row.legs[b].id >= 0) {
                    kin(leg, row.legs[b], 1);
                }
                leg.least[place] = leg.least[place] == 0 ? row.counts[a] : Math.min(leg.least[place], row.counts[a]);
            }
        }
    }

    private boolean knows(List<Integer> key, int[] own) {
        List<int[]> list = open.get(key);
        if (list == null) {
            list = new ArrayList<int[]>();
            open.put(key, list);
        }
        for (int[] other : list) {
            boolean above = true;
            for (int i = 0; i < own.length && above; i++) {
                above = own[i] >= other[i];
            }
            if (above) {
                return false;
            }
        }
        list.add(own);
        return true;
    }

    private void holds(Row row) {
        for (int a = 0; a < row.legs.length; a++) {
            for (int b = a; b < row.legs.length; b++) {
                knows(row, a, b);
            }
        }
    }

    double[][][] ground(Leg in, Leg out) {
        double[][][] seen = ground.get(Arrays.asList(in.id, out.id));
        return seen != null ? seen : ground.get(Arrays.asList(in.like, out.like));
    }

    private boolean known(Row row, int a, int b, int kind) {
        List<Integer> key = names(row, a, b);
        key.add(kind);
        List<int[]> list;
        synchronized (open) {
            List<int[]> had = open.get(key);
            if (had == null) {
                return false;
            }
            list = new ArrayList<int[]>(had);
        }
        for (int[] k : list) {
            boolean above = true;
            for (int i = 0; i < k.length && above; i++) {
                above = row.counts[a + i] >= k[i];
            }
            if (above) {
                return true;
            }
        }
        return false;
    }

    private boolean told(Row row, int a, int b) {
        return known(row, a, b + 1, -1) || !exact() && known(row, a, b + 1, -2) || thin && known(row, a, b + 1, -3) || thin && !exact() && known(row, a, b + 1, -4);
    }

    private boolean open(Row row, int a, int b, boolean patient) {
        if (told(row, a, b)) {
            return true;
        }
        windows++;
        if (holds(row, a, b, patient)) {
            knows(row, a, b + 1);
            return true;
        }
        return false;
    }

    private static final boolean TOTALS = !"false".equals(System.getProperty("pkc.route.jointTotals"));
    private static final int TOTALS_FROM = Integer.getInteger("pkc.route.jointTotalsFrom", 3);
    private static final int TOTAL_LOOKS = Integer.getInteger("pkc.route.jointTotalLooks", 150);
    private static final double TOTAL_GAIN = 0.97;
    private static final int TOTAL_JUMP = 24;
    private static final double TOTAL_FAR = 4.0;
    private final List<Row> suggested = new ArrayList<Row>();
    int totals;
    int totalLooks;
    double lastCost;
    RouteJointPlan lastPlan;

    boolean holds(Row row, int a, int b) {
        return holds(row, a, b, true);
    }

    private boolean holds(Row row, int a, int b, boolean patient) {
        int from = Math.max(0, a - 1);
        Row part = row.part(from, Math.min(row.legs.length - 1, b + 2));
        RouteJointPlan best = best(part, p -> p.window(a - from, b - from), lessons(part), patient);
        lastCost = best.cost;
        lastPlan = best;
        refused.set(best);
        return best.cost < CLEAN;
    }

    RouteJointPlan joined(Row row, int a, int b, RouteJointPlan failed, RouteJointPlan[] parts) {
        int from = Math.max(0, a - 1);
        RouteJointPlan p = plan(row.part(from, Math.min(row.legs.length - 1, b + 2)), 0);
        p.window(a - from, b - from);
        p.from(failed, null);
        p.banned.clear();
        for (int s = 0; s < parts.length; s++) {
            if (parts[s] == null) {
                return null;
            }
            p.take(parts[s], s == 0 ? p.first + 1 : p.stayStart(a + s - 1 - from), s == parts.length - 1 ? p.n : p.stayStart(a + s - from));
        }
        clean(p);
        return p;
    }

    private RouteJointPlan best(Row part, Consumer<RouteJointPlan> shape, List<RouteJointPlan.Choice> told, boolean patient) {
        RouteJointPlan best = null;
        int shapes = 1;
        for (Leg leg : part.legs) {
            shapes = Math.max(shapes, leg.shapes.size());
        }
        for (int lean = 0; lean < LEANS + shapes - 1; lean++) {
            RouteJointPlan p = plan(part, lean);
            shape.accept(p);
            if (clean(p)) {
                return p;
            }
            best = best == null || p.cost < best.cost ? p : best;
            if (best.cost > leaning) {
                break;
            }
        }
        if (GENTLE && best.cost < hopeless) {
            RouteJointPlan p = plan(part, 0);
            p.gentle = true;
            shape.accept(p);
            if (clean(p)) {
                gentle++;
                return p;
            }
            best = p.cost < best.cost ? p : best;
        }
        if (!told.isEmpty() && best.cost < hopeless) {
            RouteJointPlan p = plan(part, 0);
            shape.accept(p);
            p.banned.addAll(told);
            if (clean(p)) {
                return p;
            }
            best = p.cost < best.cost ? p : best;
        }
        if (!patient || best.cost >= hopeless) {
            return best;
        }
        for (int k = 0; thin && k < SHAKES * level && !over.getAsBoolean(); k++) {
            RouteJointPlan p = plan(part, k % LEANS);
            p.shake(new Random(31L * k + level), SHAKE_WIDE * (1 + k % 3));
            shape.accept(p);
            if (clean(p)) {
                shaken++;
                return p;
            }
            best = p.cost < best.cost ? p : best;
        }
        List<RouteJointPlan> waiting = new ArrayList<RouteJointPlan>();
        Set<String> asked = new HashSet<String>();
        waiting.add(best);
        for (int left = doubts(best.cost); left > 0 && !waiting.isEmpty() && !over.getAsBoolean(); ) {
            RouteJointPlan now = waiting.get(0);
            for (RouteJointPlan p : waiting) {
                now = p.cost < now.cost ? p : now;
            }
            waiting.remove(now);
            for (RouteJointPlan.Choice c : now.doubts(doubtWide)) {
                if (!asked.add(bans(now.banned, c))) {
                    continue;
                }
                RouteJointPlan p = plan(part, 0);
                shape.accept(p);
                p.from(now, c);
                doubted++;
                left--;
                if (clean(p)) {
                    lesson(part, p.banned);
                    return p;
                }
                best = p.cost < best.cost ? p : best;
                if (p.cost < Math.max(4.0 * now.cost, SMALL)) {
                    waiting.add(p);
                }
            }
        }
        return best;
    }

    private int doubts(double cost) {
        if (thin) {
            return THIN_DOUBTS * (1 + 2 * level);
        }
        return cost > FAR ? Math.min(FAR_DOUBTS, doubtMost) : cost > MIDDLE ? Math.min(MIDDLE_DOUBTS, doubtMost) : doubtMost;
    }

    private static String bans(List<RouteJointPlan.Choice> had, RouteJointPlan.Choice more) {
        List<String> out = new ArrayList<String>();
        for (RouteJointPlan.Choice c : had) {
            out.add(c.name());
        }
        out.add(more.name());
        Collections.sort(out);
        return out.toString();
    }

    private boolean clean(RouteJointPlan p) {
        if (p.settle(ENOUGH) >= CLEAN || exact() && p.jumpsFull(ENOUGH) >= CLEAN) {
            p.cost = Math.max(p.cost, 2.0 * CLEAN);
            return false;
        }
        p.cost = Math.min(p.cost, 0.5 * CLEAN);
        return true;
    }

    private static final boolean GENTLE = !"false".equals(System.getProperty("pkc.route.jointGentle"));
    long gentle;
    private static final boolean GENTLE_LANDS = !"false".equals(System.getProperty("pkc.route.jointGentleLands"));
    long gentleLands;
    private static final int WALKS = Integer.getInteger("pkc.route.jointWalks", 40);
    int branched;
    private static final double SLIM_FIRST = 0.96;
    private static final boolean REST_FIXES = !"false".equals(System.getProperty("pkc.route.jointRestFixes"));
    private static final double REST_UNDER = 0.5;
    private static final boolean SOFT_FIXES = !"false".equals(System.getProperty("pkc.route.jointSoftFixes"));
    private static final int DEEPEST = Integer.getInteger("pkc.route.jointDeepest", 3);
    private static final int SHAKES = Integer.getInteger("pkc.route.jointShakes", 6);
    private static final double SHAKE_WIDE = 0.15;
    private static final int MOST_LESSONS = 6;
    private static final int CAREFUL = Integer.getInteger("pkc.route.jointCareful", 1);
    private static final int PATIENT_CLIMBS = 8;
    private static final int OFF_ROW = 100;
    private static final long VARY_NANOS = 150_000_000L;
    private final List<Climbs> climbs = new ArrayList<Climbs>();
    private static final int SURE = Integer.getInteger("pkc.route.jointSure", 3);
    private static final int THIN_SURE = Integer.getInteger("pkc.route.jointThinSure", 1);
    private static final int THIN_DOUBTS = Integer.getInteger("pkc.route.jointThinDoubts", 60);
    private static final double THIN_MARGIN = Double.parseDouble(System.getProperty("pkc.route.jointThin", "1.0e-6"));
    private static final Consumer<RouteJointPlan> FREE = p -> {
    };
    private static final double SMALL = 1.0e-6;
    private static final int MOST_SHAPES = Integer.getInteger("pkc.route.jointShapes", 4);
    private static final double OTHER_SHAPE = 0.1;
    private static final double FAR = 1.0e-2;
    private static final int FAR_DOUBTS = Integer.getInteger("pkc.route.jointFarDoubts", 3);
    private static final double MIDDLE = 1.0e-3;
    private static final int MIDDLE_DOUBTS = Integer.getInteger("pkc.route.jointMiddleDoubts", 10);
    static int doubtMost = Integer.getInteger("pkc.route.jointDoubts", 24);
    static int doubtWide = 3;
    long doubted;

    private static Row with(Row row, int k, int count) {
        int[] counts = row.counts.clone();
        counts[k] = count;
        return new Row(row.legs, counts);
    }

    boolean learn(Row row, RouteJointPlan failed) {
        int stays = row.counts.length;
        int[] spot = failed.trouble(1.0e-5);
        suspect(row, spot);
        for (int width = 0; width <= stays; width++) {
            for (int a = Math.max(width == 0 ? 1 : 0, spot[0] - width + 1); a <= Math.min(stays - Math.max(1, width), spot[1]); a++) {
                int b = a + width - 1;
                if (over.getAsBoolean()) {
                    return true;
                }
                if (width > 0 && a == 1 && row.legs[0].steps.length == 0 && row.counts[0] < 2) {
                    continue;
                }
                if (!open(row, a, b, true)) {
                    double off = refused.get().cost;
                    RouteJointCut wide = LIFTS && width > 0 && level < 2 ? lift.of(row, a, b, refused.get()) : null;
                    if (wide == RouteJointLift.OPENED) {
                        knows(row, a, b + 1);
                        continue;
                    }
                    if (wide != null && wide.forbids(row.legs, row.counts, b + 1)) {
                        cut(wide);
                        return true;
                    }
                    int[] low = row.counts.clone();
                    int[] high = row.counts.clone();
                    int[] ones = row.counts.clone();
                    Arrays.fill(ones, a, b + 1, 1);
                    if (width > CAREFUL && !open(new Row(row.legs, ones), a, b, false)) {
                        low = ones;
                    }
                    for (int k = a; k <= b; k++) {
                        if (LEAPS && low[k] > 2 && !open(with(new Row(row.legs, low), k, 1), a, b, width <= CAREFUL)
                                && (!BETWEEN || low[k] == 3 && !open(with(new Row(row.legs, low), k, 2), a, b, width <= CAREFUL) || low[k] > 3 && !open(with(new Row(row.legs, low), k, (1 + low[k]) / 2), a, b, width <= CAREFUL) && !open(with(new Row(row.legs, low), k, (3 + low[k]) / 4 + 1), a, b, width <= CAREFUL))) {
                            low[k] = 1;
                        }
                        while (low[k] > 1 && !open(with(new Row(row.legs, low), k, low[k] - 1), a, b, width <= CAREFUL)) {
                            low[k]--;
                        }
                        boolean more = width <= (thin ? THIN_SURE : SURE) && high[k] < row.legs[k].to.highest;
                        for (int step = 1; STEPPED && more && high[k] + step < row.legs[k].to.highest; step *= 2) {
                            more = !open(with(new Row(row.legs, high), k, high[k] + step), a, b, width <= CAREFUL);
                        }
                        if (more && !open(with(new Row(row.legs, high), k, row.legs[k].to.highest), a, b, width <= CAREFUL)) {
                            high[k] = row.legs[k].to.highest;
                        }
                        for (int end = row.legs[k].to.highest; LEAPS && width <= (thin ? THIN_SURE : SURE) && high[k] + 2 < end; ) {
                            int middle = (high[k] + end) / 2;
                            if (open(with(new Row(row.legs, high), k, middle), a, b, width <= CAREFUL)) {
                                end = middle;
                            } else {
                                high[k] = middle;
                            }
                        }
                        while (width <= (thin ? THIN_SURE : SURE) && high[k] < row.legs[k].to.highest && !open(with(new Row(row.legs, high), k, high[k] + 1), a, b, width <= CAREFUL)) {
                            high[k]++;
                        }
                    }
                    if (BETWEEN) {
                        between(row, high, a, b, width <= CAREFUL);
                    }
                    while (!Arrays.equals(high, row.counts) && open(new Row(row.legs, high), a, b, true)) {
                        for (int k = a; k <= b; k++) {
                            high[k] = (high[k] + row.counts[k]) / 2;
                        }
                    }
                    int[] legs = new int[width + 1];
                    for (int i = 0; i <= width; i++) {
                        legs[i] = row.legs[a + i].id;
                    }
                    RouteJointCut own = new RouteJointCut(legs, Arrays.copyOfRange(low, a, b + 1), Arrays.copyOfRange(high, a, b + 1));
                    RouteJointCut sum = TOTALS && width >= TOTALS_FROM && off >= FAR_OFF ? total(row, a, b, own, off) : own;
                    if (sum != own) {
                        cut(sum);
                        return true;
                    }
                    if (STRETCHED && width > SURE && off >= FAR_OFF) {
                        int[] far = stretched(row, high, a, b);
                        if (far != null) {
                            RouteJointCut box = own;
                            high = far;
                            own = new RouteJointCut(legs, Arrays.copyOfRange(low, a, b + 1), Arrays.copyOfRange(high, a, b + 1));
                            own.guess = true;
                            own.own = box;
                        }
                    }
                    if (SPLITS) {
                        own = split(new Row(row.legs, high), low, a, b, own);
                    }
                    own = FAMILIES && off >= FAR_OFF ? family(new Row(row.legs.clone(), high), a, b, own) : own;
                    cut(own);
                    if (!own.guess) {
                        again(legs, Arrays.copyOfRange(low, a, b + 1), Arrays.copyOfRange(high, a, b + 1));
                    }
                    return true;
                }
            }
        }
        return false;
    }

    private void between(Row row, int[] high, int a, int b, boolean patient) {
        int wide = 0;
        for (int k = a; k <= b; k++) {
            wide += high[k] > row.counts[k] ? 1 : 0;
        }
        for (int k = b; wide > 1 && k > a; k--) {
            for (int step = 1; row.counts[k] + step < high[k]; step *= 2) {
                if (open(with(row, k, row.counts[k] + step), a, b, patient)) {
                    high[k] = row.counts[k] + step - 1;
                    betweens++;
                }
            }
        }
    }

    private double cost(Row row, int[] counts, int a, int b) {
        Row asked = new Row(row.legs, counts);
        if (told(asked, a, b)) {
            return 0.0;
        }
        int from = Math.max(0, a - 1);
        RouteJointPlan p = plan(asked.part(from, Math.min(row.legs.length - 1, b + 2)), 0);
        p.window(a - from, b - from);
        windows++;
        if (clean(p)) {
            knows(asked, a, b + 1);
            return 0.0;
        }
        return p.cost;
    }

    private static int[] moved(int[] counts, int from, int to) {
        int[] out = counts.clone();
        if (from >= 0) {
            out[from]--;
        }
        if (to >= 0) {
            out[to]++;
        }
        return out;
    }

    private RouteJointCut total(Row row, int a, int b, RouteJointCut own, double off) {
        int size = b - a + 1;
        int[] now = row.counts.clone();
        int[] closed = null;
        double cost = off;
        int looks = 0;
        boolean rising = true;
        while (looks < TOTAL_LOOKS && !over.getAsBoolean()) {
            double[] more = new double[size];
            int best = -1;
            for (int k = 0; k < size; k++) {
                boolean fixed = row.legs[a + k].to.springs || now[a + k] >= row.legs[a + k].to.highest;
                more[k] = fixed ? Double.MAX_VALUE : cost(row, moved(now, -1, a + k), a, b);
                looks++;
                best = !fixed && (best < 0 || more[k] < more[best]) ? k : best;
            }
            if (best < 0) {
                break;
            }
            double gain = Math.sqrt(cost) - Math.sqrt(more[best]);
            int jump = gain <= 0.0 ? 1 : (int) (Math.sqrt(more[best]) / gain);
            if (rising && more[best] > 0.0 && jump > 1) {
                now = now.clone();
                int left = Math.min(jump, TOTAL_JUMP);
                double[] order = more.clone();
                while (left > 0) {
                    int to = -1;
                    for (int k = 0; k < size; k++) {
                        to = order[k] < cost && (to < 0 || order[k] < order[to]) ? k : to;
                    }
                    if (to < 0) {
                        break;
                    }
                    order[to] = Double.MAX_VALUE;
                    int add = Math.min((left + 1) / 2, row.legs[a + to].to.highest - now[a + to]);
                    now[a + to] += add;
                    left -= add;
                }
                double before = cost;
                cost = cost(row, now, a, b);
                looks++;
                if (cost > 0.0 && cost < before) {
                    continue;
                }
                if (cost > 0.0) {
                    break;
                }
            } else if (more[best] == 0.0) {
                now = moved(now, -1, a + best);
                cost = 0.0;
            }
            rising = false;
            if (cost > 0.0) {
                now = moved(now, -1, a + best);
                cost = more[best];
                continue;
            }
            boolean lower = true;
            while (lower && looks < TOTAL_LOOKS) {
                lower = false;
                double[] less = new double[size];
                int least = -1;
                for (int k = 0; k < size && !lower; k++) {
                    less[k] = row.legs[a + k].to.springs || now[a + k] < 2 ? Double.MAX_VALUE : cost(row, moved(now, a + k, -1), a, b);
                    looks++;
                    least = less[k] < Double.MAX_VALUE && (least < 0 || less[k] < less[least]) ? k : least;
                    lower = less[k] == 0.0;
                }
                if (lower) {
                    now = moved(now, a + least, -1);
                    continue;
                }
                if (least < 0) {
                    break;
                }
                int[] under = moved(now, a + least, -1);
                double at = less[least];
                while (looks < TOTAL_LOOKS && at > 0.0) {
                    int[] next = null;
                    double nextCost = at * TOTAL_GAIN;
                    for (int j = 0; j < size; j++) {
                        if (row.legs[a + j].to.springs || under[a + j] >= row.legs[a + j].to.highest) {
                            continue;
                        }
                        int[] up = moved(under, -1, a + j);
                        for (int i = 0; i < size; i++) {
                            if (i == j || row.legs[a + i].to.springs || under[a + i] < 2 || less[i] >= TOTAL_FAR * at) {
                                continue;
                            }
                            int[] other = moved(up, a + i, -1);
                            double c = cost(row, other, a, b);
                            looks++;
                            if (c < nextCost) {
                                next = other;
                                nextCost = c;
                            }
                        }
                    }
                    if (next == null) {
                        closed = under;
                        break;
                    }
                    under = next;
                    at = nextCost;
                }
                if (at == 0.0) {
                    now = under;
                    lower = true;
                }
            }
            suggest(row, now, a, b);
            break;
        }
        totals++;
        totalLooks += looks;
        if (closed == null) {
            return own;
        }
        int sum = 0;
        int had = 0;
        for (int k = a; k <= b; k++) {
            sum += closed[k];
            had += row.counts[k];
        }
        if (had > sum) {
            return own;
        }
        double[][][] value = new double[own.legs.length][1][];
        value[0][0] = new double[]{sum + 0.5};
        for (int i = 1; i < value.length; i++) {
            double[] v = new double[Math.min(sum, row.legs[a + i - 1].to.highest)];
            for (int c = 1; c <= v.length; c++) {
                v[c - 1] = -c;
            }
            value[i][0] = v;
        }
        RouteJointCut out = new RouteJointCut(own.legs, value);
        out.guess = true;
        out.own = own;
        return FAMILIES ? family(new Row(row.legs.clone(), closed), a, b, out) : out;
    }

    private synchronized void suggest(Row row, int[] counts, int a, int b) {
        suggested.add(new Row(row.legs, counts));
        for (Row real : landed) {
            for (int at = 0; at + b + 1 - a < real.legs.length; at++) {
                boolean same = true;
                for (int i = 0; i <= b + 1 - a && same; i++) {
                    same = real.legs[at + i] == row.legs[a + i];
                }
                if (same) {
                    int[] own = real.counts.clone();
                    System.arraycopy(counts, a, own, at, b + 1 - a);
                    suggested.add(new Row(real.legs, own));
                }
            }
        }
    }

    private synchronized Row suggested(int below) {
        Row best = null;
        for (Row row : suggested) {
            best = row.ticks() < below && (best == null || row.ticks() < best.ticks()) && open(row) ? row : best;
        }
        suggested.clear();
        if (best != null) {
            best.claim = claim(best, 0, best.counts.length - 1);
            taken.add(best.claim);
        }
        return best;
    }

    private int[] stretched(Row row, int[] high, int a, int b) {
        for (int more = NEVER; more > 1; more = more == NEVER ? 8 : more / 2) {
            int[] far = high.clone();
            for (int k = a; k <= b; k++) {
                far[k] = Math.max(high[k], Math.min(row.legs[k].to.highest, high[k] + more));
            }
            if (!Arrays.equals(far, high) && !open(new Row(row.legs, far), a, b, false) && refused.get().cost >= FAR_OFF) {
                return far;
            }
        }
        return null;
    }

    private RouteJointCut split(Row row, int[] low, int a, int b, RouteJointCut own) {
        for (int j = a; j < b; j++) {
            RouteJointScript.Step[] steps = row.legs[j + 1].steps;
            int sum = row.counts[j] + row.counts[j + 1];
            if (steps.length != 1 || steps[0].jump || !closed(row, j, sum, a, b)) {
                continue;
            }
            int most = row.legs[j].to.highest + row.legs[j + 1].to.highest;
            for (int step = 4; step > 0; step /= 2) {
                if (sum + step <= most && closed(row, j, sum + step, a, b)) {
                    sum += step;
                }
            }
            double[][][] value = new double[own.legs.length][1][];
            value[0][0] = new double[]{sum + 0.5};
            for (int i = 1; i < value.length; i++) {
                int k = a + i - 1;
                boolean shared = k == j || k == j + 1;
                double[] v = new double[shared ? Math.min(sum - 1, row.legs[k].to.highest) : row.counts[k]];
                for (int c = 1; c <= v.length; c++) {
                    v[c - 1] = shared ? -c : c >= low[k] ? 0.0 : RouteJointCut.OUT;
                }
                value[i][0] = v;
            }
            RouteJointCut out = new RouteJointCut(own.legs, value);
            out.guess = true;
            out.own = own;
            return out;
        }
        return own;
    }

    private boolean closed(Row row, int j, int sum, int a, int b) {
        int first = row.legs[j].to.highest;
        int second = row.legs[j + 1].to.highest;
        int least = Math.max(1, sum - second);
        int most = Math.min(first, sum - 1);
        int[] asked = {(least + most) / 2, least, most};
        for (int c : asked) {
            if (open(with(with(row, j, c), j + 1, sum - c), a, b, false)) {
                return false;
            }
        }
        return true;
    }

    private RouteJointCut family(Row row, int a, int b, RouteJointCut own) {
        int[][] ids = new int[own.legs.length][];
        double[][][] value = new double[ids.length][][];
        boolean more = false;
        for (int i = 0; i < ids.length; i++) {
            Leg base = row.legs[a + i];
            List<Leg> kin = new ArrayList<Leg>();
            for (Leg leg : base.from.out) {
                if (leg.to == base.to && leg != base) {
                    kin.add(leg);
                }
            }
            kin.sort((p, q) -> p.steps.length - q.steps.length);
            int sure = 0;
            while (sure < kin.size() && kin.get(sure).steps.length <= base.steps.length) {
                sure++;
            }
            int at = kin.size();
            for (int k = 0; k < FAMILY_LOOKS && at > sure; k++) {
                Leg last = kin.get(at - 1);
                row.legs[a + i] = last;
                if (!open(row, a, b, false) && refused.get().cost >= FAR_OFF) {
                    sure = at;
                    base = last;
                } else {
                    at = (sure + at) / 2;
                }
            }
            List<Leg> all = new ArrayList<Leg>();
            for (int k = 0; k < sure; k++) {
                row.legs[a + i] = kin.get(k);
                if (kin.get(k) == base || !told(row, a, b)) {
                    all.add(kin.get(k));
                }
            }
            row.legs[a + i] = base;
            ids[i] = new int[all.size() + 1];
            value[i] = new double[ids[i].length][];
            for (int k = 0; k < ids[i].length; k++) {
                ids[i][k] = k == 0 ? own.legs[i][0] : all.get(k - 1).id;
                value[i][k] = own.value[i][0];
            }
            more |= !all.isEmpty();
        }
        if (!more) {
            return own;
        }
        RouteJointCut out = new RouteJointCut(ids, value);
        out.guess = true;
        out.own = own;
        families++;
        return out;
    }

    double[] wish(Row row, int k) {
        if (row.counts[k] < 2) {
            return null;
        }
        Row sooner = with(row, k, row.counts[k] - 1);
        exact(true);
        RouteJointPlan plan = best(sooner, FREE, lessons(sooner), false);
        int from = 0;
        int to = row.legs[0].steps.length;
        for (int i = 0; i <= k; i++) {
            from = i == k - 1 ? to : from;
            to += row.counts[i] - 1 + row.legs[i + 1].steps.length;
        }
        return new double[]{from, to, to - from - 1, Math.sqrt(plan.cost), plan.x[to - 1], plan.z[to - 1], plan.chain.goneX[to - 1], plan.chain.goneZ[to - 1]};
    }

    RouteJointPlan solve(Row row) {
        long began = System.nanoTime();
        RouteJointPlan plan = whole(row, false);
        wholeNanos.addAndGet(System.nanoTime() - began);
        began = System.nanoTime();
        boolean learnt = plan.cost < CLEAN || learn(row, plan);
        learnNanos.addAndGet(System.nanoTime() - began);
        if (!learnt) {
            plan = whole(row, true);
            if (plan.cost >= CLEAN) {
                close(row);
            }
        }
        return plan;
    }

    void close(Row row) {
        int[] legs = new int[row.legs.length];
        for (int i = 0; i < legs.length; i++) {
            legs[i] = row.legs[i].id;
        }
        cut(new RouteJointCut(legs, row.counts.clone(), row.counts.clone()));
    }

    private synchronized boolean real(RouteJointCut cut) {
        for (Row row : landed) {
            if (cut.forbids(row)) {
                return true;
            }
        }
        return false;
    }

    private synchronized void again(int[] legs, int[] low, int[] high) {
        if (REPEATS <= 0) {
            return;
        }
        String key = Arrays.toString(legs);
        int[][] had = repeated.get(key);
        if (had == null) {
            repeated.put(key, new int[][]{low, high, {1, REPEATS}});
            return;
        }
        for (int i = 0; i < low.length; i++) {
            had[0][i] = Math.min(had[0][i], low[i]);
            had[1][i] = Math.max(had[1][i], high[i]);
        }
        if (++had[2][0] < had[2][1]) {
            return;
        }
        int[] most = had[1].clone();
        for (int i = 0; i < most.length; i++) {
            most[i] += had[2][1] / REPEATS;
        }
        had[2][0] = 0;
        had[2][1] *= 2;
        RouteJointCut cut = new RouteJointCut(legs, had[0].clone(), most);
        if (!real(cut)) {
            cut.guess = true;
            cut(cut);
            putOff++;
        }
    }

    void suspect(Row row, int broke) {
        int t = 0;
        int a = 0;
        while (a < row.counts.length && t + row.legs[a].steps.length + row.counts[a] - 1 <= broke) {
            t += row.legs[a].steps.length + row.counts[a] - 1;
            a++;
        }
        int b = Math.min(row.legs.length - 1, a + SUSPECTS);
        if (SUSPECTS <= 0 || broke < 0) {
            return;
        }
        while (b > a && b - a < row.legs.length - 1) {
            int[] legs = new int[b - a + 1];
            for (int i = a; i <= b; i++) {
                legs[i - a] = row.legs[i].id;
            }
            int[] counts = Arrays.copyOfRange(row.counts, a, b);
            RouteJointCut cut = new RouteJointCut(legs, counts, counts.clone());
            if (!real(cut)) {
                cut.guess = true;
                cut(cut);
                return;
            }
            if (b < row.legs.length - 1) {
                b++;
            } else {
                a--;
            }
        }
    }

    synchronized boolean forgive() {
        boolean first = forgive(firstCuts);
        return forgive(thinCuts) || first;
    }

    private static boolean forgive(List<RouteJointCut> all) {
        List<RouteJointCut> own = new ArrayList<RouteJointCut>();
        for (RouteJointCut cut : all) {
            if (cut.guess && cut.own != null) {
                own.add(cut.own);
            }
        }
        boolean out = all.removeIf(cut -> cut.guess);
        all.addAll(own);
        return out;
    }
}
