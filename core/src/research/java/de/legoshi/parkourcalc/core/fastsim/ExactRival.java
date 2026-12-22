package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

final class ExactRival {

    private static final double LOOSE = 1.0e-6;
    private static final double ROUNDING = 1.0e-12;
    private static final double SLOW = 0.005;
    private static final double SNEAK = Math.sqrt(2.0) * 0.3 * 0.98 * 1.000001 * 1.00006;
    private static final double[] DX = {1, 0.5, 0, -0.5, -1, -0.5, 0, 0.5};
    private static final double[] DZ = {0, 0.5, 1, 0.5, 0, -0.5, -1, -0.5};
    private static final double[] LEADS = {0.0, 1.0, 2.7361, 6.0, 11.0};

    private static final class Spot {
        final ProofSearch.Entry entry;
        final int id;
        final double[] bound;

        Spot(ProofSearch.Entry entry, int id) {
            this.entry = entry;
            this.id = id;
            this.bound = bounds(entry.node.set);
        }
    }

    private final ExactCase problem;
    private final List<double[]> boxes = new ArrayList<double[]>();
    private final List<Integer> ticks = new ArrayList<Integer>();
    private final List<Boolean> ends = new ArrayList<Boolean>();
    private final List<int[]> links = new ArrayList<int[]>();
    private final List<double[]> rows = new ArrayList<double[]>();
    private final List<double[]> moves = new ArrayList<double[]>();
    private final List<Boolean> softs = new ArrayList<Boolean>();
    final List<String> names = new ArrayList<String>();
    private final double originX;
    private final double originZ;
    private ProofRules rules;
    ProofTrail trail;
    boolean unsupported;
    boolean refused;

    ExactRival(ExactCase problem) {
        this.problem = problem;
        originX = problem.start.posX;
        originZ = problem.start.posZ;
    }

    private static double[] bounds(ProofSet set) {
        double[] out = new double[DX.length * (LEADS.length + 1)];
        for (int i = 0, n = 0; i < DX.length; i++) {
            for (double lead : LEADS) out[n++] = set.support(DX[i], DZ[i], lead);
            out[n++] = set.supportSpeed(DX[i], DZ[i]);
        }
        return out;
    }

    private static boolean touch(double[] a, double[] b) {
        int width = LEADS.length + 1;
        int half = DX.length / 2;
        for (int i = 0; i < DX.length; i++) {
            int j = (i + half) % DX.length;
            for (int k = 0; k < width; k++) if (a[i * width + k] + b[j * width + k] < -LOOSE) return false;
        }
        return true;
    }

    private double[] box(ProofSet s) {
        return new double[] {
                -s.support(-1, 0, 0) - originX, s.support(1, 0, 0) - originX, -s.support(0, -1, 0) - originZ, s.support(0, 1, 0) - originZ,
                -s.supportSpeed(-1, 0), s.supportSpeed(1, 0), -s.supportSpeed(0, -1), s.supportSpeed(0, 1)};
    }

    private int node(double[] box, int tick, boolean end, String name) {
        boxes.add(box);
        ticks.add(tick);
        ends.add(end);
        names.add(name);
        return boxes.size() - 1;
    }

    ExactRivalField build(List<ExactRun.Pass> passes, int threads, long nanos) throws Exception {
        long deadline = System.nanoTime() + nanos;
        rules = problem.rules();
        rules.liquids = problem.liquids;
        rules.horizon = problem.horizon;
        ProofTiles tiles = rules.tiles;
        List<List<ProofSearch.Entry>> layers = null;
        double wide = 0;
        for (ExactRun.Pass pass : passes) {
            ProofSearch search = new ProofSearch(problem::rules, problem.reach, problem.goal, problem.horizon, threads,
                    pass.sets, pass.near, true, deadline - System.nanoTime(), null);
            search.map = problem.map;
            search.liquids = problem.liquids;
            search.trail = trail;
            search.tiles = pass.tile == ProofTiles.LIMIT ? tiles : new ProofTiles(tiles, pass.tile);
            search.wide = ProofReach.WIDEST * pass.coarse;
            search.through = true;
            ProofSearch.Result r = search.run(problem.first(rules, pass.box, pass.paired, pass.shape));
            unsupported |= search.unsupported | search.leftRegion;
            System.out.println(String.format(Locale.ROOT, "PASS sets %d goal %d stopped %s nodes %d seconds %.2f", pass.sets, r.goalTick, r.stopped, r.nodes, r.seconds));
            if (r.stopped) return null;
            if (r.goal == null) {
                refused = !unsupported;
                return null;
            }
            trail = new ProofTrail(r.layers);
            layers = r.layers;
            wide = search.wide;
            rules.tiles = search.tiles;
            System.out.println("KEPT " + trail.kept);
        }
        return graph(layers, wide);
    }

