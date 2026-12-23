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
    private static final int SHARPER = 6;
    private static final double FINE = 1.0e-5;
    private static final int MOST_FAILED = 12;
    private static final int MOST_TRIED = 60;
    private static final double PROBE = Double.parseDouble(System.getProperty("pkc.rival.probe", "0"));
    private static final int NARROW = Integer.getInteger("pkc.rival.narrow", 10);
    private static final boolean CASES = !"false".equals(System.getProperty("pkc.rival.cases"));
    private static final int SECTORS = 16;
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
        int asked = Integer.MAX_VALUE;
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
    private volatile int lately;
    private int lateAsked;
    private int lateShut;
    private long lateSpared;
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
    volatile boolean found;
    int failed;
    private final java.util.Set<String> tried = new java.util.HashSet<String>();
    ExactRivalField thin;
    private int questions;
    private long questionRounds;
    private long questionEdges;
    private long questionNanos;
    boolean probing;
    private static final boolean SHAVES = Boolean.getBoolean("pkc.rival.shaves");
    private static final double LIVELY = Double.parseDouble(System.getProperty("pkc.rival.lively", "0"));
    private static final double SHARP = Double.parseDouble(System.getProperty("pkc.rival.sharp", "50"));
    private static final int SORTS = 8;
    private static final int PATIENCE = Integer.getInteger("pkc.rival.patience", 60);
    private static final boolean WHOLE = Boolean.getBoolean("pkc.rival.whole");
    private static final int HALF_PATIENCE = Integer.getInteger("pkc.rival.halfPatience", 15);
    private static final int CASE_PATIENCE = Integer.getInteger("pkc.rival.casePatience", 40);
    private static final double ALIVE = Double.parseDouble(System.getProperty("pkc.rival.alive", "0.5"));
    private final java.util.Set<Long> alive = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final java.util.concurrent.atomic.AtomicInteger spared = new java.util.concurrent.atomic.AtomicInteger();
    private static final double HALVES = Double.parseDouble(System.getProperty("pkc.rival.halves", "0.6"));
    private static final double TREE = Double.parseDouble(System.getProperty("pkc.rival.halfTree", "10"));
    boolean halving = true;
    private long until;
    private static final double PAYS = Double.parseDouble(System.getProperty("pkc.rival.pays", "0.004"));
    private int[] front;
    private static final double FRONTS = Double.parseDouble(System.getProperty("pkc.rival.fronts", "0.4"));
    private static final int MOST_FRONT = Integer.getInteger("pkc.rival.frontMost", 300);
    private static final double TAILS = Double.parseDouble(System.getProperty("pkc.rival.tails", "0"));
    private static final int TAIL = Integer.getInteger("pkc.rival.tail", 8);
    private static final int TAIL_MOST = Integer.getInteger("pkc.rival.tailMost", 3000);
    private static final boolean LATER = Boolean.getBoolean("pkc.rival.later");
    private static final boolean BACKS = !"false".equals(System.getProperty("pkc.rival.backs"));
    private static final int FRONT = Integer.getInteger("pkc.rival.front", 8);
    private static final double LATE = Double.parseDouble(System.getProperty("pkc.rival.late", "0.01"));
    private static final int BROAD = Integer.getInteger("pkc.rival.broad", 900);
    private static final double DUG = Double.parseDouble(System.getProperty("pkc.rival.dug", "1"));
    private static final int KINDS = 17;
    private static final int TICKS = 512;
    private final double[][] act = new double[TICKS][KINDS + 1];
    private double actStep = 1;

    private synchronized void dug(List<ExactRivalCut> asked) {
        for (ExactRivalCut cut : asked) {
            if (cut.tick < 0 || cut.tick >= TICKS) continue;
            act[cut.tick][KINDS] += DUG * actStep / asked.size();
            act[cut.tick][cut.what] += DUG * actStep / asked.size();
        }
    }

    private synchronized String busiest() {
        StringBuilder out = new StringBuilder();
        double[][] left = new double[TICKS][];
        for (int t = 0; t < TICKS; t++) left[t] = act[t].clone();
        for (int i = 0; i < 12; i++) {
            int tick = 0;
            int kind = 0;
            for (int t = 0; t < TICKS; t++) for (int k = 0; k < KINDS; k++) if (left[t][k] > left[tick][kind]) {
                tick = t;
                kind = k;
            }
            out.append(String.format(Locale.ROOT, " t%d/%d:%.2f", tick, kind, left[tick][kind] / actStep));
            left[tick][kind] = 0;
        }
        return out.toString();
    }

    private double[][] ranked() {
        double[][] out = lively();
        if (front != null) for (int t = 0; t < out.length; t++) for (int k = 0; k < out[t].length && (t < front[0] || t > front[1]); k++) out[t][k] *= LATE;
        return out;
    }

    private synchronized double[][] lively() {
        double[] most = new double[2];
        for (double[] own : act) {
            most[0] = Math.max(most[0], own[KINDS]);
            for (int k = 0; k < KINDS; k++) most[1] = Math.max(most[1], own[k]);
        }
        double[][] out = new double[TICKS][KINDS];
        for (int t = 0; t < TICKS; t++) for (int k = 0; k < KINDS; k++) out[t][k] = most[0] > 0 ? 1 + LIVELY * act[t][KINDS] / most[0] + SHARP * act[t][k] / most[1] : 1;
        return out;
    }

    private void bump(Leaf leaf, BitSet why) {
        actStep *= 1.03;
        double by = actStep / Math.max(1, why.cardinality());
        for (Step s = leaf.step; s.parent != null; s = s.parent) {
            if (!why.get(s.depth) || s.cut == null || s.cut.tick < 0 || s.cut.tick >= TICKS) continue;
            act[s.cut.tick][KINDS] += by;
            act[s.cut.tick][s.cut.what] += by;
        }
        if (actStep < 1.0e100) return;
        for (double[] own : act) for (int k = 0; k <= KINDS; k++) own[k] /= actStep;
        actStep = 1;
    }

    interface Lander {
        boolean land(List<double[]> states, List<ExactRivalPlace> places);
    }

    interface Walker {
        int walk(BitSet places, double seconds) throws Exception;
    }

    static final int GONE = -1;
    static final int LANDS = 1;
    private static final double WALKS = Double.parseDouble(System.getProperty("pkc.rival.walks", "4"));
    Walker walker;
    private List<BitSet> barren = new ArrayList<BitSet>();
    private int walked;
    private int spent;
    private int same;

    private BitSet kept(ExactRivalField f) {
        BitSet out = new BitSet();
        for (int n = 0; n < f.nodes; n++) if (f.nodeOpen[n] && !places.get(f.origin[n]).goal) out.set(f.origin[n]);
        return out;
    }

    private BitSet barren(BitSet places) {
        synchronized (barren) {
            for (BitSet own : barren) if (within(places, own)) return own;
        }
        return null;
    }

    private static boolean within(BitSet places, BitSet all) {
        BitSet rest = (BitSet) places.clone();
        rest.andNot(all);
        return rest.isEmpty();
    }

    private void bury(BitSet places) {
        synchronized (barren) {
            for (java.util.Iterator<BitSet> i = barren.iterator(); i.hasNext(); ) if (within(i.next(), places)) i.remove();
            barren.add(places);
        }
    }

    private static final int WALKED = Integer.getInteger("pkc.rival.walked", 60);
    private static final double WALKS_EARLY = Double.parseDouble(System.getProperty("pkc.rival.walksEarly", "0.5"));
    private static final double WALKS_FREE = Double.parseDouble(System.getProperty("pkc.rival.walksFree", "3"));
    private static final double WALKS_SHARE = Double.parseDouble(System.getProperty("pkc.rival.walksShare", "0.05"));
    private static final double WALKS_EARN = Double.parseDouble(System.getProperty("pkc.rival.walksEarn", "3"));
    private double early;
    private int earned;

    private synchronized boolean earns() {
        return early < WALKS_FREE + WALKS_SHARE * seconds() + WALKS_EARN * earned;
    }

    private List<Leaf> early(Leaf leaf) {
        long since = System.nanoTime();
        List<Leaf> gone = walked(leaf, WALKS_EARLY);
        synchronized (this) {
            early += (System.nanoTime() - since) / 1.0e9;
            if (gone != null) earned++;
        }
        return gone;
    }

    private List<Leaf> walked(Leaf leaf, double most) {
        BitSet open = kept(leaf.field);
        BitSet known = barren(open);
        int end = GONE;
        if (known == null) {
            double seconds = Math.min(most, (deadline - System.nanoTime()) / 1.0e9);
            if (seconds < 0.1) return null;
            try {
                end = walker.walk(open, seconds);
            } catch (Exception e) {
                tell("ERROR %s at %s", e, java.util.Arrays.toString(java.util.Arrays.copyOf(e.getStackTrace(), 4)));
                return null;
            }
            synchronized (this) {
                if (walked++ % 20 == 0) tell("WALK %d on %d places %d ways %s, %d of %d refused, %d known before", walked, open.cardinality(), leaf.field.openEdges(), end == GONE ? "refused" : end == LANDS ? "lands" : "open", spent, walked, same);
                if (end == GONE) {
                    spent++;
                    bury(open);
                }
                if (end == LANDS) found = true;
            }
            known = open;
        } else synchronized (this) {
            same++;
        }
        if (end == LANDS) return null;
        if (end != GONE) return null;
        if (truth != null && holds(leaf.field)) fault(leaf, " WALKED OVER THE TRUE ROUTE");
        return refuse(leaf, bare(leaf, known));
    }

    private boolean walks(ExactRivalField f, double most) throws Exception {
        double seconds = Math.min(most, (deadline - System.nanoTime()) / 1.0e9);
        if (walker == null || seconds < 0.05) return false;
        BitSet open = kept(f);
        int end = barren(open) != null ? GONE : walker.walk(open, seconds);
        synchronized (this) {
            halfWalks++;
            if (end == LANDS) found = true;
            if (end != GONE) return false;
            halfGone++;
            bury(open);
        }
        if (!holds(f)) return true;
        faults++;
        tell("FAULT WALK over a half closed the true route");
        return false;
    }

    private static final double HALF_WALK = Double.parseDouble(System.getProperty("pkc.rival.halfWalk", "0.5"));
    private int halfWalks;
    private int halfGone;

    private BitSet bare(Leaf leaf, BitSet known) {
        BitSet out = new BitSet();
        List<Step> steps = new ArrayList<Step>();
        for (Step s = leaf.step; s.parent != null; s = s.parent) {
            out.set(s.depth);
            if (!s.solid) steps.add(0, s);
        }
        if (leaf.base == null) return out;
        for (int size = steps.size() > 8 ? 4 : 1; size > 0; size /= 4) {
            for (int end = steps.size(); end > 0; end -= size) {
                int from = Math.max(0, end - size);
                List<ExactRivalCut> fewer = new ArrayList<ExactRivalCut>();
                for (int i = 0; i < steps.size(); i++) if (i < from || i >= end) fewer.add(steps.get(i).cut);
                BitSet rest = kept(leaf.base.with(fewer));
                rest.andNot(known);
                if (!rest.isEmpty()) continue;
                for (Step s : steps.subList(from, end)) out.clear(s.depth);
                steps.subList(from, end).clear();
            }
        }
        return out;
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
        return String.format(Locale.ROOT, "RIVAL %s faults %d failed %d deeper %d again %d stuck %d calm %d jumped %d walked %d gone %d same %d reasons %.1f of %.1f later %d of %d spared %d chains %d empty %d unsure %d leaves %d refused %d rounds %d closed %.6f open %d seconds %.2f", found ? "FOUND" : refused() ? "REFUSED" : "OPEN", faults, failed, deeper, again, stuck, calmed, jumped, walked, spent, same, kept / Math.max(1.0, refused), asked / Math.max(1.0, refused), lateShut, lateAsked, lateSpared, chains, empty, unsure, solved, refused, rounds, closed,
                open.size(), seconds());
    }

    void run(ExactRivalField f, int threads) throws InterruptedException {
        boolean[] mixed = new boolean[f.nodes];
        for (int e = 0; e < f.edges; e++) if (f.jump[e] != ExactRivalCut.JUMP) mixed[f.to[e]] = true;
        for (int e = 0; e < f.edges; e++) if (f.from[e] > 0 && !mixed[f.from[e]] && f.jump[e] == 0) f.jump[e] = ExactRivalCut.LEAPT;
        root = new Step(null, null, true);
        int asked = f.openEdges();
        if (asked > 0 && WHOLE && (probing || PROBE > 0) && whole(f)) {
            root.closed = true;
            thin = f;
            return;
        }
        boolean fronted = halving && FRONTS > 0;
        boolean done = fronted && asked > 0 && fronts(f, threads, FRONTS / 3);
        if (!done && (probing || PROBE > 0)) f = probe(f, threads);
        if (!done && (probing || PROBE > 0) && CASES) f = cases(f, threads);
        if (!done && halving && HALVES > 0 && f.openEdges() > 0) f = halves(f, threads);
        if (!done && !found) done = fronted && f.openEdges() > 0 && f.openEdges() < 0.95 * asked && fronts(f, threads, FRONTS);
        thin = f;
        if (done || f.openEdges() == 0) root.closed = true;
        if (root.closed || found) return;
        if (TAILS > 0 && tails(f, threads)) {
            root.closed = true;
            return;
        }
        if (probing) {
            root.closed = f.openEdges() == 0;
            return;
        }
        grow(new Leaf(f, root), threads);
    }

    private boolean whole(ExactRivalField f) {
        ExactRivalField all = join.lean(f, ExactRivalJoin.CLOCK);
        ExactRivalCone cone = new ExactRivalCone(all, null);
        boolean out = all.openEdges() == 0 || dies(all, cone);
        tell("WHOLE places %d %s rounds %d cost %.6f bound %.6f value %.6f %s at %.1f s", all.openNodes(), ExactRivalJoin.told(all), cone.rounds, cone.cost, cone.bound, cone.value, out ? "REFUSED" : "OPEN", seconds());
        return out;
    }

    private boolean fronts(ExactRivalField f, int threads, double share) throws InterruptedException {
        int first = f.tick[0];
        int last = 0;
        for (int n = 0; n < f.nodes; n++) if (f.nodeOpen[n]) last = Math.max(last, f.tick[n]);
        int coarse = join.width(f, ExactRivalJoin.LEVELS - 1) > NARROW ? ExactRivalJoin.ROUGH : ExactRivalJoin.LEVELS - 1;
        long until = System.nanoTime() + (long) (share * (deadline - System.nanoTime()));
        int[][] window = {{first, Math.min(first + FRONT, last)}, {BACKS ? Math.max(first, last - FRONT) : first, last}};
        boolean[] over = {false, !BACKS};
        while (!over() && !(over[0] && over[1])) {
            ExactRivalField[] part = new ExactRivalField[2];
            for (int side = 0; side < 2; side++) {
                if (over[side]) continue;
                part[side] = join.front(f, coarse, window[side][0], window[side][1], 0);
                if (part[side].openNodes() > MOST_FRONT / 2) part[side] = join.front(f, coarse, window[side][0], window[side][1], 1);
                over[side] = part[side].openNodes() > MOST_FRONT;
            }
            if (over[0] && over[1]) return false;
            int side = over[0] || !over[1] && part[1].openNodes() < part[0].openNodes() ? 1 : 0;
            double left = 0.6 * (until - System.nanoTime()) / 1.0e9;
            if (left < 0.3) return false;
            ExactRivalTree own = new ExactRivalTree(places, left);
            own.front = window[side].clone();
            own.stop = stop;
            own.truth = truth;
            own.say = say;
            own.root = new Step(null, null, true);
            Leaf leaf = new Leaf(part[side], own.root);
            leaf.level = 0;
            own.grow(leaf, threads);
            faults += own.faults;
            tell("%s tick %d places %d ways %d %s busy%s", side == 0 ? "FRONT to" : "BACK from", window[side][1 - side], leaf.field.openNodes(), leaf.field.openEdges(), own.state(), own.busiest());
            if (own.refused()) return true;
            if (own.seconds() > left || window[side][0] == first && window[side][1] == last) over[side] = true;
            if (side == 0) window[0][1] = Math.min(last, window[0][1] + FRONT);
            else window[1][0] = Math.max(first, window[1][0] - FRONT);
        }
        return false;
    }

    private boolean tails(ExactRivalField f, int threads) throws InterruptedException {
        int last = 0;
        for (int n = 0; n < f.nodes; n++) if (f.nodeOpen[n]) last = Math.max(last, f.tick[n]);
        double all = TAILS * (deadline - System.nanoTime()) / 1.0e9;
        long until = System.nanoTime() + (long) (1.0e9 * all);
        for (int first = last - TAIL; first > f.tick[0] && System.nanoTime() < until && !over(); first -= 2) {
            ExactRivalField part = f.later(first);
            if (part == null || part.openEdges() == 0 || part.openEdges() > TAIL_MOST) continue;
            ExactRivalTree own = new ExactRivalTree(places, Math.min(all / 4, (until - System.nanoTime()) / 1.0e9));
            own.front = new int[] {first, last};
            own.stop = stop;
            own.say = say;
            own.root = new Step(null, null, true);
            own.grow(new Leaf(part, own.root), threads);
            faults += own.faults;
            tell("TAIL from tick %d places %d ways %d %s busy%s", first, part.openNodes(), part.openEdges(), own.state(), own.busiest());
            if (own.refused()) return true;
        }
        return false;
    }

    private void grow(Leaf all, int threads) throws InterruptedException {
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

    private static final class Parts {
        final ArrayDeque<ExactRivalField> stack = new ArrayDeque<ExactRivalField>();
        final List<ExactRivalField> small = new ArrayList<ExactRivalField>();
        int busy;
        int many;
        int dead;
    }

    private ExactRivalField halves(ExactRivalField f, int threads) throws InterruptedException {
        final long end = begin + (long) ((probing ? 1.0 : HALVES) * (deadline - begin));
        boolean pure = holds(f);
        final Parts all = new Parts();
        all.stack.add(f);
        final int most = Math.max(1, threads);
        Thread[] crew = new Thread[most];
        for (int c = 0; c < most; c++) {
            crew[c] = new Thread(() -> part(all, end, most), "exact rival half " + c);
            crew[c].setDaemon(true);
            crew[c].start();
        }
        for (Thread c : crew) c.join();
        if (found) return f;
        all.small.addAll(all.stack);
        boolean[] kept = new boolean[f.edges];
        for (ExactRivalField own : all.small) for (int e = 0; e < f.edges; e++) kept[e] |= own.edgeOpen[e];
        ExactRivalField out = f.along(kept);
        tell("HALVES asked %d dead %d left %d walks %d refused %d open %d of %d at %.1f s %s", all.many, all.dead, all.small.size(), halfWalks, halfGone, out.openEdges(), f.openEdges(), seconds(), asked());
        if (pure && !holds(out)) {
            faults++;
            tell("FAULT HALVES closed the true route");
        }
        return out;
    }

    private void part(Parts all, long end, int threads) {
        ExactRivalTree own = new ExactRivalTree(places, (deadline - System.nanoTime()) / 1.0e9);
        own.stop = this::over;
        own.truth = truth;
        own.say = say;
        own.probing = probing;
        own.until = end;
        while (true) {
            ExactRivalField now;
            int share;
            synchronized (all) {
                while (all.stack.isEmpty() && all.busy > 0 && !found && !over() && System.nanoTime() < end) {
                    try {
                        all.wait(100);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                if (all.stack.isEmpty() || found || over() || System.nanoTime() >= end) break;
                now = all.stack.pollLast();
                all.small.add(now);
                all.busy++;
                share = Math.max(1, threads / Math.min(threads, all.busy + all.stack.size()));
            }
            List<ExactRivalField> left = new ArrayList<ExactRivalField>();
            boolean done = false;
            boolean small = false;
            int many = 0;
            int dead = 0;
            try {
                List<ExactRivalField> parts = split(now);
                if (parts == null) {
                    small = true;
                    if (probing || !settled(now, end, share)) left.add(now);
                } else {
                    for (ExactRivalField part : parts) {
                        many++;
                        long since = System.nanoTime();
                        if (part.openEdges() > 0) part = own.probe(part, share);
                        if (part.openEdges() > 0) part = own.cases(part, share);
                        if (part.openEdges() > 0 && walks(part, HALF_WALK * (System.nanoTime() - since) / 1.0e9)) part = part.along(new boolean[part.edges]);
                        if (found) return;
                        if (part.openEdges() == 0) dead++;
                        else left.add(part);
                    }
                }
                done = true;
            } catch (Throwable e) {
                tell("ERROR %s at %s", e, java.util.Arrays.toString(java.util.Arrays.copyOf(e.getStackTrace(), 4)));
            }
            synchronized (all) {
                all.busy--;
                if (done) {
                    if (small) all.small.addAll(left);
                    else all.stack.addAll(left);
                    all.small.remove(now);
                    all.many += many;
                    all.dead += dead;
                }
                if (all.many % 20 < 2) tell("HALVES asked %d dead %d waiting %d small %d busy %d walks %d refused %d at %.1f s, last %d ways", all.many, all.dead, all.stack.size(), all.small.size(), all.busy, halfWalks, halfGone, seconds(), now.openEdges());
                all.notifyAll();
            }
        }
        synchronized (this) {
            questions += own.questions;
            questionRounds += own.questionRounds;
            questionEdges += own.questionEdges;
            questionNanos += own.questionNanos;
            faults += own.faults;
            spared.addAndGet(own.spared.get());
        }
    }

    private boolean settled(ExactRivalField f, long end, int threads) throws InterruptedException {
        ExactRivalTree tree = new ExactRivalTree(places, Math.min(TREE, (end - System.nanoTime()) / 1.0e9));
        tree.halving = false;
        tree.lander = lander;
        tree.walker = walker;
        tree.barren = barren;
        tree.stop = this::over;
        tree.truth = truth;
        tree.run(f, threads);
        synchronized (this) {
            failed += tree.failed;
            faults += tree.faults;
            found |= tree.found;
            if (tree.chain != null) chain = tree.chain;
            walked += tree.walked;
            spent += tree.spent;
            same += tree.same;
        }
        return tree.refused();
    }

    private List<ExactRivalField> split(ExactRivalField f) {
        for (int level = ExactRivalJoin.LEVELS - 1; level >= 0; level--) {
            double least = Double.POSITIVE_INFINITY;
            int best = -1;
            java.util.Set<Integer> half = null;
            for (int t = f.tick[0] + 1; t <= f.tick[f.nodes - 1]; t++) {
                java.util.TreeMap<Integer, Integer> size = new java.util.TreeMap<Integer, Integer>();
                int all = 0;
                for (int e = 0; e < f.edges; e++) {
                    if (!f.edgeOpen[e] || f.tick[f.from[e]] != t) continue;
                    size.merge((int) join.kind(f, f.from[e], level), 1, Integer::sum);
                    all++;
                }
                if (size.size() < 2) continue;
                java.util.Set<Integer> now = new java.util.HashSet<Integer>();
                int sum = 0;
                for (java.util.Map.Entry<Integer, Integer> k : size.entrySet()) {
                    now.add(k.getKey());
                    sum += k.getValue();
                    double score = Math.max(sum, all - sum) / (double) all + 0.05 * size.size();
                    if (now.size() == size.size() || score >= least) continue;
                    least = score;
                    best = t;
                    half = new java.util.HashSet<Integer>(now);
                }
            }
            if (best < 0) continue;
            List<ExactRivalField> out = new ArrayList<ExactRivalField>();
            for (int side = 0; side < 2; side++) out.add(f.with(Collections.singletonList(ExactRivalCut.edges(best, only(f, best, level, half, side == 0), ""))));
            return out;
        }
        return null;
    }

    private ExactRivalField probe(ExactRivalField f, int threads) throws InterruptedException {
        long end = until > 0 ? until : begin + (long) ((probing ? 1.0 : PROBE) * 0.5 * (deadline - begin));
        boolean pure = holds(f);
        int same = 0;
        for (int level = ExactRivalJoin.LEVELS - 1; level > 0; level -= 2) {
            int many = 0;
            for (int t = f.tick[0]; t <= f.tick[f.nodes - 1]; t++) many += kinds(f, level, t).size();
            if (many == same) continue;
            for (int round = 0; round < 3; round++) {
                int before = f.openEdges();
                int last = 0;
                int tries = 0;
                int gone = 0;
                int vain = 0;
                alive.clear();
                for (int n = 0; n < f.nodes; n++) if (f.nodeOpen[n]) last = Math.max(last, f.tick[n]);
                boolean[] seen = new boolean[last + 1];
                while (f.openEdges() > 0 && vain < (until > 0 ? HALF_PATIENCE : PATIENCE)) {
                    int t = narrow(f, level, seen);
                    if (t < 0) break;
                    seen[t] = true;
                    java.util.TreeSet<Integer> kinds = kinds(f, level, t);
                    if (System.nanoTime() > end || halt || stop.getAsBoolean()) {
                        if (until == 0) tell("PROBE level %d round %d stopped at tick %d tries %d gone %d open %d of %d at %.1f s %s", level, round, t, tries, gone, f.openEdges(), before, seconds(), asked());
                        return f;
                    }
                    int wide = ExactRivalJoin.ROUGH;
                    for (int l = 0; l < wide; l++) if (join.width(f, l) <= (level == ExactRivalJoin.LEVELS - 1 && round == 0 ? NARROW : WIDE)) wide = l;
                    if (wide == ExactRivalJoin.ROUGH && round > 0) wide = ExactRivalJoin.LEVELS - 1;
                    final int[] into = new int[f.edges];
                    final ExactRivalField all = join.join(f, wide, t, level, into);
                    if (round == 0 && tries == 0) tell("QUESTION at tick %d %s", t, ExactRivalJoin.told(all));
                    final int at = t;
                    final int own = level;
                    final boolean[] dead = new boolean[all.edges];
                    final java.util.concurrent.ConcurrentLinkedQueue<Integer> left = new java.util.concurrent.ConcurrentLinkedQueue<Integer>(kinds);
                    final java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();
                    Thread[] crew = new Thread[Math.min(threads, kinds.size())];
                    for (int c = 0; c < crew.length; c++) {
                        crew[c] = new Thread(() -> {
                            ExactRivalField whole = all.along(all.edgeOpen);
                            for (Integer k = left.poll(); k != null; k = left.poll()) {
                                java.util.Set<Integer> one = Collections.singleton(k);
                                boolean[] rest = only(all, at, own, one, false);
                                boolean some = false;
                                synchronized (dead) {
                                    for (int e = 0; e < all.edges; e++) some |= rest[e] && all.edgeOpen[e] && !dead[e];
                                }
                                if (!some) continue;
                                if (alive.contains(spot(at, k))) {
                                    spared.incrementAndGet();
                                    continue;
                                }
                                asked.incrementAndGet();
                                ExactRivalField child = all.with(Collections.singletonList(ExactRivalCut.edges(at, only(all, at, own, one, true), "")));
                                if (!dies(child, own)) continue;
                                boolean[] more = rest.clone();
                                if (child.openEdges() > 0) whole.spare(child, more);
                                synchronized (dead) {
                                    for (int e = 0; e < all.edges; e++) dead[e] |= more[e];
                                }
                            }
                        }, "exact rival probe " + c);
                        crew[c].setDaemon(true);
                        crew[c].start();
                    }
                    for (Thread c : crew) c.join();
                    tries += asked.get();
                    boolean[] kept = new boolean[f.edges];
                    int fell = 0;
                    for (int e = 0; e < f.edges; e++) {
                        kept[e] = f.edgeOpen[e] && !dead[into[e]] && all.edgeOpen[into[e]];
                        if (f.edgeOpen[e] && !kept[e]) fell++;
                    }
                    gone += fell;
                    vain = fell > PAYS * f.openEdges() ? 0 : vain + asked.get();
                    if (fell == 0) continue;
                    f = f.along(kept);
                    if (pure && !holds(f)) {
                        faults++;
                        pure = false;
                        tell("FAULT PROBE level %d tick %d closed the true route", level, t);
                    }
                }
                if (until == 0) tell("PROBE level %d round %d tries %d gone %d open %d of %d places %d at %.1f s %s", level, round, tries, gone, f.openEdges(), before, f.openNodes(), seconds(), asked());
                same = gone == 0 ? many : 0;
                if (f.openEdges() == 0) return f;
                if (f.openEdges() > 0.9 * before) break;
            }
        }
        return f;
    }

    private interface Trim {
        ExactRivalField on(ExactRivalField f);
    }

    private ExactRivalField cases(ExactRivalField f, int threads) throws InterruptedException {
        long end = until > 0 ? until : begin + (long) ((probing ? 0.8 : PROBE) * (deadline - begin));
        boolean pure = holds(f);
        if (joined(f).openEdges() > BROAD) return f;
        for (int round = 0; round < 4 && f.openEdges() > 0; round++) {
            final ExactRivalField now = f;
            final int level = ExactRivalJoin.LEVELS - 1;
            final java.util.concurrent.ConcurrentLinkedQueue<java.util.concurrent.Callable<Trim>> jobs = new java.util.concurrent.ConcurrentLinkedQueue<java.util.concurrent.Callable<Trim>>();
            for (int t = now.tick[0]; t <= now.tick[now.nodes - 1]; t++) {
                final int at = t;
                for (final int k : kinds(now, level, t)) {
                    for (int a = 0; a < 2; a++) {
                        final int axis = a;
                        boolean both = false;
                        for (int e = 0; e < now.edges && !both; e++) both = now.edgeOpen[e] && now.tick[now.from[e]] == t && (int) join.kind(now, now.from[e], level) == k && now.slow(e, a) == ExactRivalField.BOTH;
                        if (both) jobs.add(() -> stops(now, at, level, k, axis));
                    }
                }
                if (SHAVES && t > now.tick[0]) for (final int k : kinds(now, level, t)) {
                    for (int d = 0; d < 8; d++) {
                        final int side = d;
                        jobs.add(() -> shave(now, at, level, k, side / 2, side % 2 > 0));
                    }
                }
                boolean leaps = false;
                for (int e = 0; e < now.edges && !leaps; e++) leaps = now.edgeOpen[e] && now.tick[now.from[e]] == t && !now.ringed(e) && ExactRivalCut.leaps(now, e);
                if (leaps) jobs.add(() -> aims(now, at));
            }
            int many = jobs.size();
            final List<Trim> done = new ArrayList<Trim>();
            final java.util.concurrent.atomic.AtomicInteger vain = new java.util.concurrent.atomic.AtomicInteger();
            Thread[] crew = new Thread[Math.min(threads, Math.max(1, many))];
            for (int c = 0; c < crew.length; c++) {
                crew[c] = new Thread(() -> {
                    for (java.util.concurrent.Callable<Trim> job = jobs.poll(); job != null && System.nanoTime() < end && !over(); job = jobs.poll()) {
                        if (until > 0 && vain.get() >= CASE_PATIENCE) break;
                        try {
                            Trim out = job.call();
                            if (out == null) {
                                vain.incrementAndGet();
                                continue;
                            }
                            vain.set(0);
                            synchronized (done) {
                                done.add(out);
                            }
                        } catch (Exception e) {
                            tell("ERROR %s at %s", e, java.util.Arrays.toString(java.util.Arrays.copyOf(e.getStackTrace(), 4)));
                        }
                    }
                }, "exact rival cases " + c);
                crew[c].setDaemon(true);
                crew[c].start();
            }
            for (Thread c : crew) c.join();
            int before = f.openEdges();
            for (Trim trim : done) f = trim.on(f);
            if (until == 0) tell("CASES round %d asked %d changed %d open %d of %d places %d at %.1f s %s", round, many, done.size(), f.openEdges(), before, f.openNodes(), seconds(), asked());
            if (pure && !holds(f)) {
                faults++;
                pure = false;
                tell("FAULT CASES round %d closed the true route", round);
            }
            if (done.isEmpty() || System.nanoTime() > end || over()) break;
        }
        return f;
    }

    private Trim stops(ExactRivalField f, int tick, int level, int kind, final int axis) {
        final boolean[] own = new boolean[f.nodes];
        for (int n = 0; n < f.nodes; n++) own[n] = f.nodeOpen[n] && !f.end[n] && f.tick[n] == tick && (int) join.kind(f, n, level) == kind;
        final ExactRivalField child = f.with(Collections.singletonList(ExactRivalCut.edges(tick, only(f, tick, level, Collections.singleton(kind), true), "")));
        final double[] cut = {Double.NEGATIVE_INFINITY, -SLOW, SLOW, Double.POSITIVE_INFINITY};
        final boolean[] dead = new boolean[3];
        for (int i = 0; i < 3; i++) dead[i] = dies(joined(child.trimmed(own, axis, cut[i], cut[i + 1], false)));
        if (!dead[0] && !dead[1] && !dead[2]) return null;
        if (dead[0] && dead[1] && dead[2]) return g -> g.trimmed(own, axis, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, false);
        final double low = cut[dead[0] ? dead[1] ? 2 : 1 : 0];
        final double high = cut[dead[2] ? dead[1] ? 1 : 2 : 3];
        return g -> g.trimmed(own, axis, low, high, dead[1]);
    }

    private Trim shave(ExactRivalField f, int tick, int level, int kind, final int d, boolean top) {
        final boolean[] own = new boolean[f.nodes];
        for (int n = 0; n < f.nodes; n++) own[n] = f.nodeOpen[n] && !f.end[n] && f.tick[n] == tick && (int) join.kind(f, n, level) == kind;
        ExactRivalField child = null;
        double[] span = f.span(own, d);
        double low = span[0];
        double high = span[1];
        boolean cut = false;
        for (int i = 0; i < 4 && high - low > (d < 2 ? 0.02 : 0.004); i++) {
            double part = (i == 0 ? 0.25 : 0.5) * (high - low);
            double at = top ? high - part : low + part;
            if (child == null) child = f.with(Collections.singletonList(ExactRivalCut.edges(tick, only(f, tick, level, Collections.singleton(kind), true), "")));
            if (!dies(joined(child.within(own, d, top ? at : low, top ? high : at, false)))) break;
            cut = true;
            if (top) high = at;
            else low = at;
        }
        if (!cut) return null;
        final double from = low;
        final double to = high;
        return g -> g.within(own, d, from, to, false);
    }

    private Trim aims(ExactRivalField f, final int tick) {
        ExactRivalField walk = f.with(Collections.singletonList(ExactRivalCut.walk(tick, "")));
        boolean[] shut = new boolean[f.edges];
        for (int e = 0; e < f.edges; e++) shut[e] = f.tick[f.from[e]] == tick && !ExactRivalCut.leaps(f, e);
        if (!dies(joined(walk.with(Collections.singletonList(ExactRivalCut.edges(tick, shut, "")))))) return null;
        boolean[] open = new boolean[SECTORS];
        int many = 0;
        for (int i = 0; i < SECTORS; i++) {
            open[i] = !dies(joined(f.with(Collections.singletonList(ExactRivalCut.run(tick, 2 * Math.PI * i / SECTORS, Math.PI / SECTORS + 1.0e-6, "")))));
            if (open[i]) many++;
        }
        if (many == 0) return g -> g.with(Collections.singletonList(ExactRivalCut.edges(tick, leaping(g, tick), "")));
        int gap = 0;
        int until = 0;
        for (int i = 0; i < SECTORS; i++) {
            int n = 0;
            while (n < SECTORS && !open[(i + n) % SECTORS]) n++;
            if (n <= gap) continue;
            gap = n;
            until = i + n;
        }
        int wide = SECTORS - gap;
        if (2 * wide > SECTORS - 2) return null;
        final double half = Math.PI * wide / SECTORS + 1.0e-6;
        final double middle = 2 * Math.PI * (until + 0.5 * (wide - 1)) / SECTORS;
        return g -> g.aimed(tick, middle, half);
    }

    private static boolean[] leaping(ExactRivalField f, int tick) {
        boolean[] out = new boolean[f.edges];
        for (int e = 0; e < f.edges; e++) out[e] = f.tick[f.from[e]] == tick && ExactRivalCut.leaps(f, e);
        return out;
    }

    private ExactRivalField joined(ExactRivalField f) {
        if (f.openEdges() == 0) return f;
        int level = ExactRivalJoin.LEVELS - 1;
        for (int l = 0; l < level; l++) if (join.width(f, l) <= WIDE) level = l;
        return join.lean(f, level);
    }

    private java.util.TreeSet<Integer> kinds(ExactRivalField f, int level, int tick) {
        java.util.TreeSet<Integer> out = new java.util.TreeSet<Integer>();
        for (int e = 0; e < f.edges; e++) if (f.edgeOpen[e] && f.tick[f.from[e]] == tick) out.add((int) join.kind(f, f.from[e], level));
        return out;
    }

    private int narrow(ExactRivalField f, int level, boolean[] seen) {
        int best = -1;
        int least = Integer.MAX_VALUE;
        for (int t = f.tick[0] + 1; t < seen.length; t++) {
            if (seen[t]) continue;
            int size = kinds(f, level, t).size();
            if (size < 2 || size >= least) continue;
            least = size;
            best = t;
        }
        return best;
    }

    private boolean[] only(ExactRivalField f, int tick, int level, java.util.Set<Integer> kinds, boolean kept) {
        boolean[] shut = new boolean[f.edges];
        for (int e = 0; e < f.edges; e++) shut[e] = f.tick[f.from[e]] == tick && kinds.contains((int) join.kind(f, f.from[e], level)) != kept;
        return shut;
    }

    private static long spot(int tick, int kind) {
        return ((long) tick << 32) + kind;
    }

    private void lives(ExactRivalField j, ExactRivalCone cone, int level) {
        java.util.Map<Long, Double> mass = new java.util.HashMap<Long, Double>();
        double[] flow = cone.flow();
        double all = 0;
        for (int e = 0; e < j.edges; e++) {
            if (!j.edgeOpen[e]) continue;
            if (j.from[e] == 0) all += flow[5 * e];
            mass.merge(spot(j.tick[j.from[e]], (int) join.kind(j, j.from[e], level)), flow[5 * e], Double::sum);
        }
        for (java.util.Map.Entry<Long, Double> m : mass.entrySet()) if (m.getValue() > ALIVE * all) alive.add(m.getKey());
    }

    private boolean dies(ExactRivalField j) {
        return dies(j, -1);
    }

    private boolean dies(ExactRivalField j, int level) {
        if (j.openEdges() == 0) return true;
        long since = System.nanoTime();
        ExactRivalCone cone = new ExactRivalCone(j, null);
        boolean out = dies(j, cone);
        if (!out && level >= 0 && ALIVE < 1) lives(j, cone, level);
        synchronized (this) {
            questions++;
            questionRounds += cone.rounds;
            questionEdges += j.openEdges();
            questionNanos += System.nanoTime() - since;
        }
        return out;
    }

    private boolean dies(ExactRivalField j, ExactRivalCone cone) {
        for (int i = 0; i < 60 && !over(); i++) {
            boolean moved = cone.round();
            if (cone.bound > 1.0e-6 && (i % 2 == 1 || !moved)) cone.check();
            if (cone.value < REFUSED) {
                for (int k = 0; k < SHARPER && j.last > -0.5 * cone.cost && cone.round(); k++) cone.check();
                return j.last < REFUSED || cone.check() < REFUSED;
            }
            if (!moved || cone.cost < 50 * enough || cone.gap() < 1.0e-5) return false;
        }
        return false;
    }

    private String asked() {
        double n = Math.max(1, questions);
        return String.format(Locale.ROOT, "questions %d spared %d rounds %.1f edges %.0f ms %.1f", questions, spared.get(), questionRounds / n, questionEdges / n, questionNanos / n / 1.0e6);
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
                        wait(200);
                    } catch (InterruptedException e) {
                        halt = true;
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
            } catch (Throwable e) {
                halt = true;
                tell("ERROR %s at %s", e, java.util.Arrays.toString(java.util.Arrays.copyOf(e.getStackTrace(), 4)));
            } finally {
                synchronized (this) {
                    busy--;
                    if (more == null || over()) halt = true;
                    else if (more.isEmpty()) closed += leaf.part;
                    else open.addAll(more);
                    notifyAll();
                }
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
            if (d > 1 && Math.abs(s[d]) < SLOW && (f.box[2 * (4 * f.from[e] + d)] >= SLOW || f.box[2 * (4 * f.from[e] + d) + 1] <= -SLOW)) return false;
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
            if (f.soft[e]) {
                double raw = o[a] - f.rows[r + ExactRivalField.SHIFT];
                if (f.rows[r + ExactRivalField.HOLD] > 0 && (raw < f.rows[r + ExactRivalField.NEXT_LOW] - NEAR || raw > f.rows[r + ExactRivalField.NEXT_HIGH] + NEAR)) return false;
                if (f.loose(e, a) || f.rows[r + ExactRivalField.HOLD] == 0) continue;
                double wish = o[2 + a] / f.rows[r + ExactRivalField.KEEP];
                double move = o[a] - s[a];
                if (Math.abs(move - f.rows[r + ExactRivalField.GAIN] * wish - f.rows[r + ExactRivalField.SHIFT]) > 1.0e-5) return false;
                if (wish < f.drive[4 * e + 2 * a] - 1.0e-5 || wish > f.drive[4 * e + 2 * a + 1] + 1.0e-5) return false;
                continue;
            }
            if (f.rows[r + ExactRivalField.GAIN] == 0) {
                free = false;
                if (Math.abs(o[a] - f.rows[r + ExactRivalField.SHIFT] - f.rows[r + ExactRivalField.HOLD] * s[a]) > NEAR) return false;
                continue;
            }
            double raw = o[a] - f.rows[r + ExactRivalField.SHIFT];
            if (raw < f.rows[r + ExactRivalField.NEXT_LOW] - NEAR || raw > f.rows[r + ExactRivalField.NEXT_HIGH] + NEAR) return false;
            double v = Math.abs(s[2 + a]) < f.rows[r + ExactRivalField.CREEP] ? 0 : s[2 + a];
            double way = (raw - s[a]) / f.rows[r + ExactRivalField.GAIN];
            int mode = f.mode[2 * e + a];
            if (mode == ExactRivalCut.TOP && way < f.clamp[e] - NEAR || mode == ExactRivalCut.BOTTOM && way > NEAR - f.clamp[e]) return false;
            if (way >= f.clamp[e] - NEAR || way <= -f.clamp[e] + NEAR) {
                free = false;
                continue;
            }
            if (!f.end[t] && Math.abs(o[2 + a] - f.rows[r + ExactRivalField.KEEP] * way) > NEAR) return false;
            u[a] = way - v;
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
        if (!true0 || out == null || out.isEmpty() && !leaf.step.closed) return out;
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
        if (LIVELY + SHARP > 0) bump(leaf, why);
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

    private static final class Blame {
        double[][] weights;
        double[][] layer;
        int first;
    }

    private Blame blame(ExactRivalField f) {
        Blame out = new Blame();
        out.weights = new double[places.size()][];
        out.layer = new double[TICKS][];
        out.first = f.tick[0];
        for (int n = 1; n < f.nodes; n++) {
            if (!f.nodeOpen[n] || f.end[n]) continue;
            double[] own = java.util.Arrays.copyOfRange(f.weight, ExactRivalField.DIM * n, ExactRivalField.DIM * (n + 1));
            out.weights[f.origin[n]] = own;
            if (f.tick[n] < TICKS) out.layer[f.tick[n]] = own;
        }
        return out;
    }

    private static boolean shut(ExactRivalField base, List<ExactRivalCut> cuts, Blame blame) {
        ExactRivalField f = base.with(cuts);
        if (f.openEdges() == 0) return true;
        if (blame == null) return false;
        if (blame.first > f.tick[0]) f = f.later(blame.first);
        if (f == null) return false;
        if (f.openEdges() == 0) return true;
        for (int n = 1; n < f.nodes; n++) {
            double[] own = blame.weights[f.origin[n]] != null ? blame.weights[f.origin[n]] : f.tick[n] < TICKS ? blame.layer[f.tick[n]] : null;
            if (own != null && !f.end[n]) System.arraycopy(own, 0, f.weight, ExactRivalField.DIM * n, ExactRivalField.DIM);
        }
        return f.value() < REFUSED;
    }

    private Blame late(ExactRivalField f, int first) {
        ExactRivalField own = f.later(first);
        if (own == null || own.openEdges() == 0) return null;
        ExactRivalCone cone = new ExactRivalCone(own, null);
        for (int i = 0; i < 60 && !over(); i++) {
            boolean moved = cone.round();
            double v = cone.bound > 1.0e-6 && (i % 2 == 1 || !moved) ? cone.check() : 0;
            if (v < REFUSED) {
                for (int k = 0; k < 6 && v > -0.3 * cone.cost && cone.round(); k++) v = cone.check();
                return cone.check() < REFUSED ? blame(own) : null;
            }
            if (cone.cost < enough && cone.miss < 1.0e-5 || !moved || cone.gap() < 1.0e-7) return null;
        }
        return null;
    }

    private static List<Step> fewer(ExactRivalField base, List<Step> steps, Blame blame, boolean all) {
        List<Step> left = new ArrayList<Step>(steps);
        for (int size = left.size() > 8 ? 4 : 1; size > 0; size /= 4) {
            for (int end = left.size() - (all ? 0 : 1); end > 0; end -= size) {
                int from = Math.max(0, end - size);
                List<Step> own = new ArrayList<Step>(left);
                own.subList(from, end).clear();
                if (shut(base, cuts(own), blame)) left = own;
            }
        }
        return left;
    }

    private static List<ExactRivalCut> cuts(List<Step> steps) {
        List<ExactRivalCut> out = new ArrayList<ExactRivalCut>();
        for (Step s : steps) out.add(s.cut);
        return out;
    }

    private BitSet why(Leaf leaf, boolean weighed) {
        BitSet out = new BitSet();
        List<Step> steps = new ArrayList<Step>();
        for (Step s = leaf.step; s.parent != null; s = s.parent) {
            if (s.solid) out.set(s.depth);
            else steps.add(0, s);
        }
        if (leaf.base != null && steps.size() > 1 && JUMPS) {
            Blame blame = weighed ? blame(leaf.field) : null;
            if (shut(leaf.base, cuts(steps), blame)) {
                steps = fewer(leaf.base, steps, blame, false);
                if (weighed && LATER) steps = later(leaf, steps);
            }
        }
        for (Step s : steps) out.set(s.depth);
        return out;
    }

    private List<Step> later(Leaf leaf, List<Step> steps) {
        int low = leaf.base.tick[0];
        int high = Integer.MAX_VALUE;
        for (int round = 0; round < 3 && steps.size() > 1 && !over(); round++) {
            java.util.TreeSet<Integer> ticks = new java.util.TreeSet<Integer>();
            for (Step s : steps) if (s.cut.tick >= low && s.cut.tick + 1 < high) ticks.add(s.cut.tick + 1);
            if (ticks.isEmpty()) break;
            List<Integer> all = new ArrayList<Integer>(ticks);
            Integer near = round == 0 && lately > 0 ? ticks.floor(lately) : null;
            int first = near != null ? near : all.get(all.size() / 2);
            ExactRivalField f = leaf.base.with(cuts(steps));
            Blame blame = f.openEdges() == 0 ? null : late(f, first);
            synchronized (this) {
                lateAsked++;
                if (blame != null) lateShut++;
            }
            if (blame == null || !shut(leaf.base, cuts(steps), blame)) {
                high = first;
                continue;
            }
            List<Step> own = new ArrayList<Step>();
            for (Step s : steps) if (s.cut.tick < 0 || s.cut.tick >= first) own.add(s);
            if (!shut(leaf.base, cuts(own), blame)) own = steps;
            int many = steps.size();
            steps = fewer(leaf.base, own, blame, true);
            synchronized (this) {
                lateSpared += many - steps.size();
            }
            low = first;
        }
        if (low > leaf.base.tick[0]) lately = low;
        return steps;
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
        if (walker != null && front == null) {
            BitSet known = barren(kept(leaf.field));
            if (known != null) {
                synchronized (this) {
                    same++;
                }
                return refuse(leaf, bare(leaf, known));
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
        if (level == 0 && walker != null && front == null && f.openEdges() <= WALKED && f.openEdges() <= 0.6 * leaf.asked && earns()) {
            leaf.asked = f.openEdges();
            List<Leaf> gone = early(leaf);
            if (found) return null;
            if (gone != null) return gone;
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
        if (split == null && !forced.isEmpty()) split = forced;
        if (split == null) split = real(f, flow, cone, FINE, f.tick[f.nodes - 1], leaf.base);
        if (split == null) split = branch(leaf, flow);
        return split != null ? made(leaf, split, memo) : fail(leaf, flow);
    }

    private List<ExactRivalCut> covering(Leaf leaf, List<ExactRivalCut> cuts) {
        ExactRivalCut one = cuts.get(0);
        if (cuts.size() != 2 || !one.aims()) return cuts;
        for (Step s = leaf.step; s != null; s = s.parent) if (s.cut != null && s.cut.sorts(one)) return cuts;
        List<ExactRivalCut> out = new ArrayList<ExactRivalCut>(cuts);
        out.add(one.others());
        out.get(2).what = one.what;
        tell("SECTOR at tick %d without a split before it, the other ways stay in a part of their own", one.tick);
        return out;
    }

    private List<Leaf> made(Leaf leaf, List<ExactRivalCut> split, ExactRivalCone.Memo memo) {
        List<ExactRivalCut> cuts = covering(leaf, split);
        List<Leaf> out = new ArrayList<Leaf>();
        for (ExactRivalCut cut : cuts) {
            Leaf l = new Leaf(leaf.field.with(Collections.singletonList(cut)), new Step(leaf.step, cut, leaf.base == null));
            l.memo = memo;
            l.base = leaf.base;
            l.level = leaf.level;
            l.asked = leaf.asked;
            l.part = leaf.part / cuts.size();
            out.add(l);
        }
        leaf.step.left = cuts.size();
        for (Step s = leaf.step; s != null; s = s.parent) if (cuts.get(0).aimed() && s.cut != null && s.cut.aims() && s.cut.tick == cuts.get(0).tick) leaf.step.reason.set(s.depth);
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
        double[][] lively = ranked();
        double heavy = 1;
        int bestTick = -1;
        int bestAxis = -1;
        double bestCut = 0;
        for (int t = f.tick[0] + 1; t < last; t++) {
            for (int axis = 0; axis < (leaf.base == null ? 4 : 8); axis++) {
                java.util.TreeSet<Double> cuts = new java.util.TreeSet<Double>();
                for (int e = 0; e < f.edges; e++) {
                    if (!f.edgeOpen[e] || f.tick[f.from[e]] != t) continue;
                    key[e] = axis > 3 ? centre(all, all.from[f.base[e]], axis - 4) : axis < 3 ? kind(f, f.from[e], axis, Math.max(1, leaf.level)) : leaf.base == null ? way(f, e) : way(all, f.base[e]);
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
                    double far = axis < 2 ? 0.05 : axis == 2 ? 0.3 : axis == 3 ? 0.02 : 0.0;
                    for (int d = 1; d < 5; d++) far += (d < 3 ? 1.0 : 6.0) * Math.abs(side[0][d] / side[0][0] - side[1][d] / side[1][0]);
                    double worth = side[0][0] * side[1][0] / (sum * sum) * Math.min(1.0, far) * lively[t][axis];
                    if (worth <= most) continue;
                    most = worth;
                    bestTick = t;
                    bestAxis = axis;
                    bestCut = cut;
                    heavy = side[1][0] - side[0][0];
                }
            }
        }
        List<ExactRivalCut> truer = real(f, flow, cone, most, last, leaf.base);
        if (truer != null) return truer;
        if (bestTick < 0) return null;
        List<ExactRivalCut> split = new ArrayList<ExactRivalCut>();
        for (int side = 0; side < 2; side++) {
            boolean[] shut = new boolean[all.edges];
            for (int e = 0; e < all.edges; e++) {
                if (all.tick[all.from[e]] != bestTick) continue;
                double own = bestAxis > 3 ? centre(all, all.from[e], bestAxis - 4) : bestAxis < 3 ? kind(all, all.from[e], bestAxis, Math.max(1, leaf.level)) : way(all, e);
                shut[e] = (above(bestAxis) ? own >= bestCut : own == bestCut) != (side == 1);
            }
            split.add(side == 1 && heavy < 0 ? 0 : split.size(), ExactRivalCut.edges(bestTick, shut, String.format(Locale.ROOT, " t%d%s%s", bestTick, new String[] {"x", "z", "y", "e", "px", "pz", "vx", "vz"}[bestAxis], side == 0 ? above(bestAxis) ? "<" : "!" : above(bestAxis) ? ">" : "=")
                    + (bestAxis < 2 ? String.format(Locale.ROOT, "%.1f", bestCut % 100) : "")));
        }
        return ExactRivalCut.marked(split, bestAxis);
    }

    private static double lack(ExactRivalField f, double[] flow, double[] pushes, int e) {
        double y = flow[5 * e];
        if (!ExactRivalCut.leaps(f, e) || y < 1.0e-9) return 0;
        return Math.max(0.0, ExactRivalCut.inner(f.push[e]) - Math.hypot(pushes[4 * e], pushes[4 * e + 1]) / y);
    }

    private static double hole(ExactRivalField f, double[] flow, double[] pushes, int e) {
        double y = flow[5 * e];
        if (!ExactRivalCut.gapped(f, e) || f.ringed(e) || y < 1.0e-9) return 0;
        for (int a = 0; a < 2; a++) if (f.clamped(e, a) || f.rows[(2 * e + a) * ExactRivalField.ROW + ExactRivalField.GAIN] == 0) return 0;
        double size = Math.hypot(pushes[4 * e], pushes[4 * e + 1]) / y;
        return Math.max(0.0, Math.min(size - ExactRivalCut.LESS * f.whole[e], ExactRivalCut.MORE * f.whole[e] - size));
    }

    private static double thin(ExactRivalField f, double[] flow, double[] pushes, int e) {
        double y = flow[5 * e];
        if (!ExactRivalCut.gapped(f, e) || !f.ringed(e) || y < 1.0e-9) return 0;
        for (int a = 0; a < 2; a++) if (f.clamped(e, a) || f.rows[(2 * e + a) * ExactRivalField.ROW + ExactRivalField.GAIN] == 0) return 0;
        return Math.max(0.0, f.arc[3 * e + 2] - Math.hypot(pushes[4 * e], pushes[4 * e + 1]) / y);
    }

    private static double odd(ExactRivalField f, double[] flow, double[] pushes, int e) {
        double y = flow[5 * e];
        if (!ExactRivalCut.gapped(f, e) || !f.ringed(e) || ExactRivalCut.banded(f, e) || y < 1.0e-9) return 0;
        for (int a = 0; a < 2; a++) if (f.clamped(e, a) || f.rows[(2 * e + a) * ExactRivalField.ROW + ExactRivalField.GAIN] == 0) return 0;
        double size = Math.hypot(pushes[4 * e], pushes[4 * e + 1]) / y;
        return Math.max(0.0, Math.min(size - ExactRivalCut.PLAIN * f.whole[e], ExactRivalCut.RUNS * f.whole[e] - size));
    }

    private List<ExactRivalCut> real(ExactRivalField f, double[] flow, ExactRivalCone cone, double most, int last, ExactRivalField base) {
        double[] pushes = cone.pushes();
        double[] limits = cone.limits();
        int first = f.tick[0];
        double[][] limit = new double[2][last - first + 1];
        double[] ring = new double[last - first + 1];
        double[][] stop = new double[2][last - first + 1];
        double[][] aim = new double[last - first + 1][2];
        double[] gap = new double[last - first + 1];
        double[] odd = new double[last - first + 1];
        double[][] clip = new double[2][last - first + 1];
        double[] in = base != null ? cone.arrivals() : null;
        double[][] wish = new double[last - first + 1][2];
        for (int e = 0; e < f.edges; e++) {
            if (!f.edgeOpen[e] || flow[5 * e] < 1.0e-9) continue;
            int t = f.tick[f.from[e]] - first;
            double lack = lack(f, flow, pushes, e);
            ring[t] += 3 * flow[5 * e] * lack;
            double hole = hole(f, flow, pushes, e) + thin(f, flow, pushes, e);
            gap[t] += flow[5 * e] * hole;
            odd[t] += flow[5 * e] * odd(f, flow, pushes, e);
            if (in != null) for (int a = 0; a < 2; a++) clip[a][t] += flow[5 * e] * clipped(f, flow, in, e, a);
            if (hole > 0) for (int a = 0; a < 2; a++) wish[t][a] += pushes[4 * e + a];
            if (lack > 0) for (int a = 0; a < 2; a++) aim[t][a] += pushes[4 * e + a];
            for (int a = 0; a < 2; a++) stop[a][t] += 12 * pushes[4 * e + 2 + a];
            for (int a = 0; a < 2; a++) limit[a][t] += 12 * limits[2 * e + a];
        }
        int tick = -1;
        int kind = 0;
        double[][] lively = ranked();
        for (int t = 0; t < ring.length; t++) {
            for (int k = 0; k < 9; k++) {
                double worth = k > 6 ? clip[k - 7][t] : k == 6 ? odd[t] : k == 5 ? gap[t] : k == 0 ? ring[t] : k < 3 ? stop[k - 1][t] : limit[k - 3][t];
                worth *= lively[first + t][SORTS + k];
                if (worth <= most) continue;
                most = worth;
                tick = first + t;
                kind = k;
            }
        }
        if (tick < 0) return null;
        List<ExactRivalCut> split = new ArrayList<ExactRivalCut>();
        final int own = SORTS + kind;
        if (kind == 6) {
            List<ExactRivalCut> bands = new ArrayList<ExactRivalCut>();
            for (int fast = 0; fast < 2; fast++) bands.add(ExactRivalCut.even(tick, fast, " t" + tick + (fast == 0 ? "plain" : "sprint")));
            return ExactRivalCut.marked(bands, own);
        }
        if (kind > 6) return ExactRivalCut.marked(clips(base, tick, kind - 7), own);
        if (kind == 5) return ExactRivalCut.marked(fuller(f, tick, Math.atan2(wish[tick - first][1], wish[tick - first][0])), own);
        if (kind > 2) {
            for (int mode = ExactRivalCut.INSIDE; mode <= ExactRivalCut.BOTTOM; mode++) split.add(ExactRivalCut.limit(tick, kind - 3, mode, " t" + tick + (kind == 3 ? "lx" : "lz") + "0+-".charAt(mode - 1)));
            return ExactRivalCut.marked(split, own);
        }
        if (kind > 0) {
            double[][] cut = {{Double.NEGATIVE_INFINITY, -SLOW}, {-SLOW, SLOW}, {SLOW, Double.POSITIVE_INFINITY}};
            for (int side = 0; side < 3; side++) split.add(ExactRivalCut.speed(tick, kind - 1, cut[side][0], cut[side][1], " t" + tick + (kind == 1 ? "vx" : "vz") + "-0+".charAt(side)));
            return ExactRivalCut.marked(split, own);
        }
        double angle = Math.atan2(aim[tick - first][1], aim[tick - first][0]);
        double middle = 0;
        double half = 0;
        for (int e = 0; e < f.edges; e++) {
            if (!f.edgeOpen[e] || f.tick[f.from[e]] != tick || !f.ringed(e) || !ExactRivalCut.leaps(f, e)) continue;
            middle = f.arc[3 * e];
            half = f.arc[3 * e + 1];
        }
        return ExactRivalCut.marked(leaping(tick, angle, middle, half), own);
    }

    private static List<ExactRivalCut> leaping(int tick, double angle, double middle, double half) {
        List<ExactRivalCut> split = new ArrayList<ExactRivalCut>();
        int many = half > 0 ? 2 : 5;
        double off = half > 0 ? Math.max(-0.6 * half, Math.min(0.6 * half, Math.IEEEremainder(angle - middle, 2 * Math.PI))) : 0;
        for (int i = 0; i < many; i++) {
            double wide = half > 0 ? 0.5 * (half + (i == 0 ? off : -off)) : 0.25 * Math.PI;
            double at = half > 0 ? middle + (i == 0 ? -half + wide : half - wide) : angle + (i + 0.5) * 0.5 * Math.PI;
            split.add(i == 4 ? ExactRivalCut.walk(tick, " t" + tick + "walk") : ExactRivalCut.run(tick, at, wide + 1.0e-6, String.format(Locale.ROOT, " t%djump%.0f+%.0f", tick, Math.toDegrees(at), Math.toDegrees(wide))));
        }
        Collections.reverse(split);
        return split;
    }

    private static double clipped(ExactRivalField f, double[] flow, double[] in, int e, int a) {
        double y = flow[5 * e];
        if (!f.loose(e, a) || y < 1.0e-9) return 0;
        double move = (in[5 * e + 1 + a] - flow[5 * e + 1 + a]) / y;
        double wish = in[5 * e + 3 + a] / y / f.rows[(2 * e + a) * ExactRivalField.ROW + ExactRivalField.KEEP];
        double off = Math.min(Math.abs(move), Math.abs(move - wish));
        for (int k = 1; k * ExactRivalCut.STEP <= Math.abs(wish) + 1.0e-6; k++) off = Math.min(off, Math.abs(move - wish + Math.copySign(k * ExactRivalCut.STEP, wish)));
        return off;
    }

    private static List<ExactRivalCut> clips(ExactRivalField f, int tick, int a) {
        double most = 0;
        double least = 0;
        for (int e = 0; e < f.edges; e++) {
            if (!f.edgeOpen[e] || f.tick[f.from[e]] != tick || !f.loose(e, a)) continue;
            most = Math.max(most, f.fastest(e, a) + f.push[e] + SLOW);
            least = Math.min(least, f.slowest(e, a) - f.push[e] - SLOW);
        }
        List<ExactRivalCut> split = new ArrayList<ExactRivalCut>();
        String name = " t" + tick + (a == 0 ? "cx" : "cz");
        for (int k = 1; k * ExactRivalCut.STEP <= -least + 1.0e-6; k++) split.add(ExactRivalCut.clip(tick, a, -k, name + -k));
        for (int k = 1; k * ExactRivalCut.STEP <= most + 1.0e-6; k++) split.add(ExactRivalCut.clip(tick, a, ExactRivalCut.STANDS + k, name + "+" + k));
        split.add(ExactRivalCut.clip(tick, a, ExactRivalCut.STANDS, name + "stands"));
        split.add(ExactRivalCut.clip(tick, a, ExactRivalCut.MOVES, name + "moves"));
        return split;
    }

    private static List<ExactRivalCut> fuller(ExactRivalField f, int tick, double angle) {
        for (int e = 0; e < f.edges; e++) if (f.edgeOpen[e] && f.tick[f.from[e]] == tick && ExactRivalCut.leaps(f, e)) return leaping(tick, angle, 0, 0);
        double middle = 0;
        double half = 0;
        for (int e = 0; e < f.edges; e++) {
            if (!f.edgeOpen[e] || f.tick[f.from[e]] != tick || !f.ringed(e) || !ExactRivalCut.gapped(f, e)) continue;
            middle = f.arc[3 * e];
            half = f.arc[3 * e + 1];
        }
        List<ExactRivalCut> split = new ArrayList<ExactRivalCut>();
        int many = half > 0 ? 2 : 4;
        double off = half > 0 ? Math.max(-0.6 * half, Math.min(0.6 * half, Math.IEEEremainder(angle - middle, 2 * Math.PI))) : 0;
        for (int i = 0; i < many; i++) {
            double own = half > 0 ? 0.5 * (half + (i == 0 ? off : -off)) : 0.25 * Math.PI;
            double at = half > 0 ? middle + (i == 0 ? -half + own : half - own) : angle + (i + 0.5) * 0.5 * Math.PI;
            split.add(ExactRivalCut.full(tick, at, own + 1.0e-6, String.format(Locale.ROOT, " t%dfull%.0f+%.0f", tick, Math.toDegrees(at), Math.toDegrees(own))));
        }
        if (half == 0) split.add(ExactRivalCut.creep(tick, " t" + tick + "creep"));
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
        for (int a = 0; a < 2; a++) for (int k = 0; k < 4; k++) h = 31 * h + (f.loose(e, a) && k == ExactRivalField.GAIN ? 7 : Double.doubleToLongBits(f.rows[(2 * e + a) * ExactRivalField.ROW + k]));
        if (f.soft[e]) for (int k = 0; k < 4; k++) h = 31 * h + (f.fixed[2 * e + k / 2] == 0 ? 3 : Double.doubleToLongBits(f.drive[4 * e + k]));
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
        List<ExactRivalCut> asked = new ArrayList<ExactRivalCut>();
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
            List<ExactRivalCut> more = real(own.field, way, cone, 0.002, last, leaf.base);
            if (more == null) {
                tell("CHAIN cost %.7f bound %.7f gap %.1e depth %d dug %d %s at %.1f s", cone.cost, cone.bound, cone.gap(), leaf.step.depth, count, own.path(), seconds());
                if (ended(own.field, way, leaf.path() + own.path(), false) == LANDED) return LANDED;
                more = real(own.field, way, cone, FINE, last, leaf.base);
                tell("CHAIN LOST, %s", more == null ? "nothing left to split" : "split" + more.get(0).name);
                if (more == null) continue;
            }
            if (count == 0) forced.addAll(more);
            asked.add(more.get(0));
            for (ExactRivalCut cut : more) stack.add(new Leaf(own.field.with(Collections.singletonList(cut)), new Step(own.step, cut, true)));
        }
        if (dug++ % 40 == 0) tell("BUSY%s", busiest());
        if (dug % 40 == 1) tell("DUG depth %d left %d best %.7f forced %d sorted %s first %s", leaf.step.depth, stack.size(), nearest, forced.size(), !pure, one.openEdges());
        if (!stack.isEmpty()) synchronized (this) {
            unsure++;
        }
        else if (LIVELY + SHARP > 0) dug(asked);
        return NONE;
    }

    private int ended(ExactRivalField f, double[] flow, String path, boolean sure) {
        List<double[]> states = new ArrayList<double[]>();
        List<ExactRivalPlace> on = new ArrayList<ExactRivalPlace>();
        StringBuilder b = new StringBuilder("OPEN CHAIN").append(path).append('\n');
        StringBuilder name = new StringBuilder();
        double high = 0;
        for (int t = f.tick[0], more = 1; more > 0; t++) {
            int best = -1;
            for (int e = 0; e < f.edges; e++) if (f.edgeOpen[e] && f.tick[f.from[e]] == t && (best < 0 || flow[5 * e] > flow[5 * best])) best = e;
            if (best < 0) break;
            name.append(on.size() == 0 ? "" : " ").append(f.origin[f.to[best]]).append(':').append(way(f, best));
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
            if (!tried.add(name.toString()) && !sure || !sure && tried.size() > MOST_TRIED) return LOST;
        }
        boolean landed = lander != null && lander.land(states, on);
        synchronized (this) {
            found |= landed;
            if (!landed && sure) failed++;
            return landed || lander == null || failed >= MOST_FAILED ? LANDED : LOST;
        }
    }

    private List<Leaf> fail(Leaf leaf, double[] flow) {
        if (walker != null && front == null && WALKS > 0) {
            if (ended(leaf.field, flow, leaf.path(), false) == LANDED) return null;
            List<Leaf> out = walked(leaf, WALKS);
            if (out != null || found) return found ? null : out;
        }
        return ended(leaf.field, flow, leaf.path(), true) == LANDED ? null : new ArrayList<Leaf>();
    }
}
