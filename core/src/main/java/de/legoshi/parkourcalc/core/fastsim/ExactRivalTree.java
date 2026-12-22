package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

final class ExactRivalTree {

    private static final double REFUSED = -1.0e-6;
    private static final double RARE = 0.002;
    private static final double SLOW = 0.005;
    private static final int DIG = 60;
    private static final int MOST_FAILED = 12;
    private static final double PROBE = Double.parseDouble(System.getProperty("pkc.rival.probe", "0"));
    private static final double REST = Double.parseDouble(System.getProperty("pkc.rival.rest", "1e-3"));
    private static final boolean JUMPS = !"false".equals(System.getProperty("pkc.rival.jumps"));
    private static final int NONE = 0;
    private static final int LANDED = 1;
    private static final int LOST = 2;
    private static final int WIDE = Integer.getInteger("pkc.rival.wide", 16);
    private static final double NEAR = 1.0e-6;

    private static final class Step {
        final Step parent;
        final int depth;
        final ExactRivalCut cut;
        final boolean solid;
        final BitSet reason = new BitSet();
        int left;
        boolean closed;

        Step(Step parent, ExactRivalCut cut, boolean solid) {
            this.parent = parent;
            this.cut = cut;
            this.solid = solid;
            depth = parent == null ? 0 : parent.depth + 1;
        }
    }

    private static final class Leaf {
        ExactRivalField field;
        ExactRivalField base;
        final Step step;
        ExactRivalCone.Memo memo;
        double part = -1;
        int level = ExactRivalJoin.LEVELS - 1;

        Leaf(ExactRivalField field, Step step) {
            this.field = field;
            this.step = step;
        }

        String path() {
            StringBuilder b = new StringBuilder();
            for (Step s = step; s.parent != null; s = s.parent) b.insert(0, s.cut.name);
            return b.toString();
        }
    }

    private final ArrayDeque<Leaf> open = new ArrayDeque<Leaf>();
    private final List<ExactRivalPlace> places;
    private final long begin = System.nanoTime();
    private final long deadline;
    private final double enough;
    private final int trace;
    private final double warm = Double.parseDouble(System.getProperty("pkc.rival.warm", "2"));
    private int busy;
    private int solved;
    private int refused;
    private int rounds;
    private double closed;
    private int chains;
    private int empty;
    private int odd;
    private int again;
    private int stuck;
    private int unsure;
    double[][] truth;
    int deepest = -1;
    int faults;
    private int dug;
    private int deeper;
    private Step root;
    private int calmed;
    private int jumped;
    private long kept;
    private long asked;
    private final ExactRivalJoin join;
    private volatile boolean halt;
    String chain;
    Consumer<String> say;
    BooleanSupplier stop = () -> false;
    Lander lander;
    boolean found;
    int failed;
    ExactRivalField thin;

    interface Lander {
        boolean land(List<double[]> states, List<ExactRivalPlace> places);
    }

    ExactRivalTree(List<ExactRivalPlace> places, double seconds) {
        this.places = places;
        join = new ExactRivalJoin(places);
        deadline = begin + (long) (seconds * 1e9);
        enough = Double.parseDouble(System.getProperty("pkc.rival.enough", "2e-5"));
        trace = Integer.getInteger("pkc.rival.trace", 0);
    }

    private void tell(String format, Object... values) {
        if (say != null) say.accept(String.format(Locale.ROOT, format, values));
    }

    boolean refused() {
        return root != null && root.closed && failed == 0 && !found;
    }

    String state() {
        return String.format(Locale.ROOT, "RIVAL %s faults %d failed %d deeper %d again %d stuck %d calm %d jumped %d reasons %.1f of %.1f chains %d empty %d unsure %d leaves %d refused %d rounds %d closed %.6f open %d seconds %.2f", found ? "FOUND" : refused() ? "REFUSED" : "OPEN", faults, failed, deeper, again, stuck, calmed, jumped, kept / Math.max(1.0, refused), asked / Math.max(1.0, refused), chains, empty, unsure, solved, refused, rounds, closed,
                open.size(), seconds());
    }

    void run(ExactRivalField f, int threads) throws InterruptedException {
        boolean[] mixed = new boolean[f.nodes];
        for (int e = 0; e < f.edges; e++) {
            ExactRivalPlace to = places.get(f.to[e]);
            if (!f.soft[e] && !to.goal && places.get(f.from[e]).ground && to.vy > 0.2 && f.push[e] > 0.25) f.jump[e] = ExactRivalCut.JUMP;
            else mixed[f.to[e]] = true;
        }
        for (int e = 0; e < f.edges; e++) if (f.from[e] > 0 && !mixed[f.from[e]] && f.jump[e] == 0) f.jump[e] = ExactRivalCut.LEAPT;
        root = new Step(null, null, true);
        if (PROBE > 0) f = probe(f, threads);
        thin = f;
        Leaf all = new Leaf(f, root);
        all.part = 1;
        open.add(all);
        Thread[] crew = new Thread[threads];
        for (int i = 0; i < crew.length; i++) {
            crew[i] = new Thread(this::work, "exact rival " + i);
            crew[i].setDaemon(true);
            crew[i].start();
        }
        for (Thread t : crew) t.join();
    }