    private ExactRivalField graph(List<List<ProofSearch.Entry>> layers, double wide) {
        List<List<Spot>> spots = new ArrayList<List<Spot>>();
        for (List<ProofSearch.Entry> layer : layers) {
            List<Spot> own = new ArrayList<Spot>();
            for (ProofSearch.Entry e : layer) {
                if (!e.alive) continue;
                own.add(new Spot(e, node(box(e.node.set), e.node.tick, false, ProofSearch.describe(e, rules))));
            }
            spots.add(own);
        }
        for (int t = 0; t < spots.size(); t++) {
            List<Spot> next = t + 1 < spots.size() ? spots.get(t + 1) : new ArrayList<Spot>();
            for (Spot s : spots.get(t)) expand(s, next);
        }
        return field();
    }

    private void fuse() {
        java.util.Map<String, List<Integer>> alike = new java.util.LinkedHashMap<String, List<Integer>>();
        for (int i = 0; i < links.size(); i++) {
            double[] r = rows.get(i);
            StringBuilder key = new StringBuilder();
            key.append(links.get(i)[0]).append(' ').append(links.get(i)[1]).append(' ').append(moves.get(i)[0]).append(' ').append(moves.get(i)[1]).append(' ').append(softs.get(i));
            for (int a = 0; a < 2; a++) for (int k = 0; k < 4; k++) key.append(' ').append(r[a * ExactRivalField.ROW + k]);
            List<Integer> list = alike.get(key.toString());
            if (list == null) alike.put(key.toString(), list = new ArrayList<Integer>());
            list.add(i);
        }
        List<Integer> keep = new ArrayList<Integer>();
        for (List<Integer> list : alike.values()) {
            boolean more = true;
            while (more) {
                more = false;
                for (int i = 0; i < list.size() && !more; i++) {
                    for (int j = i + 1; j < list.size() && !more; j++) {
                        if (!union(rows.get(list.get(i)), rows.get(list.get(j)))) continue;
                        list.remove(j);
                        more = true;
                    }
                }
            }
            keep.addAll(list);
        }
        java.util.Collections.sort(keep);
        List<int[]> l = new ArrayList<int[]>();
        List<double[]> r = new ArrayList<double[]>();
        List<double[]> m = new ArrayList<double[]>();
        List<Boolean> s = new ArrayList<Boolean>();
        for (int i : keep) {
            l.add(links.get(i));
            r.add(rows.get(i));
            m.add(moves.get(i));
            s.add(softs.get(i));
        }
        links.clear();
        rows.clear();
        moves.clear();
        softs.clear();
        links.addAll(l);
        rows.addAll(r);
        moves.addAll(m);
        softs.addAll(s);
    }

    private static boolean union(double[] a, double[] b) {
        int apart = 0;
        int at = -1;
        boolean aHolds = true;
        boolean bHolds = true;
        for (int axis = 0; axis < 2; axis++) {
            for (int k = ExactRivalField.PLACE_LOW; k < ExactRivalField.CREEP; k += 2) {
                int i = axis * ExactRivalField.ROW + k;
                if (a[i] == b[i] && a[i + 1] == b[i + 1]) continue;
                aHolds &= a[i] <= b[i] && a[i + 1] >= b[i + 1];
                bHolds &= b[i] <= a[i] && b[i + 1] >= a[i + 1];
                apart++;
                at = i;
            }
        }
        if (aHolds) return true;
        if (bHolds) {
            System.arraycopy(b, 0, a, 0, a.length);
            return true;
        }
        if (apart != 1 || Math.max(a[at], b[at]) > Math.min(a[at + 1], b[at + 1])) return false;
        a[at] = Math.min(a[at], b[at]);
        a[at + 1] = Math.max(a[at + 1], b[at + 1]);
        return true;
    }

