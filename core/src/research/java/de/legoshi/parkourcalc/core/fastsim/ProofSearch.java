package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Supplier;

final class ProofSearch {

    static final class Goal {
        final double minX;
        final double maxX;
        final double minZ;
        final double maxZ;
        final double y;
        final double tolerance;

        Goal(double minX, double maxX, double minZ, double maxZ, double y, double tolerance) {
            this.minX = minX;
            this.maxX = maxX;
            this.minZ = minZ;
            this.maxZ = maxZ;
            this.y = y;
            this.tolerance = tolerance;
        }

        boolean possible(ProofNode node, double low, double high) {
            if (!node.ground || y < low - tolerance || y > high + tolerance) return false;
            ProofSet cut = node.set.cutPlace(ProofSet.X, minX, maxX);
            if (cut == null) return false;
            cut = cut.cutPlace(ProofSet.Z, minZ, maxZ);
            return cut != null && !cut.empty();
        }

        double least(double dx, double dz) {
            return Math.min(dx * minX, dx * maxX) + Math.min(dz * minZ, dz * maxZ);
        }
    }

    static final class Entry {
        final ProofNode node;
        final Entry parent;
        final int joins;
        final double low;
        final double high;

        Entry(ProofNode node, Entry parent, int joins, double low, double high) {
            this.low = low;
            this.high = high;
            this.node = node;
            this.parent = parent;
            this.joins = joins;
        }
    }

    static final class Key {
        final long y;
        final long vy;
        final boolean ground;
        final int cellX;
        final int cellZ;

        Key(ProofNode n, double low) {
            y = n.ground ? Double.doubleToLongBits(n.y + 0.0) : (long) Math.floor(low / ProofReach.WIDEST);
            vy = Double.doubleToLongBits(n.vy + 0.0);
            ground = n.ground;
            cellX = n.cellX;
            cellZ = n.cellZ;
        }

        @Override
        public boolean equals(Object o) {
            Key k = (Key) o;
            return y == k.y && vy == k.vy && ground == k.ground && cellX == k.cellX && cellZ == k.cellZ;
        }

        @Override
        public int hashCode() {
            long h = y * 0x9E3779B97F4A7C15L + vy;
            h = (h ^ h >>> 31) * 0xBF58476D1CE4E5B9L + cellX * 40503L + cellZ;
            h = (h ^ h >>> 27) * 0x94D049BB133111EBL;
            return (int) (h >>> 32) ^ (ground ? 1 : 0);
        }
    }

    static final class Result {
        int goalTick = -1;
        int reachedLayers;
        long nodes;
        long made;
        long joins;
        long pruned;
        long doubled;
        double seconds;
        boolean stopped;
        Entry goal;
        final List<Integer> perLayer = new ArrayList<Integer>();
    }

    interface Watch {
        void layer(int tick, Collection<Entry> entries);
    }

    private static final double ROUNDING = 1.0e-12;
    static final int ANGLES = 32;
    private static final double[] LEADS = {0.0, 2.0, 6.0};

    private final Supplier<ProofRules> rules;
    private final ProofReach reach;
    private final Goal goal;
    private final int horizon;
    private final int threads;
    private final int setsPerKey;
    private final double near;
    private final long deadline;
    private final boolean prune;
    private final Watch watch;
    private final double[] least = new double[ANGLES];
    private final double[] dirX = new double[ANGLES];
    private final double[] dirZ = new double[ANGLES];
    ProofMap map;
    ProofLiquids liquids;
    boolean unsupported;
    boolean leftRegion;