    private ExactRivalField probe(ExactRivalField f, int threads) throws InterruptedException {
        long end = begin + (long) (PROBE * (deadline - begin));
        boolean pure = holds(f);
        for (int level = ExactRivalJoin.LEVELS - 1; level >= 0; level--) {
            for (int round = 0; round < 3; round++) {
                int before = f.openEdges();
                int last = 0;
                int tries = 0;
                int gone = 0;
                for (int n = 0; n < f.nodes; n++) if (f.nodeOpen[n]) last = Math.max(last, f.tick[n]);
                for (int i = 1; i < last && f.openEdges() > 0; i++) {
                    int t = f.tick[0] + (round % 2 == 0 ? last - i : i);
                    java.util.TreeSet<Integer> kinds = new java.util.TreeSet<Integer>();
                    for (int e = 0; e < f.edges; e++) if (f.edgeOpen[e] && f.tick[f.from[e]] == t) kinds.add((int) join.kind(f, f.from[e], level));
                    if (kinds.size() < 2) continue;
                    if (System.nanoTime() > end || halt || stop.getAsBoolean()) {
                        tell("PROBE level %d round %d stopped at tick %d tries %d gone %d open %d of %d at %.1f s", level, round, t, tries, gone, f.openEdges(), before, seconds());
                        return f;
                    }
                    final ExactRivalField now = f;
                    final int at = t;
                    final int own = level;
                    final java.util.concurrent.ConcurrentLinkedQueue<Integer> left = new java.util.concurrent.ConcurrentLinkedQueue<Integer>(kinds);
                    final java.util.Set<Integer> dead = java.util.concurrent.ConcurrentHashMap.newKeySet();
                    Thread[] crew = new Thread[Math.min(threads, kinds.size())];
                    for (int c = 0; c < crew.length; c++) {
                        crew[c] = new Thread(() -> {
                            for (Integer k = left.poll(); k != null; k = left.poll()) if (dies(now.with(Collections.singletonList(only(now, at, own, Collections.singleton(k), true))))) dead.add(k);
                        }, "exact rival probe " + c);
                        crew[c].setDaemon(true);
                        crew[c].start();
                    }
                    for (Thread c : crew) c.join();
                    tries += kinds.size();
                    gone += dead.size();
                    if (dead.isEmpty()) continue;
                    f = f.with(Collections.singletonList(only(f, t, level, dead, false)));
                    if (pure && !holds(f)) {
                        faults++;
                        pure = false;
                        tell("FAULT PROBE level %d tick %d closed the true route", level, t);
                    }
                }
                tell("PROBE level %d round %d tries %d gone %d open %d of %d places %d at %.1f s", level, round, tries, gone, f.openEdges(), before, f.openNodes(), seconds());
                if (f.openEdges() == 0) return f;
                if (f.openEdges() > 0.9 * before) break;
            }
        }
        return f;
    }

    private ExactRivalCut only(ExactRivalField f, int tick, int level, java.util.Set<Integer> kinds, boolean kept) {
        boolean[] shut = new boolean[f.edges];
        for (int e = 0; e < f.edges; e++) shut[e] = f.tick[f.from[e]] == tick && kinds.contains((int) join.kind(f, f.from[e], level)) != kept;
        return ExactRivalCut.edges(tick, shut, "");
    }

    private boolean dies(ExactRivalField f) {
        if (f.openEdges() == 0) return true;
        int level = ExactRivalJoin.LEVELS - 1;
        for (int l = 0; l < level; l++) if (join.width(f, l) <= WIDE) level = l;
        ExactRivalField j = join.join(f, level);
        if (j.openEdges() == 0) return true;
        ExactRivalCone cone = new ExactRivalCone(j, null);
        for (int i = 0; i < 60 && !over(); i++) {
            boolean moved = cone.round();
            if (cone.bound > 1.0e-6 && (i % 2 == 1 || !moved)) cone.check();
            if (cone.value < REFUSED) return true;
            if (!moved || cone.cost < 50 * enough || cone.gap() < 1.0e-5) return false;
        }
        return false;
    }

    private boolean over() {
        return halt || System.nanoTime() > deadline || stop.getAsBoolean();
    }

    private static String tail(String path) {
        return path.length() > 60 ? "..." + path.substring(path.length() - 60) : path;
    }

    private double seconds() {
        return (System.nanoTime() - begin) / 1e9;
    }