    private ExactRivalField field() {
        fuse();
        int n = boxes.size();
        int m = links.size();
        double[] box = new double[n * 8];
        int[] tick = new int[n];
        boolean[] end = new boolean[n];
        for (int i = 0; i < n; i++) {
            System.arraycopy(boxes.get(i), 0, box, i * 8, 8);
            tick[i] = ticks.get(i);
            end[i] = ends.get(i);
        }
        int[] from = new int[m];
        int[] to = new int[m];
        double[] row = new double[m * 2 * ExactRivalField.ROW];
        double[] push = new double[m];
        double[] clamp = new double[m];
        boolean[] soft = new boolean[m];
        for (int i = 0; i < m; i++) {
            from[i] = links.get(i)[0];
            to[i] = links.get(i)[1];
            System.arraycopy(rows.get(i), 0, row, i * 2 * ExactRivalField.ROW, 2 * ExactRivalField.ROW);
            push[i] = moves.get(i)[0];
            clamp[i] = moves.get(i)[1];
            soft[i] = softs.get(i);
        }
        return new ExactRivalField(box, tick, end, from, to, row, push, clamp, soft);
    }

    private void expand(final Spot from, final List<Spot> next) {
        ProofSearch.Entry e = from.entry;
        final ProofNode n = e.node;
        final ProofSet set = ExactLandSet.of(n.set);
        if (e.low == e.high) {
            rules.step(new ProofNode(n.tick, n.y, n.vy, n.ground, n.cellX, n.cellZ, n.gait, set, n.tile), sink(from, next, n.y, n.y, n.y, null));
            return;
        }
        ProofHeights heights = new ProofHeights(rules.worldAt(n.tick), n.set, e.low, e.high, n.vy);
        ProofTiles.Tile tile = rules.tile(n);
        for (double[] part : heights.parts(e.low, e.high, n.vy)) {
            if (part[1] - part[0] < 1.0e-8 && heights.grazes(tile, part[2])) continue;
            rules.step(new ProofNode(n.tick, part[2], n.vy, n.ground, n.cellX, n.cellZ, n.gait, set, n.tile), sink(from, next, part[0], part[1], part[2], heights));
        }
    }

    private Consumer<ProofNode> sink(final Spot from, final List<Spot> next, final double low, final double high, final double at, final ProofHeights heights) {
        return new Consumer<ProofNode>() {
            @Override
            public void accept(ProofNode node) {
                if (node.set == null || node.set.empty()) return;
                double a = node.y;
                double b = node.y;
                if (heights != null && !heights.fixed(node.y)) {
                    a = low + (node.y - at) - ROUNDING;
                    b = high + (node.y - at) + ROUNDING;
                }
                if (problem.goal.possible(node, a, b)) finish(from, node);
                double[] own = null;
                for (Spot s : next) {
                    ProofNode o = s.entry.node;
                    if (o.vy != node.vy || o.ground != node.ground || s.entry.low > b + LOOSE || s.entry.high < a - LOOSE) continue;
                    if (own == null) own = bounds(ExactLandSet.inner(node.set));
                    if (touch(own, s.bound)) link(from, s.id, node);
                }
            }
        };
    }

    private void finish(Spot from, ProofNode node) {
        double[] own = box(ExactLandSet.inner(node.set));
        ProofSearch.Goal g = problem.goal;
        own[0] = Math.max(own[0], g.minX - originX);
        own[1] = Math.min(own[1], g.maxX - originX);
        own[2] = Math.max(own[2], g.minZ - originZ);
        own[3] = Math.min(own[3], g.maxZ - originZ);
        if (own[0] > own[1] || own[2] > own[3]) return;
        link(from, node(own, node.tick, true, "GOAL " + Arrays.toString(own)), node);
    }