    ProofSearch(Supplier<ProofRules> rules, ProofReach reach, Goal goal, int horizon, int threads, int setsPerKey, double near,
                boolean prune, long nanos, Watch watch) {
        this.rules = rules;
        this.reach = reach;
        this.goal = goal;
        this.horizon = horizon;
        this.threads = threads;
        this.setsPerKey = setsPerKey;
        this.near = near;
        this.prune = prune;
        this.deadline = System.nanoTime() + nanos;
        this.watch = watch;
        double[][] axes = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};
        for (int i = 0; i < ANGLES; i++) {
            double a = 2.0 * Math.PI * i / ANGLES;
            boolean axis = i % (ANGLES / 4) == 0;
            dirX[i] = axis ? axes[i / (ANGLES / 4)][0] : StrictMath.cos(a);
            dirZ[i] = axis ? axes[i / (ANGLES / 4)][1] : StrictMath.sin(a);
            least[i] = goal.least(dirX[i], dirZ[i]);
        }
    }

    boolean alive(ProofNode node, double[] lines) {
        for (int i = 0; i < ANGLES; i++) {
            if (!ProofReach.possible(node.set, lines, dirX[i], dirZ[i], least[i])) return false;
        }
        return true;
    }

    private static final class Made {
        final Map<Key, List<Entry>> map = new HashMap<Key, List<Entry>>();
        long made;
        long joins;
        long pruned;
        long doubled;
    }

    private static double excess(ProofSet inner, ProofSet outer) {
        double worst = 0.0;
        for (int i = 0; i < 8; i++) {
            double a = Math.PI * i / 4.0;
            double dx = StrictMath.cos(a);
            double dz = StrictMath.sin(a);
            for (double lead : LEADS) {
                worst = Math.max(worst, inner.support(dx, dz, lead) - outer.support(dx, dz, lead));
            }
        }
        return worst;
    }

    private void add(Made made, Key key, Entry entry) {
        List<Entry> list = made.map.get(key);
        if (list == null) {
            list = new ArrayList<Entry>(1);
            made.map.put(key, list);
        }
        ProofNode node = entry.node;
        int best = -1;
        double bestGrowth = Double.POSITIVE_INFINITY;
        int alike = 0;
        for (int i = 0; i < list.size(); i++) {
            Entry other = list.get(i);
            if (Math.max(entry.high, other.high) - Math.min(entry.low, other.low) > ProofReach.WIDEST) continue;
            alike++;
            double growth = setsPerKey == 1 ? 0.0 : Math.min(excess(node.set, other.node.set), excess(other.node.set, node.set));
            if (growth < bestGrowth) {
                bestGrowth = growth;
                best = i;
            }
        }
        if (best < 0 || bestGrowth > near && alike < setsPerKey) {
            list.add(entry);
            return;
        }
        Entry into = list.get(best);
        into.node.set.join(node.set);
        double low = Math.min(entry.low, into.low);
        double high = Math.max(entry.high, into.high);
        list.set(best, new Entry(into.node, into.parent, into.joins + entry.joins + 1, low, high));
        made.joins++;
    }

    private ProofNode trimmed(ProofNode node, double[] lines) {
        ProofSet set = node.set;
        for (int axis = 0; axis < 2; axis++) {
            double low = Double.NEGATIVE_INFINITY;
            double high = Double.POSITIVE_INFINITY;
            for (int side = -1; side <= 1; side += 2) {
                double dx = axis == 0 ? side : 0;
                double dz = axis == 0 ? 0 : side;
                double limit = ProofReach.reachable(set, lines, dx, dz, goal.least(dx, dz));
                if (-set.support(-dx, -dz, 0.0) >= limit) continue;
                if (side > 0) low = limit;
                else high = -limit;
            }
            if (low == Double.NEGATIVE_INFINITY && high == Double.POSITIVE_INFINITY) continue;
            set = set.cutPlace(axis, low, high);
            if (set == null) return null;
        }
        return set == node.set ? node : new ProofNode(node.tick, node.y, node.vy, node.ground, node.cellX, node.cellZ, set);
    }

    private void expand(Entry from, ProofRules own, Made made, Entry[] hit) {
        ProofNode n = from.node;
        if (from.low == from.high) {
            own.step(n, sink(from, n.y, n.y, n.y, null, made, hit));
            return;
        }
        ProofHeights heights = new ProofHeights(own.worldAt(n.tick), n.set, from.low, from.high, n.vy);
        double x = own.linesX.inside(n.cellX, -n.set.support(-1, 0, 0), n.set.support(1, 0, 0));
        double z = own.linesZ.inside(n.cellZ, -n.set.support(0, -1, 0), n.set.support(0, 1, 0));
        for (double[] part : heights.parts(from.low, from.high, n.vy)) {
            if (part[1] - part[0] < 1.0e-8 && heights.grazes(x, z, part[2])) continue;
            made.doubled++;
            own.step(new ProofNode(n.tick, part[2], n.vy, n.ground, n.cellX, n.cellZ, n.set), sink(from, part[0], part[1], part[2], heights, made, hit));
        }
    }

    private Consumer<ProofNode> sink(final Entry parent, final double low, final double high, final double at, final ProofHeights heights,
                                     final Made made, final Entry[] hit) {
        return new Consumer<ProofNode>() {
            @Override
            public void accept(ProofNode node) {
                made.made++;
                if (node.set == null || node.set.empty()) return;
                double from = node.y;
                double to = node.y;
                if (heights != null && !heights.fixed(node.y)) {
                    from = low + (node.y - at) - ROUNDING;
                    to = high + (node.y - at) + ROUNDING;
                }
                if (goal.possible(node, from, to)) hit[0] = new Entry(node, parent, 0, from, to);
                if (prune && !(liquids != null && liquids.possible(node.set, from, to, node.vy, horizon - node.tick))) {
                    if (map != null && !map.alive(node.set, from, to, node.vy, node.ground, horizon - node.tick)) {
                        made.pruned++;
                        return;
                    }
                    double[] lines = reach.ways(horizon - node.tick, from, to, node.vy, node.ground);
                    node = alive(node, lines) ? trimmed(node, lines) : null;
                    if (node == null) {
                        made.pruned++;
                        return;
                    }
                }
                add(made, new Key(node, from), new Entry(node, parent, 0, from, to));
            }
        };
    }

    Result run(ProofNode start) throws Exception {
        Result result = new Result();
        long begin = System.nanoTime();
        List<Entry> layer = new ArrayList<Entry>();
        Entry first = new Entry(start, null, 0, start.y, start.y);
        layer.add(first);
        if (goal.possible(start, start.y, start.y)) {
            result.goalTick = 0;
            result.goal = first;
        }
        List<ProofRules> workers = new ArrayList<ProofRules>();
        for (int i = 0; i < threads; i++) {
            ProofRules own = rules.get();
            own.liquids = liquids;
            own.horizon = horizon;
            workers.add(own);
        }
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            for (int tick = 0; tick < horizon && result.goalTick < 0 && !layer.isEmpty(); tick++) {
                result.perLayer.add(layer.size());
                result.nodes += layer.size();
                if (watch != null) watch.layer(tick, layer);
                final List<Entry> now = layer;
                final AtomicInteger next = new AtomicInteger();
                List<Future<Made>> futures = new ArrayList<Future<Made>>();
                final Entry[][] hits = new Entry[threads][1];
                for (int w = 0; w < threads; w++) {
                    final ProofRules own = workers.get(w);
                    final Entry[] hit = hits[w];
                    futures.add(pool.submit(() -> {
                        Made made = new Made();
                        for (int i = next.getAndIncrement(); i < now.size(); i = next.getAndIncrement()) {
                            if (System.nanoTime() > deadline) break;
                            expand(now.get(i), own, made, hit);
                        }
                        return made;
                    }));
                }
                Made all = null;
                for (Future<Made> f : futures) {
                    Made part = f.get();
                    if (all == null) {
                        all = part;
                        continue;
                    }
                    all.made += part.made;
                    all.joins += part.joins;
                    all.pruned += part.pruned;
                    all.doubled += part.doubled;
                    for (Map.Entry<Key, List<Entry>> e : part.map.entrySet()) {
                        for (Entry entry : e.getValue()) add(all, e.getKey(), entry);
                    }
                }
                result.made += all.made;
                result.joins += all.joins;
                result.pruned += all.pruned;
                result.doubled += all.doubled;
                for (Entry[] hit : hits) {
                    if (hit[0] == null) continue;
                    result.goalTick = tick + 1;
                    result.goal = hit[0];
                }
                if (result.goalTick < 0 && System.nanoTime() > deadline) {
                    result.stopped = true;
                    break;
                }
                layer = new ArrayList<Entry>();
                for (List<Entry> list : all.map.values()) layer.addAll(list);
                result.reachedLayers = tick + 1;
            }
            if (watch != null && !result.stopped && result.goalTick < 0) watch.layer(result.reachedLayers, layer);
        } finally {
            pool.shutdownNow();
        }
        for (ProofRules r : workers) {
            unsupported |= r.unsupported;
            leftRegion |= r.leftRegion;
        }
        result.seconds = (System.nanoTime() - begin) / 1e9;
        return result;
    }

    static String describe(Entry entry, ProofRules rules) {
        ProofNode n = entry.node;
        double[] sx = rules.spanX(n.cellX);
        double[] sz = rules.spanZ(n.cellZ);
        ProofSet s = n.set;
        return String.format(Locale.ROOT, "%3d y %.4f..%.4f vy %+.4f %s cell x %.3f..%.3f z %.3f..%.3f | x %.4f..%.4f z %.4f..%.4f vx %+.4f..%+.4f vz %+.4f..%+.4f joins %d",
                n.tick, entry.low, entry.high, n.vy, n.ground ? "g" : "a", sx[0], sx[1], sz[0], sz[1],
                -s.support(-1, 0, 0), s.support(1, 0, 0), -s.support(0, -1, 0), s.support(0, 1, 0),
                -speed(s, -1, 0), speed(s, 1, 0), -speed(s, 0, -1), speed(s, 0, 1), entry.joins);
    }

    private static double speed(ProofSet s, double dx, double dz) {
        double lead = 1.0e6;
        return (s.support(dx, dz, lead) + s.support(-dx, -dz, 0.0)) / lead;
    }
}