    private void work() {
        while (true) {
            Leaf leaf;
            synchronized (this) {
                while (open.isEmpty() && busy > 0 && !halt) {
                    try {
                        wait();
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                if (halt || open.isEmpty()) {
                    notifyAll();
                    return;
                }
                leaf = open.pollLast();
                if (gone(leaf.step)) {
                    jumped++;
                    closed += leaf.part;
                    if (holds(leaf.field)) fault(leaf, " JUMPED OVER THE TRUE ROUTE");
                    continue;
                }
                busy++;
            }
            List<Leaf> more = null;
            try {
                more = settle(leaf);
            } catch (RuntimeException e) {
                tell("ERROR %s", e);
                halt = true;
            }
            synchronized (this) {
                busy--;
                if (more == null || over()) halt = true;
                else if (more.isEmpty()) closed += leaf.part;
                else open.addAll(more);
                notifyAll();
            }
        }
    }

    boolean holds(ExactRivalField f) {
        if (truth == null) return false;
        java.util.Set<Integer> now = new java.util.HashSet<Integer>();
        now.add(0);
        int last = truth.length - 1;
        for (int t = 0; t < last && !now.isEmpty(); t++) {
            java.util.Set<Integer> next = new java.util.HashSet<Integer>();
            for (int e = 0; e < f.edges; e++) if (f.edgeOpen[e] && now.contains(f.from[e]) && f.end[f.to[e]] == (t + 1 == last) && takes(f, e, truth[t], truth[t + 1])) next.add(f.to[e]);
            if (next.isEmpty() && t > deepest) deepest = t;
            now = next;
        }
        return !now.isEmpty();
    }

    private boolean takes(ExactRivalField f, int e, double[] s, double[] o) {
        int t = f.to[e];
        if (!f.nodeOpen[t] || !f.nodeOpen[f.from[e]]) return false;
        for (int d = 0; d < 4; d++) {
            if (s[d] < f.box[2 * (4 * f.from[e] + d)] - NEAR || s[d] > f.box[2 * (4 * f.from[e] + d) + 1] + NEAR) return false;
            if (!(f.end[t] && d > 1) && (o[d] < f.box[2 * (4 * t + d)] - NEAR || o[d] > f.box[2 * (4 * t + d) + 1] + NEAR)) return false;
        }
        if (!f.end[t]) {
            ExactRivalPlace p = places.get(f.origin[t]);
            if (o[4] < p.low - 1.0e-4 || o[4] > p.high + 1.0e-4 || Math.abs(o[5] - p.vy) > 1.0e-4 || p.ground != o[6] > 0) return false;
        }
        double[] u = new double[2];
        boolean free = !f.soft[e];
        for (int a = 0; a < 2; a++) {
            int r = (2 * e + a) * ExactRivalField.ROW;
            if (s[a] < f.rows[r + ExactRivalField.PLACE_LOW] - NEAR || s[a] > f.rows[r + ExactRivalField.PLACE_HIGH] + NEAR) return false;
            if (f.soft[e]) continue;
            if (f.rows[r + ExactRivalField.GAIN] == 0) {
                free = false;
                if (Math.abs(o[a] - f.rows[r + ExactRivalField.SHIFT] - f.rows[r + ExactRivalField.HOLD] * s[a]) > NEAR) return false;
                continue;
            }
            double raw = o[a] - f.rows[r + ExactRivalField.SHIFT];
            if (raw < f.rows[r + ExactRivalField.NEXT_LOW] - NEAR || raw > f.rows[r + ExactRivalField.NEXT_HIGH] + NEAR) return false;
            double v = Math.abs(s[2 + a]) < f.rows[r + ExactRivalField.CREEP] ? 0 : s[2 + a];
            int mode = f.mode[2 * e + a];
            if (mode == ExactRivalCut.TOP && raw - s[a] < f.clamp[e] - NEAR || mode == ExactRivalCut.BOTTOM && raw - s[a] > NEAR - f.clamp[e]) return false;
            if (raw - s[a] >= f.clamp[e] - NEAR || raw - s[a] <= -f.clamp[e] + NEAR) {
                free = false;
                continue;
            }
            u[a] = raw - s[a] - v;
            if (Math.abs(u[a]) > f.push[e] + NEAR) return false;
        }
        if (!free) return true;
        double size = Math.hypot(u[0], u[1]);
        if (size > f.push[e] + NEAR) return false;
        if (!f.ringed(e)) return true;
        double off = Math.IEEEremainder(Math.atan2(u[1], u[0]) - f.arc[3 * e], 2 * Math.PI);
        return size > f.arc[3 * e + 2] - NEAR && Math.abs(off) < f.arc[3 * e + 1] + 1.0e-5;
    }

    private List<Leaf> settle(Leaf leaf) {
        boolean true0 = holds(leaf.field);
        List<Leaf> out = close(leaf);
        if (!true0 || out == null) return out;
        boolean any = false;
        for (Leaf l : out) any |= holds(l.field);
        if (!any) fault(leaf, out.isEmpty() ? " REFUSED WITH THE TRUE ROUTE INSIDE" : " SPLIT LOST THE TRUE ROUTE to" + out.get(0).step.cut.name);
        return out;
    }

    private void fault(Leaf leaf, String what) {
        faults++;
        tell("FAULT depth %d %s%s", leaf.step.depth, leaf.path(), what);
    }

    private static boolean gone(Step step) {
        for (Step s = step; s != null; s = s.parent) if (s.closed) return true;
        return false;
    }

    private synchronized List<Leaf> refuse(Leaf leaf, BitSet why) {
        refused++;
        kept += why.cardinality();
        asked += leaf.step.depth;
        BitSet reason = why;
        Step s = leaf.step;
        while (true) {
            s.closed = true;
            Step p = s.parent;
            if (p == null || gone(p)) break;
            if (reason.get(s.depth)) {
                p.reason.or(reason);
                p.reason.clear(s.depth);
                if (--p.left > 0) break;
                reason = p.reason;
            }
            s = p;
        }
        return new ArrayList<Leaf>();
    }

    private static boolean shut(ExactRivalField base, List<ExactRivalCut> cuts, double[][] weights, double[][] layer) {
        ExactRivalField f = base.with(cuts);
        if (f.openEdges() == 0) return true;
        if (weights == null) return false;
        for (int n = 1; n < f.nodes; n++) {
            double[] own = weights[n] != null ? weights[n] : layer[f.tick[n] - f.tick[0]];
            if (own != null && !f.end[n]) System.arraycopy(own, 0, f.weight, ExactRivalField.DIM * n, ExactRivalField.DIM);
        }
        return f.value() < REFUSED;
    }

    private BitSet why(Leaf leaf, boolean weighed) {
        BitSet out = new BitSet();
        List<Step> steps = new ArrayList<Step>();
        for (Step s = leaf.step; s.parent != null; s = s.parent) {
            out.set(s.depth);
            if (!s.solid) steps.add(0, s);
        }
        if (leaf.base == null || steps.size() < 2 || !JUMPS) return out;
        ExactRivalField f = leaf.field;
        double[][] weights = null;
        double[][] layer = null;
        if (weighed) {
            weights = new double[leaf.base.nodes][];
            layer = new double[f.nodes + 1][];
            int[] at = new int[places.size()];
            for (int n = 0; n < leaf.base.nodes; n++) at[leaf.base.origin[n]] = n;
            for (int n = 1; n < f.nodes; n++) {
                if (!f.nodeOpen[n] || f.end[n]) continue;
                double[] own = java.util.Arrays.copyOfRange(f.weight, ExactRivalField.DIM * n, ExactRivalField.DIM * (n + 1));
                weights[at[f.origin[n]]] = own;
                layer[f.tick[n] - f.tick[0]] = own;
            }
        }
        List<ExactRivalCut> cuts = new ArrayList<ExactRivalCut>();
        for (Step s : steps) cuts.add(s.cut);
        if (!shut(leaf.base, cuts, weights, layer)) return out;
        for (int size = steps.size() > 8 ? 4 : 1; size > 0; size /= 4) {
            for (int end = steps.size() - 1; end > 0; end -= size) {
                int from = Math.max(0, end - size);
                List<ExactRivalCut> fewer = new ArrayList<ExactRivalCut>(cuts);
                fewer.subList(from, end).clear();
                if (!shut(leaf.base, fewer, weights, layer)) continue;
                cuts = fewer;
                for (Step s : steps.subList(from, end)) out.clear(s.depth);
                steps.subList(from, end).clear();
            }
        }
        return out;
    }

    private List<Leaf> close(Leaf leaf) {
        List<Leaf> out = new ArrayList<Leaf>();
        if (leaf.field.openEdges() == 0) return refuse(leaf, why(leaf, false));
        if (leaf.field.openEdges() < 0.6 * leaf.field.edges) {
            leaf.field = leaf.field.compact();
            leaf.memo = null;
            if (leaf.field.openEdges() == 0) return refuse(leaf, why(leaf, false));
        }
        if (leaf.base == null) {
            for (int l = 0; l < leaf.level; l++) if (join.width(leaf.field, l) <= WIDE) leaf.level = l;
            if (leaf.level == 0) {
                leaf.field = join.join(leaf.field, 0).numbered();
                leaf.base = leaf.field;
                leaf.memo = null;
                if (leaf.field.openEdges() == 0) return refuse(leaf, why(leaf, false));
            }
        }
        int level = leaf.level;
        ExactRivalField f = level == 0 ? leaf.field : join.join(leaf.field, level);
        if (f.openEdges() == 0) return refuse(leaf, why(leaf, false));
        ExactRivalCone cone = new ExactRivalCone(f, level == 0 ? leaf.memo : null);
        boolean told;
        synchronized (this) {
            told = solved++ < trace;
        }
        boolean shut = false;
        double v = Double.NaN;
        boolean cold = false;
        ExactRivalCone.Memo memo = null;
        for (int i = 0; i < 110 && !over(); i++) {
            boolean moved = cone.round();
            if (memo == null && warm > 0 && cone.gap() < warm && cone.miss < 1.0e-4) memo = cone.memo();
            if (cone.bound > 1.0e-6 && (i % 2 == 1 || !moved)) v = cone.check();
            if (told) tell("  ROUND %d cost %.6f bound %.6f miss %.2e gap %.2e value %.6f steps %.3f %.3f sigma %.4f at %.1f s", cone.rounds, cone.cost, cone.bound, cone.miss, cone.gap(), v, cone.first, cone.second, cone.centre, seconds());
            if (cone.value < REFUSED) {
                shut = true;
                break;
            }
            if (cone.cost < enough && cone.miss < 1.0e-5) break;
            if (!moved || cone.gap() < 1.0e-7 || level == 0 && leaf.memo != null && !cold && i == 45) {
                if (level > 0 || leaf.memo == null || cold) break;
                cold = true;
                i = -1;
                cone = new ExactRivalCone(f, null);
                again++;
            }
        }
        synchronized (this) {
            rounds += cone.rounds;
            if (!shut && cone.cost >= enough) stuck++;
        }
        if (!shut && cone.cost >= enough && stuck < 12) tell("STUCK depth %d edges %d rounds %d cost %.7f bound %.7f gap %.2e miss %.2e value %.7f steps %.3f %.3f", leaf.step.depth, f.openEdges(), cone.rounds, cone.cost, cone.bound, cone.gap(), cone.miss, v, cone.first, cone.second);
        if (told || solved % 20 == 0) tell("LEAF %d depth %d level %d %s nodes %d edges %d rounds %d cost %.6f bound %.6f value %.6f %s closed %.5f open %d at %.1f s", solved, leaf.step.depth, level, tail(leaf.path()),
                f.openNodes(), f.openEdges(), cone.rounds, cone.cost, cone.bound, v, shut ? "REFUSED" : "OPEN", closed, open.size(), seconds());
        if (shut) {
            for (int i = 0; i < 8 && JUMPS && level == 0 && v > -0.3 * cone.cost && cone.round(); i++) v = cone.check();
            boolean firm = level == 0 && cone.check() < REFUSED;
            return refuse(leaf, why(leaf, firm));
        }
        if (REST > 0 && memo != null) {
            ExactRivalCone calm = calm(f, memo);
            if (calm != null) cone = calm;
        }
        double[] flow = cone.flow();
        List<ExactRivalCut> split = sort(leaf, f, flow, cone);
        if (level > 0) {
            if (split == null) {
                leaf.level--;
                deeper++;
                out.add(leaf);
                return out;
            }
            return made(leaf, split, null);
        }
        List<ExactRivalCut> forced = new ArrayList<ExactRivalCut>();
        int followed = follow(f, flow, cone.arrivals(), leaf, split == null, forced);
        if (followed == LANDED) return null;
        if (followed == LOST) return out;
        if (split == null && !forced.isEmpty()) split = forced;
        if (split == null) split = branch(leaf, flow);
        return split != null ? made(leaf, split, memo) : fail(leaf, flow);
    }

    private List<Leaf> made(Leaf leaf, List<ExactRivalCut> cuts, ExactRivalCone.Memo memo) {
        List<Leaf> out = new ArrayList<Leaf>();
        for (ExactRivalCut cut : cuts) {
            Leaf l = new Leaf(leaf.field.with(Collections.singletonList(cut)), new Step(leaf.step, cut, leaf.base == null));
            l.memo = memo;
            l.base = leaf.base;
            l.level = leaf.level;
            l.part = leaf.part / cuts.size();
            out.add(l);
        }
        leaf.step.left = cuts.size();
        for (Step s = leaf.step; s != null; s = s.parent) if (cuts.get(0).aims() && s.cut != null && s.cut.aims() && s.cut.tick == cuts.get(0).tick) {
            leaf.step.reason.set(s.depth);
            break;
        }
        return out;
    }

    private ExactRivalCone calm(ExactRivalField f, ExactRivalCone.Memo memo) {
        ExactRivalCone cone = new ExactRivalCone(f, memo, REST);
        while (cone.rounds < 60 && !over()) {
            boolean moved = cone.round();
            if (cone.gap() < 0.02 * REST && cone.miss < 1.0e-6 || !moved) break;
        }
        synchronized (this) {
            rounds += cone.rounds;
            calmed++;
        }
        return cone.gap() < 0.2 * REST && cone.slack < 1.0e-5 && cone.miss < 1.0e-5 ? cone : null;
    }

    private List<ExactRivalCut> sort(Leaf leaf, ExactRivalField f, double[] flow, ExactRivalCone cone) {
        ExactRivalField all = leaf.base == null ? leaf.field : leaf.base;
        double[] key = new double[f.edges];
        int last = 0;
        for (int n = 0; n < f.nodes; n++) {
            if (!f.nodeOpen[n]) continue;
            last = Math.max(last, f.tick[n]);
        }
        double most = 0.004;
        double heavy = 1;
        int bestTick = -1;
        int bestAxis = -1;
        double bestCut = 0;
        for (int t = f.tick[0] + 1; t < last; t++) {
            for (int axis = 0; axis < (leaf.base == null ? 4 : 8); axis++) {
                java.util.TreeSet<Double> cuts = new java.util.TreeSet<Double>();
                for (int e = 0; e < f.edges; e++) {
                    if (!f.edgeOpen[e] || f.tick[f.from[e]] != t) continue;
                    key[e] = axis > 3 ? centre(all, all.from[f.base[e]], axis - 4) : axis < 3 ? kind(f, f.from[e], axis, leaf.level) : leaf.base == null ? way(f, e) : way(all, f.base[e]);
                    if (flow[5 * e] > 1.0e-6) cuts.add(key[e]);
                }
                for (double cut : cuts) {
                    double[][] side = new double[2][5];
                    for (int e = 0; e < f.edges; e++) {
                        if (!f.edgeOpen[e] || f.tick[f.from[e]] != t || flow[5 * e] <= 1.0e-9) continue;
                        double[] own = side[(above(axis) ? key[e] >= cut : key[e] == cut) ? 1 : 0];
                        for (int d = 0; d < 5; d++) own[d] += flow[5 * e + d];
                    }
                    double sum = side[0][0] + side[1][0];
                    if (side[0][0] < 1.0e-6 || side[1][0] < 1.0e-6) continue;
                    double far = axis < 2 ? 0.05 : axis == 2 ? 0.3 : axis == 3 ? 0.02 : 0.25;
                    for (int d = 1; d < 5; d++) far += (d < 3 ? 1.0 : 6.0) * Math.abs(side[0][d] / side[0][0] - side[1][d] / side[1][0]);
                    double worth = side[0][0] * side[1][0] / (sum * sum) * Math.min(1.0, far);
                    if (worth <= most) continue;
                    most = worth;
                    bestTick = t;
                    bestAxis = axis;
                    bestCut = cut;
                    heavy = side[1][0] - side[0][0];
                }
            }
        }
        List<ExactRivalCut> truer = real(f, flow, cone, most, last);
        if (truer != null) return truer;
        if (bestTick < 0) return null;
        List<ExactRivalCut> split = new ArrayList<ExactRivalCut>();
        for (int side = 0; side < 2; side++) {
            boolean[] shut = new boolean[all.edges];
            for (int e = 0; e < all.edges; e++) {
                if (all.tick[all.from[e]] != bestTick) continue;
                double own = bestAxis > 3 ? centre(all, all.from[e], bestAxis - 4) : bestAxis < 3 ? kind(all, all.from[e], bestAxis, leaf.level) : way(all, e);
                shut[e] = (above(bestAxis) ? own >= bestCut : own == bestCut) != (side == 1);
            }
            split.add(side == 1 && heavy < 0 ? 0 : split.size(), ExactRivalCut.edges(bestTick, shut, String.format(Locale.ROOT, " t%d%s%s", bestTick, new String[] {"x", "z", "y", "e", "px", "pz", "vx", "vz"}[bestAxis], side == 0 ? above(bestAxis) ? "<" : "!" : above(bestAxis) ? ">" : "=")
                    + (bestAxis < 2 ? String.format(Locale.ROOT, "%.1f", bestCut % 100) : "")));
        }
        return split;
    }

    private static double lack(ExactRivalField f, double[] flow, double[] pushes, int e) {
        double y = flow[5 * e];
        if (!ExactRivalCut.leaps(f, e) || y < 1.0e-9) return 0;
        return Math.max(0.0, ExactRivalCut.inner(f.push[e]) - Math.hypot(pushes[4 * e], pushes[4 * e + 1]) / y);
    }

    private List<ExactRivalCut> real(ExactRivalField f, double[] flow, ExactRivalCone cone, double most, int last) {
        double[] pushes = cone.pushes();
        double[] limits = cone.limits();
        int first = f.tick[0];
        double[][] limit = new double[2][last - first + 1];
        double[] ring = new double[last - first + 1];
        double[][] stop = new double[2][last - first + 1];
        double[][] aim = new double[last - first + 1][2];
        for (int e = 0; e < f.edges; e++) {
            if (!f.edgeOpen[e] || flow[5 * e] < 1.0e-9) continue;
            int t = f.tick[f.from[e]] - first;
            double lack = lack(f, flow, pushes, e);
            ring[t] += 3 * flow[5 * e] * lack;
            if (lack > 0) for (int a = 0; a < 2; a++) aim[t][a] += pushes[4 * e + a];
            for (int a = 0; a < 2; a++) stop[a][t] += 12 * pushes[4 * e + 2 + a];
            for (int a = 0; a < 2; a++) limit[a][t] += 12 * limits[2 * e + a];
        }
        int tick = -1;
        int kind = 0;
        for (int t = 0; t < ring.length; t++) {
            for (int k = 0; k < 5; k++) {
                double worth = k == 0 ? ring[t] : k < 3 ? stop[k - 1][t] : limit[k - 3][t];
                if (worth <= most) continue;
                most = worth;
                tick = first + t;
                kind = k;
            }
        }
        if (tick < 0) return null;
        List<ExactRivalCut> split = new ArrayList<ExactRivalCut>();
        if (kind > 2) {
            for (int mode = ExactRivalCut.INSIDE; mode <= ExactRivalCut.BOTTOM; mode++) split.add(ExactRivalCut.limit(tick, kind - 3, mode, " t" + tick + (kind == 3 ? "lx" : "lz") + "0+-".charAt(mode - 1)));
            return split;
        }
        if (kind > 0) {
            double[][] cut = {{Double.NEGATIVE_INFINITY, -SLOW}, {-SLOW, SLOW}, {SLOW, Double.POSITIVE_INFINITY}};
            for (int side = 0; side < 3; side++) split.add(ExactRivalCut.speed(tick, kind - 1, cut[side][0], cut[side][1], " t" + tick + (kind == 1 ? "vx" : "vz") + "-0+".charAt(side)));
            return split;
        }
        double angle = Math.atan2(aim[tick - first][1], aim[tick - first][0]);
        double middle = 0;
        double half = 0;
        for (int e = 0; e < f.edges; e++) {
            if (!f.edgeOpen[e] || f.tick[f.from[e]] != tick || !f.ringed(e)) continue;
            middle = f.arc[3 * e];
            half = f.arc[3 * e + 1];
        }
        int many = half > 0 ? 2 : 5;
        double off = half > 0 ? Math.max(-0.6 * half, Math.min(0.6 * half, Math.IEEEremainder(angle - middle, 2 * Math.PI))) : 0;
        for (int i = 0; i < many; i++) {
            double own = half > 0 ? 0.5 * (half + (i == 0 ? off : -off)) : 0.25 * Math.PI;
            double at = half > 0 ? middle + (i == 0 ? -half + own : half - own) : angle + (i + 0.5) * 0.5 * Math.PI;
            split.add(i == 4 ? ExactRivalCut.walk(tick, " t" + tick + "walk") : ExactRivalCut.run(tick, at, own + 1.0e-6, String.format(Locale.ROOT, " t%djump%.0f+%.0f", tick, Math.toDegrees(at), Math.toDegrees(own))));
        }
        Collections.reverse(split);
        return split;
    }

    private static boolean above(int axis) {
        return axis < 2 || axis > 3;
    }

    private static double centre(ExactRivalField f, int n, int d) {
        return 0.5 * (f.box[2 * (ExactRivalField.DIM * n + d)] + f.box[2 * (ExactRivalField.DIM * n + d) + 1]);
    }

    private double kind(ExactRivalField f, int n, int axis, int level) {
        return axis < 2 ? join.cell[f.origin[n]][axis] : join.kind(f, n, level);
    }

    private static double way(ExactRivalField f, int e) {
        long h = Double.doubleToLongBits(f.push[e]) + (f.soft[e] ? 17 : 0);
        if (!f.soft[e]) for (int a = 0; a < 2; a++) for (int k = 0; k < 4; k++) h = 31 * h + Double.doubleToLongBits(f.rows[(2 * e + a) * ExactRivalField.ROW + k]);
        return (double) (h >> 12);
    }

    private List<ExactRivalCut> branch(Leaf leaf, double[] flow) {
        ExactRivalField f = leaf.field;
        int last = 0;
        for (int n = 0; n < f.nodes; n++) last = Math.max(last, f.tick[n]);
        double best = 1.0e-7;
        int bestTick = -1;
        int bestKey = 0;
        double bestCut = 0;
        double heavy = 0;
        List<List<Integer>> at = new ArrayList<List<Integer>>();
        for (int t = 0; t <= last; t++) at.add(new ArrayList<Integer>());
        for (int e = 0; e < f.edges; e++) if (f.edgeOpen[e] && flow[5 * e] > 1.0e-9) at.get(f.tick[f.from[e]]).add(e);
        for (int t = 0; t <= last; t++) {
            List<Integer> own = at.get(t);
            for (int k = 0; k < 10 && own.size() > 1; k++) {
                java.util.TreeSet<Double> cuts = new java.util.TreeSet<Double>();
                for (int e : own) cuts.add(trait(f, e, k));
                cuts.pollFirst();
                for (double cut : cuts) {
                    double[][] side = new double[2][5];
                    for (int e : own) for (int d = 0; d < 5; d++) side[trait(f, e, k) >= cut ? 1 : 0][d] += flow[5 * e + d];
                    double all = side[0][0] + side[1][0];
                    double far = 0.02;
                    for (int d = 1; d < 5; d++) far += (d < 3 ? 1.0 : 6.0) * Math.abs(side[0][d] / side[0][0] - side[1][d] / side[1][0]);
                    double worth = side[0][0] * side[1][0] / (all * all) * Math.min(1.0, far);
                    if (worth <= best) continue;
                    best = worth;
                    bestTick = t;
                    bestKey = k;
                    bestCut = cut;
                    heavy = side[1][0] - side[0][0];
                }
            }
        }
        if (bestTick < 0) return null;
        ExactRivalField all = leaf.base;
        boolean[] upper = new boolean[all.edges];
        for (int e = 0; e < f.edges; e++) if (f.edgeOpen[e] && f.tick[f.from[e]] == bestTick && trait(f, e, bestKey) >= bestCut) upper[f.base[e]] = true;
        List<ExactRivalCut> split = new ArrayList<ExactRivalCut>();
        for (int side = 0; side < 2; side++) {
            boolean[] shut = new boolean[all.edges];
            for (int e = 0; e < all.edges; e++) shut[e] = all.tick[all.from[e]] == bestTick && upper[e] != (side == 1);
            split.add(side == 1 && heavy < 0 ? 0 : split.size(), ExactRivalCut.edges(bestTick, shut, String.format(Locale.ROOT, " t%d#%d%s%.3f", bestTick, bestKey, side == 0 ? "<" : ">", bestCut)));
        }
        return split;
    }

    private static double trait(ExactRivalField f, int e, int k) {
        if (k == 8) return f.from[e];
        if (k == 9) return f.to[e];
        return f.rows[(2 * e + (k & 1)) * ExactRivalField.ROW + ExactRivalField.PLACE_LOW + (k >> 1)];
    }

    private static boolean[] chain(ExactRivalField f, double[] flow, double[] in) {
        double[] cost = new double[f.edges];
        int[] next = new int[f.edges];
        java.util.Arrays.fill(cost, Double.POSITIVE_INFINITY);
        java.util.Arrays.fill(next, -1);
        List<List<Integer>> out = new ArrayList<List<Integer>>();
        for (int n = 0; n < f.nodes; n++) out.add(new ArrayList<Integer>());
        for (int e = 0; e < f.edges; e++) {
            if (!f.edgeOpen[e] || flow[5 * e] < 1.0e-9) continue;
            out.get(f.from[e]).add(e);
        }
        int first = -1;
        for (int e = f.edges - 1; e >= 0; e--) {
            if (!f.edgeOpen[e] || flow[5 * e] < 1.0e-9) continue;
            double y = flow[5 * e];
            double best = f.end[f.to[e]] ? 0.0 : Double.POSITIVE_INFINITY;
            for (int o : out.get(f.to[e])) {
                double sum = cost[o];
                for (int d = 1; d < 5; d++) sum += (d < 3 ? 1.0 : 12.0) * Math.abs(in[5 * e + d] / y - flow[5 * o + d] / flow[5 * o]);
                if (sum >= best) continue;
                best = sum;
                next[e] = o;
            }
            cost[e] = best - RARE * Math.log(Math.min(1.0, y));
            if (f.from[e] == 0 && (first < 0 || cost[e] < cost[first])) first = e;
        }
        boolean[] kept = new boolean[f.edges];
        if (first < 0 || cost[first] == Double.POSITIVE_INFINITY) return kept;
        for (int e = first; e >= 0; e = next[e]) kept[e] = true;
        return kept;
    }

    private int follow(ExactRivalField f, double[] flow, double[] in, Leaf leaf, boolean pure, List<ExactRivalCut> forced) {
        ExactRivalField one = f.along(chain(f, flow, in));
        if (one.openEdges() == 0) {
            synchronized (this) {
                empty++;
                if (pure && odd++ < 6) tell("EMPTY depth %d %s", leaf.step.depth, one.why);
            }
            return NONE;
        }
        int last = 0;
        for (int n = 0; n < f.nodes; n++) if (f.nodeOpen[n]) last = Math.max(last, f.tick[n]);
        ArrayDeque<Leaf> stack = new ArrayDeque<Leaf>();
        double nearest = Double.POSITIVE_INFINITY;
        stack.add(new Leaf(one, new Step(null, null, true)));
        for (int count = 0; count < DIG && !stack.isEmpty() && !over(); count++) {
            Leaf own = stack.pollLast();
            if (own.field.openEdges() == 0) continue;
            ExactRivalCone cone = new ExactRivalCone(own.field, null);
            ExactRivalCone.Memo memo = null;
            while (cone.rounds < 80) {
                boolean moved = cone.round();
                if (memo == null && cone.gap() < 2 && cone.miss < 1.0e-4) memo = cone.memo();
                if (!moved || cone.cost < 1.0e-8 && cone.miss < 1.0e-8 || cone.bound > 1.0e-5 && cone.gap() < 0.3 * cone.bound) break;
            }
            synchronized (this) {
                chains++;
            }
            nearest = Math.min(nearest, cone.cost);
            if (cone.miss > 1.0e-6 || cone.cost > 1.0e-6) continue;
            ExactRivalCone calm = REST > 0 && memo != null ? calm(own.field, memo) : null;
            if (calm != null) cone = calm;
            double[] way = cone.flow();
            List<ExactRivalCut> more = real(own.field, way, cone, 0.002, last);
            if (more != null) {
                if (count == 0) forced.addAll(more);
                for (ExactRivalCut cut : more) stack.add(new Leaf(own.field.with(Collections.singletonList(cut)), new Step(own.step, cut, true)));
                continue;
            }
            tell("CHAIN cost %.7f bound %.7f gap %.1e depth %d dug %d %s at %.1f s", cone.cost, cone.bound, cone.gap(), leaf.step.depth, count, own.path(), seconds());
            return ended(own.field, way, leaf.path() + own.path());
        }
        if (dug++ % 40 == 0) tell("DUG depth %d left %d best %.7f forced %d sorted %s first %s", leaf.step.depth, stack.size(), nearest, forced.size(), !pure, one.openEdges());
        if (!stack.isEmpty()) synchronized (this) {
            unsure++;
        }
        return NONE;
    }

    private int ended(ExactRivalField f, double[] flow, String path) {
        List<double[]> states = new ArrayList<double[]>();
        List<ExactRivalPlace> on = new ArrayList<ExactRivalPlace>();
        StringBuilder b = new StringBuilder("OPEN CHAIN").append(path).append('\n');
        double high = 0;
        for (int t = f.tick[0], more = 1; more > 0; t++) {
            int best = -1;
            for (int e = 0; e < f.edges; e++) if (f.edgeOpen[e] && f.tick[f.from[e]] == t && (best < 0 || flow[5 * e] > flow[5 * best])) best = e;
            if (best < 0) break;
            double y = flow[5 * best];
            int lift = ExactRivalField.LIFT * best;
            if (states.isEmpty() && f.lift != null) high = f.lift[lift];
            double[] s = {flow[5 * best + 1] / y, flow[5 * best + 2] / y, flow[5 * best + 3] / y, flow[5 * best + 4] / y, high};
            states.add(s);
            on.add(places.get(f.origin[f.from[best]]));
            b.append(String.format(Locale.ROOT, "CHAIN %d x %.9f z %.9f vx %.9f vz %.9f h %.9f push %.4f%s %s%n", t, s[0], s[1], s[2], s[3], high, f.push[best], f.soft[best] ? " SNEAK" : "", on.get(on.size() - 1)));
            if (f.lift != null) high = f.lift[lift + 3] > 0 ? f.lift[lift + 2] : high + f.lift[lift + 2];
        }
        synchronized (this) {
            if (chain == null) chain = b.toString();
            if (found) return LANDED;
        }
        boolean landed = lander != null && lander.land(states, on);
        synchronized (this) {
            found |= landed;
            if (!landed) failed++;
            return landed || lander == null || failed >= MOST_FAILED ? LANDED : LOST;
        }
    }

    private List<Leaf> fail(Leaf leaf, double[] flow) {
        return ended(leaf.field, flow, leaf.path()) == LANDED ? null : new ArrayList<Leaf>();
    }
}