    private void link(Spot from, int to, ProofNode node) {
        double[] own = boxes.get(from.id);
        double[] row = new double[2 * ExactRivalField.ROW];
        ExactLandStep step = ExactLandSet.step(node.set);
        for (int a = 0; a < 2; a++) {
            int r = a * ExactRivalField.ROW;
            double origin = a == 0 ? originX : originZ;
            boolean free = step == null || step.free(a);
            row[r + ExactRivalField.HOLD] = free ? 1 : 0;
            row[r + ExactRivalField.GAIN] = free ? 1 : 0;
            row[r + ExactRivalField.SHIFT] = free ? 0 : step.stop[a] - origin;
            row[r + ExactRivalField.KEEP] = step == null ? drag(from.entry.node) : free ? step.keep[a] : 0;
            row[r + ExactRivalField.PLACE_LOW] = Math.max(own[2 * a], step == null ? Double.NEGATIVE_INFINITY : step.place[2 * a] - origin);
            row[r + ExactRivalField.PLACE_HIGH] = Math.min(own[2 * a + 1], step == null ? Double.POSITIVE_INFINITY : step.place[2 * a + 1] - origin);
            double low = Double.NEGATIVE_INFINITY;
            double high = Double.POSITIVE_INFINITY;
            if (step != null) {
                low = step.next[2 * a] - origin;
                high = step.next[2 * a + 1] - origin;
                if (free) {
                    low = Math.max(low, step.after[2 * a] - origin);
                    high = Math.min(high, step.after[2 * a + 1] - origin);
                }
            }
            row[r + ExactRivalField.NEXT_LOW] = low;
            row[r + ExactRivalField.NEXT_HIGH] = high;
            row[r + ExactRivalField.CREEP] = own[4 + 2 * a] < SLOW && own[5 + 2 * a] > -SLOW ? SLOW : 0;
        }
        links.add(new int[] {from.id, to});
        rows.add(row);
        moves.add(step == null ? new double[] {crawl(from.entry.node), Double.POSITIVE_INFINITY} : new double[] {step.push, step.clamp});
        softs.add(step == null);
    }

    private double slip(ProofNode n) {
        ProofTiles.Tile t = rules.tile(n);
        return rules.worldAt(n.tick).at(ProofRules.floor(0.5 * (t.x0 + t.x1)), ProofRules.floor(n.y) - 1, ProofRules.floor(0.5 * (t.z0 + t.z1))).slipperiness * 0.91F;
    }

    private double drag(ProofNode n) {
        return n.ground ? slip(n) : 0.91F;
    }

    private double crawl(ProofNode n) {
        double keep = slip(n);
        return 0.10000000149011612D * (0.16277136F / (keep * keep * keep)) * SNEAK * 1.0001 + 1.0e-6;
    }

    private static void show(List<String> names, ExactRivalField f) {
        for (int e : f.worst()) System.out.println("WAY " + names.get(f.origin[f.from[e]]) + (f.soft[e] ? " SNEAK" : "") + " push " + f.push[e]);
    }

    private static final class Stored implements java.io.Serializable {
        private static final long serialVersionUID = 1L;
        Object[] parts;
        ArrayList<String> names;
        boolean unsupported;
    }

    private static void write(String file, ExactRivalField f, ExactRival rival) throws Exception {
        Stored s = new Stored();
        s.parts = new Object[] {f.box, f.tick, f.end, f.from, f.to, f.rows, f.push, f.clamp, f.soft};
        s.names = new ArrayList<String>(rival.names);
        s.unsupported = rival.unsupported;
        try (java.io.ObjectOutputStream out = new java.io.ObjectOutputStream(new java.io.FileOutputStream(file))) {
            out.writeObject(s);
        }
    }

