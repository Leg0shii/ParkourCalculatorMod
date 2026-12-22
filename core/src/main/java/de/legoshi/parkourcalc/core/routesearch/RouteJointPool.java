package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;

final class RouteJointPool {

    static final double CLEAN = 1.0e-10;
    static final double ENOUGH = 1.0e-13;
    static final int SPREADS = 25;
    static final int LEANS = 3;
    private static final int FIXES = 12;
    private static final int MORE = 4;
    private static final double SAME_PLACE = 2.5;
    private static final double SAME_HEIGHT = 1.0e-6;
    private static final int NEVER = 1 << 20;

    static final class Node {
        final int id;
        final double height;
        final boolean springs;
        final double x;
        final double z;
        final RouteJointScript.Step run;
        final List<Leg> out = new ArrayList<Leg>();
        int highest = 1;
        int least = NEVER;
        int rank;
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

        Leg(int id, Node from, Node to, RouteJointScript.Step[] steps, double[][] path, double[][] thrust) {
            this.id = id;
            this.from = from;
            this.to = to;
            this.steps = steps;
            this.path = path;
            this.thrust = thrust;
        }
    }

    static final class Row {
        final Leg[] legs;
        final int[] counts;

        Row(Leg[] legs, int[] counts) {
            this.legs = legs;
            this.counts = counts;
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
    private final Map<Integer, List<Cut>> cuts = new HashMap<Integer, List<Cut>>();
    private final Map<List<Integer>, List<int[]>> open = new HashMap<List<Integer>, List<int[]>>();
    private final Map<List<Integer>, double[][][]> ground = new HashMap<List<Integer>, double[][][]>();
    private Leg[] rowLegs = new Leg[16];
    private int[] rowCounts = new int[16];
    private int bestSum;
    private Row bestRow;
    private boolean stale = true;
    boolean exact;
    int cutCount;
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

    int legs() {
        return known.size();
    }

    int nodes() {
        return nodes.size();
    }

    boolean add(int[] keys, float[] yaws, boolean arrives) {
        return row(keys, yaws, arrives) != null;
    }

    Row row(int[] keys, float[] yaws, boolean arrives) {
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
        exact = true;
        holds(row);
        exact = false;
        stale = true;
        return row;
    }

    private Leg leg(Node from, Node to, RouteJointScript s, int a, int b) {
        StringBuilder sign = new StringBuilder().append(from.id).append('>').append(to.id);
        for (int t = a; t < b; t++) {
            s.steps[t].sign(sign);
        }
        String key = sign.toString();
        Leg leg = known.get(key);
        if (leg == null) {
            leg = new Leg(known.size(), from, to, Arrays.copyOfRange(s.steps, a, b), Arrays.copyOfRange(s.path, a, b + 1), Arrays.copyOfRange(s.thrust, a, b));
            known.put(key, leg);
            from.out.add(leg);
        }
        return leg;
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

    private static boolean reaches(Node a, Node b) {
        if (a == b) {
            return true;
        }
        for (Leg leg : a.out) {
            if (reaches(leg.to, b)) {
                return true;
            }
        }
        return false;
    }

    Row next(int below) {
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

    private void cut(Cut cut) {
        int last = cut.legs[cut.legs.length - 1];
        List<Cut> list = cuts.get(last);
        if (list == null) {
            list = new ArrayList<Cut>();
            cuts.put(last, list);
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
        plan.begin(RouteJointPlan.ownCounts(script), null);
        return plan;
    }

    RouteJointPlan whole(Row row) {
        RouteJointPlan best = null;
        exact = false;
        for (int lean = 0; lean < LEANS; lean++) {
            RouteJointPlan p = plan(row, lean);
            boolean clean = p.settle(ENOUGH) < CLEAN;
            if (clean) {
                exact = true;
                p.jumpsFull(ENOUGH);
            }
            solves++;
            if (best == null || (clean || !exact) && p.cost < best.cost) {
                best = p;
            }
            if (p.cost < CLEAN) {
                holds(row);
                return p;
            }
        }
        return best;
    }

    RouteJointLand land(Row row, RouteJointPlan plan, RouteGoal to) {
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
                RouteJointPlan p = plan(row, 0);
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
        key.add(exact ? -1 : -2);
        List<int[]> list = open.get(key);
        if (list == null) {
            list = new ArrayList<int[]>();
            open.put(key, list);
        }
        list.add(Arrays.copyOfRange(row.counts, a, b));
    }

    private void holds(Row row) {
        for (int a = 0; a < row.legs.length; a++) {
            for (int b = a + 1; b < row.legs.length; b++) {
                knows(row, a, b);
            }
        }
    }

    double[][][] ground(Leg in, Leg out) {
        return ground.get(Arrays.asList(in.id, out.id));
    }

    private boolean known(Row row, int a, int b, int kind) {
        List<Integer> key = names(row, a, b);
        key.add(kind);
        List<int[]> list = open.get(key);
        if (list == null) {
            return false;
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

    private boolean open(Row row, int a, int b) {
        if (known(row, a, b + 1, -1) || !exact && known(row, a, b + 1, -2)) {
            return true;
        }
        windows++;
        for (int lean = 0; lean < LEANS; lean++) {
            RouteJointPlan p = plan(row, lean);
            p.window(a, b);
            if (p.settle(ENOUGH) < CLEAN && (!exact || p.jumpsFull(ENOUGH) < CLEAN)) {
                knows(row, a, b + 1);
                return true;
            }
        }
        return false;
    }

    private static Row with(Row row, int k, int count) {
        int[] counts = row.counts.clone();
        counts[k] = count;
        return new Row(row.legs, counts);
    }

    void learn(Row row, RouteJointPlan failed) {
        int stays = row.counts.length;
        int[] spot = failed.trouble(1.0e-5);
        for (int width = 1; width <= stays; width++) {
            for (int a = Math.max(0, spot[0] - width + 1); a <= Math.min(stays - width, spot[1]); a++) {
                int b = a + width - 1;
                if (over.getAsBoolean()) {
                    return;
                }
                if (a == 1 && row.legs[0].steps.length == 0 && row.counts[0] < 2) {
                    continue;
                }
                if (!open(row, a, b)) {
                    int[] low = row.counts.clone();
                    int[] high = row.counts.clone();
                    int[] ones = row.counts.clone();
                    Arrays.fill(ones, a, b + 1, 1);
                    if (!open(new Row(row.legs, ones), a, b)) {
                        low = ones;
                    }
                    for (int k = a; k <= b; k++) {
                        while (low[k] > 1 && !open(with(new Row(row.legs, low), k, low[k] - 1), a, b)) {
                            low[k]--;
                        }
                        while (high[k] < row.legs[k].to.highest && !open(with(new Row(row.legs, high), k, high[k] + 1), a, b)) {
                            high[k]++;
                        }
                    }
                    int[] legs = new int[width + 1];
                    for (int i = 0; i <= width; i++) {
                        legs[i] = row.legs[a + i].id;
                    }
                    cut(new Cut(legs, Arrays.copyOfRange(low, a, b + 1), Arrays.copyOfRange(high, a, b + 1)));
                    return;
                }
            }
        }
        close(row);
    }

    void close(Row row) {
        int[] legs = new int[row.legs.length];
        for (int i = 0; i < legs.length; i++) {
            legs[i] = row.legs[i].id;
        }
        cut(new Cut(legs, row.counts.clone(), row.counts.clone()));
    }
}
