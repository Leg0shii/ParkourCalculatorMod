package de.legoshi.parkourcalc.core.routesearch;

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
import java.util.PriorityQueue;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

final class RouteJointPool {

    private static final double[] PRICES = prices(System.getProperty("pkc.route.jointPrices", "9,30"));
    private static final int[] NONE = new int[0];
    private static final int MOST_LOOKS = 400000;
    private static final double RUSH = Double.parseDouble(System.getProperty("pkc.route.jointRush", "1.01"));
    private long lookSum;
    private final Object picking = new Object();
    private int seenCuts;
    final int[] widths = new int[9];
    private static final double KIN = Double.parseDouble(System.getProperty("pkc.route.jointKin", "0"));
    private static final double MOST_KIN = 4.0;
    private final Map<Long, int[]> kin = new ConcurrentHashMap<Long, int[]>();
    private final Map<Long, List<Cut>> pairs = new HashMap<Long, List<Cut>>();
    private final Set<Integer> single = new HashSet<Integer>();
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
    private static final double SAME_HEIGHT = 1.0e-6;
    private static final int AHEAD = 2;
    private static final double HIGHEST = 1.3;
    private static final double APART = 1.0;
    private static final double FARTHEST = 12.0;
    private static final int NEVER = 1 << 20;

    static final class Node {
        final int id;
        final double height;
        final boolean springs;
        final double x;
        final double z;
        final RouteJointScript.Step run;
        final List<Leg> out = new CopyOnWriteArrayList<Leg>();
        int highest = 1;
        int least = NEVER;
        int soonest = NEVER;
        int rest = NEVER;
        int rank;
        int visited;
        Row best;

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
                    far = Math.max(far, Math.hypot(otherPath[t][0] - had[0][t][0], otherPath[t][1] - had[0][t][1]));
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
        final Leg[] legs;
        final int[] counts;
        final int offset;
        Cut claim;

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

    static final class Cut {
        final int[] legs;
        final int[] least;
        final int[] most;
        int shapes;

        Cut(int[] legs, int[] least, int[] most) {
            this.legs = legs;
            this.least = least;
            this.most = most;
        }

        boolean forbids(Leg[] row, int[] counts, int last) {
            int from = last - legs.length + 1;
            if (from < 0) {
                return false;
            }
            for (int i = legs.length - 1; i >= 0; i--) {
                Leg leg = row[from + i];
                if (leg == null || leg.id != legs[i]) {
                    return false;
                }
                if (i > 0 && (counts[from + i - 1] < least[i - 1] || counts[from + i - 1] > most[i - 1])) {
                    return false;
                }
            }
            return true;
        }
    }

    final FastWorld world;
    final FastWorld[] worlds;
    final FastPlayer start;
    private final double[] goal;
    private final Node source = new Node(0, 0.0, false, 0.0, 0.0, null);
    private final Node sink = new Node(1, 0.0, false, 0.0, 0.0, null);
    private final List<Node> nodes = new ArrayList<Node>();
    private final Map<String, Leg> known = new HashMap<String, Leg>();
    private final Map<Integer, List<Cut>> firstCuts = new HashMap<Integer, List<Cut>>();
    private final Map<Integer, List<Cut>> thinCuts = new HashMap<Integer, List<Cut>>();
    private Map<Integer, List<Cut>> cuts = firstCuts;
    private boolean thin;
    private final Map<List<Integer>, List<int[]>> open = new HashMap<List<Integer>, List<int[]>>();
    private final Map<List<Integer>, double[][][]> ground = new ConcurrentHashMap<List<Integer>, double[][][]>();
    private Leg[] rowLegs = new Leg[16];
    private int[] rowCounts = new int[16];
    private int bestSum;
    private Row bestRow;
    private boolean stale = true;
    private final List<Leg> byId = new ArrayList<Leg>();
    private double price;
    private int asked;
    int askedAgain;
    int shaken;
    int level;
    boolean looking;
    private int visit;
    private int looks;
    private final ThreadLocal<Boolean> exact = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private final List<Cut> taken = new ArrayList<Cut>();
    int cutCount;
    int freshTried;
    int freshKept;
    int catchTried;
    int catchKept;
    private final Set<String> tried = new HashSet<String>();
    final AtomicLong wholeNanos = new AtomicLong();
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
        sink.least = 0;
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