    static ExactRivalField joined(ExactRivalField f, List<String> names) {
        java.util.Map<String, Integer> seen = new java.util.LinkedHashMap<String, Integer>();
        int[] to = new int[f.nodes];
        List<Integer> first = new ArrayList<Integer>();
        List<double[]> hull = new ArrayList<double[]>();
        for (int n = 0; n < f.nodes; n++) {
            to[n] = -1;
            if (!f.nodeOpen[n]) continue;
            String name = names.get(n);
            String key = f.tick[n] + (f.end[n] ? " end" + n : name.substring(0, name.indexOf('|')));
            Integer at = seen.get(key);
            double[] own = Arrays.copyOfRange(f.box, 8 * n, 8 * n + 8);
            if (at == null) {
                at = first.size();
                seen.put(key, at);
                first.add(n);
                hull.add(own);
            } else {
                double[] h = hull.get(at);
                for (int i = 0; i < 8; i += 2) {
                    h[i] = Math.min(h[i], own[i]);
                    h[i + 1] = Math.max(h[i + 1], own[i + 1]);
                }
            }
            to[n] = at;
        }
        Integer[] order = new Integer[first.size()];
        for (int i = 0; i < order.length; i++) order[i] = i;
        final int[] tick = new int[order.length];
        for (int i = 0; i < order.length; i++) tick[i] = f.tick[first.get(i)];
        Arrays.sort(order, new java.util.Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                return tick[a] != tick[b] ? Integer.compare(tick[a], tick[b]) : Integer.compare(a, b);
            }
        });
        int[] place = new int[order.length];
        for (int i = 0; i < order.length; i++) place[order[i]] = i;
        java.util.TreeMap<Integer, java.util.Map<String, List<double[]>>> all = new java.util.TreeMap<Integer, java.util.Map<String, List<double[]>>>();
        int many = 0;
        for (int e = 0; e < f.edges; e++) {
            if (!f.edgeOpen[e]) continue;
            double[] own = Arrays.copyOf(Arrays.copyOfRange(f.rows, 2 * e * ExactRivalField.ROW, 2 * (e + 1) * ExactRivalField.ROW), 2 * ExactRivalField.ROW + 5);
            int m = 2 * ExactRivalField.ROW;
            own[m] = place[to[f.from[e]]];
            own[m + 1] = place[to[f.to[e]]];
            own[m + 2] = f.push[e];
            own[m + 3] = f.clamp[e];
            own[m + 4] = f.soft[e] ? 1 : 0;
            StringBuilder key = new StringBuilder();
            for (int i = 1; i < 5; i++) key.append(own[m + i]).append(' ');
            for (int a = 0; a < 2; a++) for (int k = 0; k < 4; k++) if (!f.soft[e] || k != 1) key.append(own[a * ExactRivalField.ROW + k]).append(' ');
            java.util.Map<String, List<double[]>> map = all.get((int) own[m]);
            if (map == null) all.put((int) own[m], map = new java.util.LinkedHashMap<String, List<double[]>>());
            List<double[]> list = map.get(key.toString());
            if (list == null) map.put(key.toString(), list = new ArrayList<double[]>());
            boolean more = true;
            while (more) {
                more = false;
                for (int i = 0; i < list.size() && !more; i++) {
                    if (!overlap(list.get(i), own)) continue;
                    double[] o = list.remove(i);
                    many--;
                    for (int a = 0; a < 2; a++) {
                        for (int k = ExactRivalField.PLACE_LOW; k < ExactRivalField.CREEP; k += 2) {
                            int at = a * ExactRivalField.ROW + k;
                            own[at] = Math.min(own[at], o[at]);
                            own[at + 1] = Math.max(own[at + 1], o[at + 1]);
                        }
                        own[a * ExactRivalField.ROW + ExactRivalField.CREEP] = Math.max(own[a * ExactRivalField.ROW + ExactRivalField.CREEP], o[a * ExactRivalField.ROW + ExactRivalField.CREEP]);
                    }
                    more = true;
                }
            }
            list.add(own);
            many++;
        }
        int[] from = new int[many];
        int[] next = new int[many];
        double[] rows = new double[many * 2 * ExactRivalField.ROW];
        double[] push = new double[many];
        double[] clamp = new double[many];
        boolean[] soft = new boolean[many];
        int at = 0;
        for (java.util.Map<String, List<double[]>> map : all.values()) {
            for (List<double[]> list : map.values()) {
                for (double[] own : list) {
                    int m = 2 * ExactRivalField.ROW;
                    System.arraycopy(own, 0, rows, at * m, m);
                    from[at] = (int) own[m];
                    next[at] = (int) own[m + 1];
                    push[at] = own[m + 2];
                    clamp[at] = own[m + 3];
                    soft[at++] = own[m + 4] > 0;
                }
            }
        }
        double[] box = new double[8 * order.length];
        int[] ticks = new int[order.length];
        boolean[] end = new boolean[order.length];
        List<String> told = new ArrayList<String>();
        for (int i = 0; i < order.length; i++) {
            int o = first.get(order[i]);
            System.arraycopy(hull.get(order[i]), 0, box, 8 * i, 8);
            ticks[i] = f.tick[o];
            end[i] = f.end[o];
            told.add(names.get(o));
        }
        names.clear();
        names.addAll(told);
        return new ExactRivalField(box, ticks, end, from, next, rows, push, clamp, soft);
    }

    private static boolean overlap(double[] a, double[] b) {
        for (int axis = 0; axis < 2; axis++) {
            for (int k = ExactRivalField.PLACE_LOW; k < ExactRivalField.CREEP; k += 2) {
                int i = axis * ExactRivalField.ROW + k;
                if (Math.max(a[i], b[i]) > Math.min(a[i + 1], b[i + 1]) + 1.0e-9) return false;
            }
        }
        return true;
    }

    static ExactRivalField read(String file, List<String> names, boolean[] unsupported) throws Exception {
        try (java.io.ObjectInputStream in = new java.io.ObjectInputStream(new java.io.FileInputStream(file))) {
            Stored s = (Stored) in.readObject();
            names.addAll(s.names);
            unsupported[0] = s.unsupported;
            Object[] p = s.parts;
            return new ExactRivalField((double[]) p[0], (int[]) p[1], (boolean[]) p[2], (int[]) p[3], (int[]) p[4], (double[]) p[5], (double[]) p[6], (double[]) p[7], (boolean[]) p[8]);
        }
    }

    public static void main(String[] args) throws Exception {
        String file = args[0];
        double seconds = Double.parseDouble(args[1]);
        List<String> names = new ArrayList<String>();
        boolean[] open = new boolean[1];
        if (!new java.io.File(file).exists()) {
            int horizon = Integer.parseInt(file.substring(file.lastIndexOf('-') + 1));
            ExactRival rival = new ExactRival(ProofMain.problem(ProofMain.load(), horizon));
            ExactRivalField f = rival.build(ExactRun.passes(), 2, 150000000000L);
            if (f == null) {
                System.out.println("NO GRAPH refused " + rival.refused + " unsupported " + rival.unsupported);
                return;
            }
            write(file, f, rival);
        }
        ExactRivalField f = read(file, names, open);
        boolean unsupported = open[0];
        System.out.println(String.format(Locale.ROOT, "GRAPH nodes %d edges %d open nodes %d edges %d unsupported %s", f.nodes, f.edges, f.openNodes(), f.openEdges(), unsupported));
        double carry = Double.parseDouble(System.getProperty("pkc.rival.carry", "0.3"));
        int every = Integer.getInteger("pkc.rival.every", 25);
        int stall = Integer.getInteger("pkc.rival.stall", 200);
        int splits = Integer.getInteger("pkc.rival.splits", 20);
        int extra = Integer.getInteger("pkc.rival.extra", 8);
        long begin = System.nanoTime();
        double shown = 0.5;
        ExactRivalMix mix = new ExactRivalMix(f, carry);
        java.util.Random dice = new java.util.Random(1);
        int since = 0;
        while (f.openEdges() > 0) {
            double v = f.value();
            double at = (System.nanoTime() - begin) / 1e9;
            if (v < -1.0e-6 && !mix.ways.isEmpty()) {
                say("REFUSED value %.6f passes %d seconds %.2f unsupported %s", v, f.passes, at, unsupported);
                return;
            }
            if (!mix.ways.isEmpty() && ++since % every == 0) {
                f.shrink();
                if (f.openEdges() == 0) break;
                f.value();
            }
            mix.add(f.way());
            f.forward();
            int layer = 1 + dice.nextInt(Math.max(1, f.tick[f.nodes - 1] - 1));
            List<Integer> open2 = new ArrayList<Integer>();
            for (int n = 0; n < f.nodes; n++) if (f.tick[n] == layer && f.through(n) > -0.5) open2.add(n);
            java.util.Collections.shuffle(open2, dice);
            for (int i = 0; i < Math.min(extra, open2.size()); i++) mix.add(f.way(open2.get(i)));
            mix.clean(30);
            mix.solve(3000);
            mix.apply();
            if (at > shown) {
                shown *= 1.4;
                say("AT %.1f s passes %d value %.5f size %.3e gap %.5f ways %d open nodes %d edges %d", at, f.passes, v, mix.size, mix.worstGap(null), mix.ways.size(), f.openNodes(), f.openEdges());
            }
            if (at > seconds) break;
            if (since >= stall || mix.size < 1.0e-9) {
                f = f.split(mix.ways, splits, 0.05);
                mix = mix.onto(f);
                say("SPLIT nodes %d edges %d ways %d size %.3e at %.1f s", f.openNodes(), f.openEdges(), mix.ways.size(), mix.size, at);
                since = 0;
            }
        }
        if (f.openEdges() == 0) {
            say("REFUSED nothing left, passes %d seconds %.2f unsupported %s", f.passes, (System.nanoTime() - begin) / 1e9, unsupported);
            return;
        }
        f.value();
        show(names, f);
    }

    static void say(String format, Object... values) {
        System.out.println(String.format(Locale.ROOT, format, values));
    }
}