    synchronized Row row(int[] keys, float[] yaws, boolean arrives) {
        RouteJointScript s = new RouteJointScript(world, worlds, start, keys, yaws);
        if (!s.whole || s.stays.isEmpty() || !arrives && s.last == null) {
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
        stale = true;
        if (!looking) {
            wrong(firstCuts, row);
            wrong(thinCuts, row);
        }
        return row;
    }

    private void wrong(Map<Integer, List<Cut>> all, Row row) {
        for (int i = 0; i < row.legs.length; i++) {
            List<Cut> list = all.get(row.legs[i].id);
            for (int c = list == null ? -1 : list.size() - 1; c >= 0; c--) {
                if (list.get(c).forbids(row.legs, row.counts, i)) {
                    list.remove(c);
                    askedAgain++;
                }
            }
        }
    }

    private int shapes(int[] legs) {
        int sum = 0;
        for (int id : legs) {
            sum += byId.get(id).shapes.size();
        }
        return sum;
    }

    synchronized boolean outdated() {
        int before = askedAgain;
        for (List<Cut> list : cuts.values()) {
            for (int c = list.size() - 1; c >= 0; c--) {
                if (shapes(list.get(c).legs) > list.get(c).shapes) {
                    list.remove(c);
                    askedAgain++;
                }
            }
        }
        stale |= askedAgain > before;
        return askedAgain > before;
    }

    String forbids(Row row) {
        StringBuilder out = new StringBuilder(thin ? " thin pass" : " first pass");
        for (int kind = 0; kind < 2; kind++) {
            for (List<Cut> list : (kind == 0 ? firstCuts : thinCuts).values()) {
                for (Cut cut : list) {
                    for (int i = 0; i < row.legs.length; i++) {
                        if (cut.forbids(row.legs, row.counts, i)) {
                            out.append(kind == 0 ? " first" : " thin").append(" legs ").append(Arrays.toString(cut.legs)).append(" least ").append(Arrays.toString(cut.least)).append(" most ").append(Arrays.toString(cut.most)).append(" at ").append(i).append(';');
                        }
                    }
                }
            }
        }
        return out.toString();
    }

    private Leg leg(Node from, Node to, RouteJointScript s, int a, int b) {
        RouteJointScript.Step[] steps = Arrays.copyOfRange(s.steps, a, b);
        return leg(from, to, from == source ? steps : RouteJointScript.paced(start, steps, false), Arrays.copyOfRange(s.path, a, b + 1), Arrays.copyOfRange(s.thrust, a, b), -1);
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
        stale = true;
        return true;
    }

    synchronized boolean thin(boolean to) {
        level = to ? level : 0;
        if (thin == to || to && THIN_MARGIN <= 0.0) {
            return false;
        }
        thin = to;
        cuts = to ? thinCuts : firstCuts;
        stale = true;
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

        Climbs(Node from, Node to, int like, List<RouteJointCatch.Way> ways) {
            this.from = from;
            this.to = to;
            this.like = like;
            this.ways = new ArrayList<RouteJointCatch.Way>(ways);
            this.ways.sort((a, b) -> a.steps.length - b.steps.length);
        }
    }

    private void climb(Climbs c, RouteJointCatch.Way way) {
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
        }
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
            if (c.ways.isEmpty()) {
                it.remove();
                continue;
            }
            if (c.from.soonest + c.ways.get(0).steps.length + c.to.rest >= below) {
                continue;
            }
            c.rank = c.ways.get(0).steps.length - c.usual + (c.on ? 0 : OFF_ROW);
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
            c.on = on.contains(c.from) && on.contains(c.to);
            c.usual = NEVER;
            for (Leg leg : c.from.out) {
                c.usual = leg.to == c.to ? Math.min(c.usual, leg.steps.length) : c.usual;
            }
            c.usual = c.usual >= NEVER ? c.ways.isEmpty() ? 0 : c.ways.get(0).steps.length : c.usual;
        }
    }

    private synchronized void hop(List<Leg> found, int below) {
        reach(found);
        for (Node a : nodes) {
            for (Node b : nodes) {
                int at = a.soonest;
                if (a == b || a.run == null || b.run == null || a.springs || b.springs || at >= NEVER || b.rest >= NEVER || at + b.rest >= below || reaches(b, a)) {
                    continue;
                }
                double[] from = {a.x, a.z};
                double[] to = {b.x, b.z};
                double far = Double.MAX_VALUE;
                for (Leg out : a.out) {
                    for (Leg in : found) {
                        double[] p = out.path[0];
                        double[] q = in.path[in.steps.length];
                        double d = in.to == b ? Math.hypot(p[0] - q[0], p[1] - q[1]) : far;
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
                    if (at + way.steps.length + b.rest >= below || known.containsKey(key) || !tried.add(key)) {
                        ways.remove(i);
                    }
                }
                if (!ways.isEmpty()) {
                    climbs.add(new Climbs(a, b, -1, ways));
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
            RouteJointCatch.Way way;
            synchronized (this) {
                c = nearest(below);
                if (c == null) {
                    break;
                }
                way = c.ways.remove(0);
            }
            climb(c, way);
        }
        varyNanos.addAndGet(System.nanoTime() - began);
        synchronized (this) {
            if (last && hops && nearest(below) == null) {
                hop(found, below);
            }
            stale |= known.size() > before;
            return known.size() > before || nearest(below) != null;
        }
    }

    private void vary(Leg leg) {
        RouteJointCatch.Way bare = RouteJointCatch.bare(leg.steps, leg.path, leg.thrust);
        List<RouteJointCatch.Way> ways = RouteJointCatch.others(world, leg.steps, leg.path, leg.thrust, leg.from == source && start.motionY < 0.0 && !start.onGround ? start.motionY : Double.NaN, leg.steps.length - 1);
        if (roofs && leg.from != source) {
            ways.addAll(RouteJointHop.roofed(world, leg.steps, leg.path, leg.from.run));
        }
        synchronized (this) {
            if (bare != null) {
                leg(leg.from, leg.to, bare.steps, bare.path, bare.thrust, leg.id).varied = true;
            }
            if (!ways.isEmpty()) {
                climbs.add(new Climbs(leg.from, leg.to, leg.id, ways));
            }
        }
    }

    boolean fresh(Row row, int most, long until) {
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
                        stale |= known.size() > before;
                        return true;
                    }
                    Leg out = row.legs[j + 1];
                    Node d = row.legs[j].to;
                    if (d.springs || d == a || Math.abs(top[0] - a.height) < SAME_HEIGHT && Math.hypot(top[1] - a.x, top[2] - a.z) < SAME_PLACE
                            || Math.abs(top[0] - d.height) < SAME_HEIGHT && Math.hypot(top[1] - d.x, top[2] - d.z) < SAME_PLACE
                            || !tried.add(a.id + " " + d.id + " " + Math.round(top[0] * 1000.0) + " " + Math.round(top[1]) + " " + Math.round(top[2]))) {
                        continue;
                    }
                    int room = arrives[j] - at + most;
                    passes(in, a, top, d, out, row.legs[i].path[0], row.legs[j].path[row.legs[j].steps.length], room);
                }
            }
        }
        stale |= known.size() > before;
        return known.size() > before;
    }

    private void passes(Leg in, Node a, double[] top, Node d, Leg out, double[] from, double[] to, int room) {
        double[] middle = {top[1], top[2]};
        RouteJointScript.Step run = RouteJointScript.ground(start, top[0], top[3], in.steps.length == 0 ? 0 : in.steps[in.steps.length - 1].tick);
        for (int first = 0; first < 2; first++) {
            RouteJointCatch.Way one = RouteJointHop.way(a.run, top[0], first == 0, from, middle);
            if (one == null || one.steps.length >= room) {
                continue;
            }
            for (int second = 0; second < 2; second++) {
                RouteJointCatch.Way two = RouteJointHop.way(run, d.height, second == 0, middle, to);
                int spare = two == null ? -1 : room - one.steps.length - two.steps.length;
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
                seen |= Math.abs(o[0] - b[4]) < SAME_HEIGHT && Math.hypot(o[1] - x, o[2] - z) < APART;
            }
            if (!seen) {
                int cx = RouteJointScript.floor(0.5 * (b[0] + b[3]));
                int cz = RouteJointScript.floor(0.5 * (b[2] + b[5]));
                out.add(new double[]{b[4], x, z, (double) now.at(cx, RouteJointScript.floor(b[4]) - 1, cz).slipperiness * (double) MovementRules.AIR_DRAG});
            }
        }
    }

    private Node node(Node before, double height, boolean springs, double x, double z, RouteJointScript.Step run) {
        Node near = null;
        double best = SAME_PLACE;
        for (Node node : nodes) {
            if (node == source || node == sink || node == before || node.springs != springs || Math.abs(node.height - height) > SAME_HEIGHT) {
                continue;
            }
            double far = Math.hypot(node.x - x, node.z - z);
            if (far < best && !reaches(node, before)) {
                best = far;
                near = node;
            }
        }
        if (near == null) {
            near = new Node(nodes.size(), height, springs, x, z, run);
            nodes.add(near);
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

    private double after(Leg leg, int count, Leg next) {
        boolean seen = next.place < leg.least.length && leg.least[next.place] > 0 && count >= leg.least[next.place];
        return count - 1 + next.steps.length + (seen ? 0.0 : price * doubt(leg, next));
    }

    private double doubt(Leg leg, Leg next) {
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

    private static int seen(Leg leg, Leg next) {
        return next.place < leg.least.length ? leg.least[next.place] : 0;
    }

    private static long pair(Leg leg, Leg next) {
        return (long) leg.id << 32 | next.id;
    }

    private static boolean within(List<Cut> two, int count) {
        for (int i = 0; two != null && i < two.size(); i++) {
            if (count >= two.get(i).least[0] && count <= two.get(i).most[0]) {
                return true;
            }
        }
        return false;
    }

    private void index(List<Cut> all) {
        pairs.clear();
        single.clear();
        for (Cut cut : all) {
            if (cut.legs.length == 1) {
                single.add(cut.legs[0]);
            } else if (cut.legs.length == 2) {
                long key = (long) cut.legs[0] << 32 | cut.legs[1];
                List<Cut> had = pairs.get(key);
                if (had == null) {
                    had = new ArrayList<Cut>(2);
                    pairs.put(key, had);
                }
                had.add(cut);
            }
        }
    }

    private void ahead(Leg leg, Set<Leg> sure) {
        if (!sure.add(leg)) {
            return;
        }
        leg.rest = leg.to == sink ? 0.0 : 1.0e9;
        leg.ticks = leg.to == sink ? 0 : NEVER;
        for (Leg next : leg.to.out) {
            ahead(next, sure);
            if (next.rest >= 1.0e9) {
                continue;
            }
            if (single.contains(next.id)) {
                continue;
            }
            List<Cut> two = pairs.get(pair(leg, next));
            for (int k = -2; k < (two == null ? 0 : two.size()); k++) {
                int c = k == -2 ? 1 : k == -1 ? seen(leg, next) : two.get(k).most[0] + 1;
                if (c > 0 && c <= leg.to.highest && !within(two, c)) {
                    leg.rest = Math.min(leg.rest, after(leg, c, next) + next.rest);
                    leg.ticks = Math.min(leg.ticks, c - 1 + next.steps.length + next.ticks);
                }
            }
        }
    }

    int least() {
        synchronized (picking) {
            index(all());
            Set<Leg> sure = new HashSet<Leg>();
            int out = NEVER;
            for (Leg leg : source.out) {
                ahead(leg, sure);
                out = single.contains(leg.id) ? out : Math.min(out, leg.steps.length + leg.ticks);
            }
            return out;
        }
    }

    private Row likely(int below, List<Cut> all) {
        index(all);
        Set<Leg> sure = new HashSet<Leg>();
        List<Leg> firsts = new ArrayList<Leg>();
        for (Leg leg : source.out) {
            ahead(leg, sure);
            if (leg.rest < 1.0e9 && !single.contains(leg.id)) {
                firsts.add(leg);
            }
        }
        return cheapest(firsts, below, all);
    }

    private static final class Label {
        final Label before;
        final Leg leg;
        final int count;
        final int depth;
        final double cost;
        final double guess;
        final int ticks;
        final int[] halves;

        Label(Label before, Leg leg, int count, double cost, int ticks, int[] halves) {
            this.before = before;
            this.leg = leg;
            this.count = count;
            this.depth = before == null ? 0 : before.depth + 1;
            this.cost = cost;
            this.guess = cost + RUSH * leg.rest;
            this.ticks = ticks;
            this.halves = halves;
        }

        Row row() {
            Leg[] legs = new Leg[depth + 1];
            int[] counts = new int[depth];
            Label at = this;
            for (int i = depth; i >= 0; i--) {
                legs[i] = at.leg;
                if (i > 0) {
                    counts[i - 1] = at.count;
                }
                at = at.before;
            }
            return new Row(legs, counts);
        }
    }

    private static final class Spot {
        final int leg;
        final int[] halves;

        Spot(int leg, int[] halves) {
            this.leg = leg;
            this.halves = halves;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Spot && ((Spot) other).leg == leg && Arrays.equals(((Spot) other).halves, halves);
        }

        @Override
        public int hashCode() {
            return 31 * leg + Arrays.hashCode(halves);
        }
    }

    private Row cheapest(List<Leg> firsts, int below, List<Cut> all) {
        Map<Integer, List<Integer>> begins = new HashMap<Integer, List<Integer>>();
        for (int i = 0; i < all.size(); i++) {
            List<Integer> at = begins.get(all.get(i).legs[0]);
            if (at == null) {
                at = new ArrayList<Integer>();
                begins.put(all.get(i).legs[0], at);
            }
            at.add(i);
        }
        int[][] kept = new int[byId.size()][];
        PriorityQueue<Label> open = new PriorityQueue<Label>(64, (a, b) -> a.guess != b.guess ? Double.compare(a.guess, b.guess) : b.depth - a.depth);
        Map<Spot, List<Label>> seen = new HashMap<Spot, List<Label>>();
        for (Leg leg : firsts) {
            if (leg.steps.length + leg.ticks < below) {
                offer(open, seen, new Label(null, leg, 0, leg.steps.length, leg.steps.length, starts(begins, leg, kept)));
            }
        }
        for (looks = 0; !open.isEmpty() && looks < MOST_LOOKS; looks++) {
            lookSum++;
            Label now = open.poll();
            if (now.leg.to == sink) {
                return now.row();
            }
            for (Leg next : now.leg.to.out) {
                int highest = Math.min(now.leg.to.highest, below - now.ticks - next.steps.length - next.ticks);
                if (next.rest >= 1.0e9 || highest < 1 || single.contains(next.id)) {
                    continue;
                }
                int[] live = live(all, now.halves, next);
                int[] starts = starts(begins, next, kept);
                int known = seen(now.leg, next);
                for (int k = -2; k < live.length; k++) {
                    int c = k == -2 ? 1 : k == -1 ? known : all.get(live[k] >> 8).most[live[k] & 255] + 1;
                    int[] halves = c < 1 || c > highest || k == -1 && c == 1 ? null : halves(all, live, starts, c);
                    if (halves != null) {
                        offer(open, seen, new Label(now, next, c, now.cost + after(now.leg, c, next), now.ticks + c - 1 + next.steps.length, halves));
                    }
                }
            }
        }
        return null;
    }

    private static void offer(PriorityQueue<Label> open, Map<Spot, List<Label>> seen, Label label) {
        Spot spot = new Spot(label.leg.id, label.halves);
        List<Label> had = seen.get(spot);
        if (had == null) {
            had = new ArrayList<Label>(2);
            seen.put(spot, had);
        }
        for (Label other : had) {
            if (other.cost <= label.cost && other.ticks <= label.ticks) {
                return;
            }
        }
        had.add(label);
        open.add(label);
    }

    private static int[] live(List<Cut> all, int[] before, Leg next) {
        int size = 0;
        int[] out = NONE;
        for (int half : before) {
            if (all.get(half >> 8).legs[(half & 255) + 1] == next.id) {
                out = size == 0 ? new int[before.length] : out;
                out[size++] = half;
            }
        }
        return size == out.length ? out : Arrays.copyOf(out, size);
    }

    private static int[] starts(Map<Integer, List<Integer>> begins, Leg next, int[][] kept) {
        if (kept[next.id] != null) {
            return kept[next.id];
        }
        List<Integer> list = begins.get(next.id);
        int[] out = list == null ? NONE : new int[list.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = list.get(i) << 8;
        }
        kept[next.id] = out;
        return out;
    }

    private static int[] halves(List<Cut> all, int[] live, int[] starts, int count) {
        int[] out = live.length == 0 ? starts : new int[live.length + starts.length];
        int size = 0;
        for (int half : live) {
            Cut cut = all.get(half >> 8);
            int at = half & 255;
            if (count < cut.least[at] || count > cut.most[at]) {
                continue;
            }
            if (at + 2 == cut.legs.length) {
                return null;
            }
            out[size++] = half + 1;
        }
        if (live.length == 0) {
            return out;
        }
        System.arraycopy(starts, 0, out, size, starts.length);
        out = Arrays.copyOf(out, size + starts.length);
        Arrays.sort(out);
        return out;
    }

    Row next(int below) {
        if (PRICES.length > 0) {
            return pick(below);
        }
        return first(below);
    }

    private Row pick(int below) {
        synchronized (picking) {
            price = PRICES[asked++ % PRICES.length];
            while (true) {
                List<Cut> all = all();
                Row row = likely(below, all);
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

    private synchronized List<Cut> all() {
        List<Cut> all = new ArrayList<Cut>(taken);
        for (List<Cut> list : cuts.values()) {
            all.addAll(list);
        }
        seenCuts = cutCount;
        return all;
    }

    private boolean open(Row row) {
        for (int i = 0; i < row.legs.length; i++) {
            List<Cut> list = cuts.get(row.legs[i].id);
            for (int c = 0; list != null && c < list.size(); c++) {
                if (list.get(c).forbids(row.legs, row.counts, i)) {
                    return false;
                }
            }
        }
        return true;
    }

    private synchronized Row first(int below) {
        if (stale) {
            for (Node node : nodes) {
                node.rank = -1;
                node.best = null;
                node.least = node == sink ? 0 : NEVER;
            }
            stale = false;
        }
        refresh(source);
        return source.best == null || source.least >= below ? null : source.best;
    }

    private static Cut claim(Row row, int a, int b) {
        int[] legs = new int[b - a + 2];
        for (int i = 0; i < legs.length; i++) {
            legs[i] = row.legs[a + i].id;
        }
        int[] least = new int[b - a + 1];
        Arrays.fill(least, 1);
        return new Cut(legs, least, Arrays.copyOfRange(row.counts, a, b + 1));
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

    private void refresh(Node node) {
        if (node == sink || node.best != null || node.rank == 0) {
            return;
        }
        for (Leg leg : node.out) {
            refresh(leg.to);
        }
        bestSum = NEVER;
        bestRow = null;
        fill(node, 0, 0);
        node.best = bestRow;
        node.least = bestSum;
        node.rank = 0;
    }

    private void fill(Node node, int depth, int sum) {
        if (node == sink) {
            bestSum = sum;
            bestRow = new Row(Arrays.copyOfRange(rowLegs, 1, depth + 1), Arrays.copyOfRange(rowCounts, rowLegs[1].from == source ? 1 : 0, depth));
            return;
        }
        if (depth + 2 >= rowLegs.length) {
            rowLegs = Arrays.copyOf(rowLegs, 2 * rowLegs.length);
            rowCounts = Arrays.copyOf(rowCounts, 2 * rowCounts.length);
        }
        int most = node == source ? 1 : node.highest;
        for (int c = 1; c <= most; c++) {
            boolean any = false;
            for (Leg leg : node.out) {
                int now = sum + c - 1 + leg.steps.length;
                if (now + leg.to.least >= bestSum) {
                    continue;
                }
                any = true;
                rowCounts[depth] = c;
                rowLegs[depth + 1] = leg;
                if (!forbidden(leg, depth + 1)) {
                    fill(leg.to, depth + 1, now);
                }
            }
            if (!any) {
                return;
            }
        }
    }

    private boolean forbidden(Leg leg, int last) {
        List<Cut> list = cuts.get(leg.id);
        if (list == null) {
            return false;
        }
        for (Cut cut : list) {
            int from = last - cut.legs.length + 1;
            if (from < 1) {
                continue;
            }
            boolean hit = true;
            for (int i = cut.legs.length - 1; i >= 0 && hit; i--) {
                hit = rowLegs[from + i].id == cut.legs[i];
                if (hit && i > 0) {
                    int c = rowCounts[from + i - 1];
                    hit = c >= cut.least[i - 1] && c <= cut.most[i - 1];
                }
            }
            if (hit) {
                return true;
            }
        }
        return false;
    }

    private synchronized void cut(Cut cut) {
        int last = cut.legs[cut.legs.length - 1];
        List<Cut> list = cuts.get(last);
        if (list == null) {
            list = new ArrayList<Cut>();
            cuts.put(last, list);
        }
        cut.shapes = shapes(cut.legs);
        widths[Math.min(widths.length - 1, cut.legs.length)]++;
        if (cut.legs.length == 2) {
            kin(byId.get(cut.legs[0]), byId.get(cut.legs[1]), 0);
        }
        list.add(cut);
        cutCount++;
        for (Node node : nodes) {
            if (node.best == null) {
                continue;
            }
            int[] counts = node == source ? node.best.counts : Arrays.copyOfRange(node.best.counts, 1, node.best.counts.length);
            for (int i = 0; i < node.best.legs.length; i++) {
                if (cut.forbids(node.best.legs, counts, i)) {
                    node.best = null;
                    node.rank = -1;
                    break;
                }
            }
        }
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
        RouteJointLand land = land(row, plan, to, 0);
        for (int lean = 1; lean < LEANS && land != null && !land.landed && !land.land(to) && !over.getAsBoolean(); lean++) {
            RouteJointPlan other = plan(row, lean);
            if (other.settle(ENOUGH) < CLEAN && other.jumpsFull(ENOUGH) < CLEAN) {
                land = land(row, other, to, lean);
            }
        }
        return land;
    }

    private RouteJointLand land(Row row, RouteJointPlan plan, RouteGoal to, int lean) {
        RouteJointPlan now = plan;
        RouteJointLand land = null;
        for (int round = 0; round < FIXES && now != null && !over.getAsBoolean(); round++) {
            now.spread(SPREADS);
            land = new RouteJointLand(now);
            if (land.walk(to) || land.broke < 0) {
                return land;
            }
            Map<Integer, Double> forced = new TreeMap<Integer, Double>(now.forced);
            RouteJointPlan next = null;
            for (int side = -1; side <= 1; side += 2) {
                if (side > 0 && land.brokeWide < 1.0e-6) {
                    continue;
                }
                RouteJointPlan p = plan(row, lean);
                p.from(now, null);
                p.forced.putAll(forced);
                p.forced.put(land.broke, land.brokeAt + side * land.brokeWide);
                p.settle(ENOUGH);
                p.jumpsFull(ENOUGH);
                fixes++;
                if (next == null || p.cost < next.cost) {
                    next = p;
                }
            }
            now = next.cost < CLEAN ? next : null;
        }
        return land;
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

    private boolean open(Row row, int a, int b, boolean patient) {
        if (known(row, a, b + 1, -1) || !exact() && known(row, a, b + 1, -2) || thin && known(row, a, b + 1, -3) || thin && !exact() && known(row, a, b + 1, -4)) {
            return true;
        }
        windows++;
        if (holds(row, a, b, patient)) {
            knows(row, a, b + 1);
            return true;
        }
        return false;
    }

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
        return best.cost < CLEAN;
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
                    int[] low = row.counts.clone();
                    int[] high = row.counts.clone();
                    int[] ones = row.counts.clone();
                    Arrays.fill(ones, a, b + 1, 1);
                    if (width > CAREFUL && !open(new Row(row.legs, ones), a, b, false)) {
                        low = ones;
                    }
                    for (int k = a; k <= b; k++) {
                        while (low[k] > 1 && !open(with(new Row(row.legs, low), k, low[k] - 1), a, b, width <= CAREFUL)) {
                            low[k]--;
                        }
                        if (width <= (thin ? THIN_SURE : SURE) && high[k] < row.legs[k].to.highest && !open(with(new Row(row.legs, high), k, row.legs[k].to.highest), a, b, width <= CAREFUL)) {
                            high[k] = row.legs[k].to.highest;
                        }
                        while (width <= (thin ? THIN_SURE : SURE) && high[k] < row.legs[k].to.highest && !open(with(new Row(row.legs, high), k, high[k] + 1), a, b, width <= CAREFUL)) {
                            high[k]++;
                        }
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
                    cut(new Cut(legs, Arrays.copyOfRange(low, a, b + 1), Arrays.copyOfRange(high, a, b + 1)));
                    return true;
                }
            }
        }
        return false;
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
        cut(new Cut(legs, row.counts.clone(), row.counts.clone()));
    }
}
