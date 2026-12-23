package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;

final class ExactRivalWaist {

    static final double FIRST = Double.parseDouble(System.getProperty("pkc.proof.waist", "0"));
    private static final double WALK = Double.parseDouble(System.getProperty("pkc.proof.waistWalk", "2"));
    private static final int FINE = Integer.getInteger("pkc.proof.waistFine", 0);
    private static final int FINE_MOST = Integer.getInteger("pkc.proof.waistFineMost", 400);
    private static final int FINE_SETS = Integer.getInteger("pkc.proof.waistFineSets", 4);
    private static final double MIDDLE = Double.parseDouble(System.getProperty("pkc.proof.waistMiddle", "2"));
    private static final double LONG = Double.parseDouble(System.getProperty("pkc.proof.waistLong", "1.5"));
    private static final int SMALL = Integer.getInteger("pkc.proof.waistSmall", 150);
    private static final double LAST = Double.parseDouble(System.getProperty("pkc.proof.waistLast", "15"));
    private static final double TREE = Double.parseDouble(System.getProperty("pkc.proof.waistTree", "0"));
    private static final int TREE_MOST = Integer.getInteger("pkc.proof.waistTreeMost", 200);
    private static final double COARSE = Double.parseDouble(System.getProperty("pkc.proof.waistCoarse", "1"));
    private static final double NEAR = Double.parseDouble(System.getProperty("pkc.proof.waistNear", "0.01"));
    private static final int SETS = Integer.getInteger("pkc.proof.waistSets", 1);
    private static final int ROUNDS = Integer.getInteger("pkc.proof.waistRounds", 4);
    private static final double WORTH = 0.9;
    private static final boolean TAILS = !"false".equals(System.getProperty("pkc.proof.waistTails"));
    private static final int LEAN = Integer.getInteger("pkc.proof.waistLean", 0);
    private static final int LOUD = Integer.getInteger("pkc.proof.waistLoud", 1000);

    private static final class Part {
        final List<List<ProofSearch.Entry>> kept;
        final long used;
        final int depth;
        final String name;
        final double share;
        int at = -1;

        Part(List<List<ProofSearch.Entry>> kept, long used, int depth, String name, double share) {
            this.share = share;
            this.kept = kept;
            this.used = used;
            this.depth = depth;
            this.name = name;
        }

        int size() {
            int n = 0;
            for (List<ProofSearch.Entry> layer : kept) n += layer.size();
            return n;
        }
    }

    private final ExactCase problem;
    private final List<ExactLookAhead> ahead;
    private final BooleanSupplier stopped;
    private final long deadline;
    private final ArrayDeque<Part> open = new ArrayDeque<Part>();
    private int busy;
    private volatile boolean over;
    private Throwable fault;
    Consumer<String> say;
    List<ExactLand.Move> found;
    Predicate<List<List<ProofSearch.Entry>>> truth;
    String wrong;
    boolean rounded = ExactRun.ROUNDED;
    int parts;
    double closed;
    int bySets;
    int byTree;
    int stuck;
    int byWalk;
    int split;
    int deepest;

    ExactRivalWaist(ExactCase problem, List<ExactLookAhead> ahead, BooleanSupplier stopped, long deadline) {
        this.problem = problem;
        this.ahead = ahead;
        this.stopped = stopped;
        this.deadline = deadline;
    }

    int decide(List<List<ProofSearch.Entry>> layers, int threads) throws InterruptedException {
        List<List<ProofSearch.Entry>> kept = alive(layers);
        divide(new Part(kept, 0L, 0, "", 1.0));
        List<Thread> crew = new ArrayList<Thread>();
        for (int i = 0; i < threads; i++) {
            Thread worker = new Thread(this::work, "route-exact-waist-" + i);
            worker.setDaemon(true);
            worker.setPriority(Thread.currentThread().getPriority());
            crew.add(worker);
            worker.start();
        }
        for (Thread worker : crew) worker.join();
        if (fault != null) throw new IllegalStateException(fault);
        if (say != null) say.accept(String.format(Locale.ROOT, "WAIST closed %.5f parts %d refused by sets %d by the walk %d (tree %d) split %d stuck %d deepest %d left %d", closed, parts, bySets, byWalk, byTree, split, stuck, deepest, open.size()));
        if (truth != null && !over && stuck == 0) wrong = "WAIST REFUSED A REAL PATH, by sets " + bySets + " by the walk " + byWalk;
        if (found != null) return ExactRun.Decide.FOUND;
        return over || stuck > 0 ? ExactRun.Decide.UNKNOWN : ExactRun.Decide.REFUSED;
    }

    private boolean late() {
        return over || System.nanoTime() > deadline || stopped != null && stopped.getAsBoolean();
    }

    private void work() {
        while (true) {
            Part part;
            synchronized (this) {
                while (open.isEmpty() && busy > 0 && !over) {
                    try {
                        wait(50);
                    } catch (InterruptedException e) {
                        over = true;
                    }
                }
                if (late() && (!open.isEmpty() || busy > 0)) over = true;
                if (over || open.isEmpty()) {
                    notifyAll();
                    return;
                }
                part = open.pop();
                busy++;
            }
            try {
                look(part);
            } catch (Throwable e) {
                synchronized (this) {
                    fault = e;
                    over = true;
                }
            }
            synchronized (this) {
                busy--;
                notifyAll();
            }
        }
    }

    private ProofTrail trail(List<List<ProofSearch.Entry>> kept) {
        ProofTrail out = new ProofTrail(kept, true);
        out.rounded = rounded;
        return out;
    }

    private void look(Part part) throws Exception {
        long begin = System.nanoTime();
        int size = part.size();
        ProofTrail trail = trail(part.kept);
        List<List<ProofSearch.Entry>> kept = part.kept;
        if (TAILS && part.at > 0) {
            kept = tail(part.kept, part.at, trail);
            if (kept == null) {
                over = true;
                return;
            }
            if (kept.get(part.at).isEmpty()) {
                done(part, true, size, begin);
                return;
            }
            trail = trail(kept);
            size = new Part(kept, 0L, 0, "", 1.0).size();
        }
        int fine = 0;
        for (int round = 0; round < ROUNDS + FINE; round++) {
            if (round >= ROUNDS && fine == 0) fine = 1;
            if (fine > 0 && (fine > FINE || size > FINE_MOST)) break;
            ProofSearch.Result r = pass(trail, fine);
            if (r == null) {
                over = true;
                return;
            }
            if (r.goal == null || !ExactRun.pulled(new ExactBack(problem.rules(), problem.goal), r.layers, false)) {
                done(part, true, size, begin);
                return;
            }
            kept = alive(r.layers);
            trail = trail(kept);
            int now = new Part(kept, 0L, 0, "", 1.0).size();
            boolean worth = now < WORTH * size;
            size = now;
            if (fine > 0 || !worth) fine++;
        }
        List<ExactLand.Move> way = null;
        ExactLandDecide walk = new ExactLandDecide(problem, this::late, Math.max(1L, deadline - System.nanoTime()));
        walk.threads = 1;
        if (say != null && part.depth >= LOUD) walk.say = say;
        boolean last = waist(kept, part.used) < 0;
        int answer = walk.decide(trail, kept, (long) ((last ? LAST : size <= SMALL ? LONG : WALK) * 1.0e9));
        if (answer == ExactRun.Decide.UNKNOWN && size <= TREE_MOST && TREE > 0.0 && !late()) {
            ExactRivalDecide tree = new ExactRivalDecide(problem, this::late, (long) (TREE * 1.0e9));
            if (say != null && part.depth >= LOUD) tree.say = say;
            answer = tree.decide(trail, kept, (long) (TREE * 1.0e9));
            if (answer == ExactRun.Decide.REFUSED) byTree++;
            way = tree.found;
            kept = alive(kept);
        }
        if (answer == ExactRun.Decide.FOUND && truth == null) {
            synchronized (this) {
                if (found == null) found = new ArrayList<ExactLand.Move>(way == null ? walk.found : way);
                over = true;
            }
            return;
        }
        if (answer == ExactRun.Decide.REFUSED) {
            done(part, false, size, begin);
            return;
        }
        if (late()) {
            over = true;
            return;
        }
        if (last) {
            synchronized (this) {
                parts++;
                stuck++;
            }
            tell(part, "stuck", size, begin);
            return;
        }
        synchronized (this) {
            parts++;
            split++;
        }
        tell(part, "split", size, begin);
        divide(new Part(kept, part.used, part.depth, part.name, part.share));
    }

    private synchronized void done(Part part, boolean sets, int size, long begin) {
        parts++;
        if (sets) bySets++;
        else byWalk++;
        deepest = Math.max(deepest, part.depth);
        closed += part.share;
        tell(part, sets ? "refused by sets" : "refused by the walk", size, begin);
    }

    private void tell(Part part, String what, int size, long begin) {
        if (say != null) say.accept(String.format(Locale.ROOT, "PART %.5f closed%s from %d places, %d left, %s, seconds %.2f", closed, part.name, part.size(), size, what, (System.nanoTime() - begin) / 1e9));
    }

    private int[] lean(ProofTrail trail) {
        int[] out = new int[problem.horizon + 2];
        for (int t = 0; t < out.length; t++) {
            int places = t < trail.kept.size() ? trail.kept.get(t) : 0;
            out[t] = Math.max(SETS, places == 0 ? SETS : Math.min(64, LEAN / places));
        }
        return out;
    }

    private List<List<ProofSearch.Entry>> tail(List<List<ProofSearch.Entry>> kept, int at, ProofTrail trail) throws Exception {
        ProofSearch.Entry gate = kept.get(at).get(0);
        ProofNode node = gate.node.with(gate.node.set.in(ExactRun.passes().get(1).shape));
        ProofSearch.Entry first = gate.shape == null ? new ProofSearch.Entry(node, null, 0, gate.low, gate.high) : new ProofSearch.Entry(node, null, 0, gate.shape);
        ProofSearch search = search(trail, 0);
        ProofSearch.Result r = search.run(first);
        if (r.stopped || search.unsupported || search.leftRegion || late()) return null;
        List<List<ProofSearch.Entry>> out = new ArrayList<List<ProofSearch.Entry>>(kept);
        if (r.goal != null) new ExactBack(problem.rules(), problem.goal).tighten(r.layers, false);
        for (int t = at; t < out.size(); t++) {
            List<ProofSearch.Entry> own = new ArrayList<ProofSearch.Entry>();
            if (r.goal != null && t < r.layers.size()) for (ProofSearch.Entry e : r.layers.get(t)) {
                e.hit &= e.alive;
                if (e.alive) own.add(e);
            }
            out.set(t, own);
        }
        return out;
    }

    private ProofSearch.Result pass(ProofTrail trail, int fine) throws Exception {
        ProofSearch search = search(trail, fine);
        ProofSearch.Result r = search.run(problem.first(problem.rules(), false, false, shape(fine)));
        return r.stopped || search.unsupported || search.leftRegion ? null : r;
    }

    private static ExactSetShape shape(int fine) {
        return fine == 0 ? ExactRun.passes().get(1).shape : ExactSetShape.of(32, 12, 12);
    }

    private ProofSearch search(ProofTrail trail, int fine) throws Exception {
        ProofSearch search = new ProofSearch(problem::rules, problem.reach, problem.goal, problem.horizon, 1, fine == 0 ? SETS : FINE_SETS, NEAR / Math.pow(4.0, fine), true, deadline - System.nanoTime(), null);
        search.map = problem.map;
        search.liquids = problem.liquids;
        search.ahead = ahead.toArray(new ExactLookAhead[0]);
        search.trail = trail;
        search.setsAt = LEAN <= 0 ? null : lean(trail);
        search.stop = this::late;
        search.tiles = problem.rules().tiles;
        search.wide = ProofReach.WIDEST * COARSE / Math.pow(4.0, fine);
        search.frame = problem.region;
        search.through = true;
        search.branches = fine > 0;
        return search;
    }

    private static List<List<ProofSearch.Entry>> alive(List<List<ProofSearch.Entry>> layers) {
        List<List<ProofSearch.Entry>> out = new ArrayList<List<ProofSearch.Entry>>();
        for (List<ProofSearch.Entry> layer : layers) {
            List<ProofSearch.Entry> own = new ArrayList<ProofSearch.Entry>();
            for (ProofSearch.Entry e : layer) if (e.alive) own.add(e);
            out.add(own);
        }
        return out;
    }

    private static int waist(List<List<ProofSearch.Entry>> kept, long used) {
        int best = -1;
        double least = Double.POSITIVE_INFINITY;
        for (int t = 1; t < kept.size(); t++) {
            int n = kept.get(t).size();
            if (n < 2 || t < 64 && (used >>> t & 1L) != 0L) continue;
            double score = n / Math.pow(2.0 + Math.min(t, kept.size() - t), MIDDLE);
            if (score >= least) continue;
            least = score;
            best = t;
        }
        return best;
    }

    private void divide(Part part) {
        int at = waist(part.kept, part.used);
        List<Part> made = new ArrayList<Part>();
        if (at < 0) made.add(part);
        else {
            for (int i = 0; i < part.kept.get(at).size(); i++) {
                List<List<ProofSearch.Entry>> own = new ArrayList<List<ProofSearch.Entry>>(part.kept);
                own.set(at, Collections.singletonList(part.kept.get(at).get(i)));
                Part one = new Part(own, part.used | (at < 64 ? 1L << at : 0L), part.depth + 1, part.name + " t" + at + "/" + i, part.share / (part.kept.get(at).size() + 1));
                one.at = at;
                made.add(one);
            }
            List<List<ProofSearch.Entry>> early = new ArrayList<List<ProofSearch.Entry>>(part.kept);
            boolean ends = false;
            for (int t = 0; t < at; t++) for (ProofSearch.Entry e : part.kept.get(t)) ends |= e.hit;
            for (int t = at; t < early.size(); t++) early.set(t, new ArrayList<ProofSearch.Entry>());
            if (!ends) closed += part.share / (part.kept.get(at).size() + 1);
            else made.add(new Part(early, part.used | (at < 64 ? 1L << at : 0L), part.depth + 1, part.name + " before t" + at, part.share / (part.kept.get(at).size() + 1)));
        }
        Collections.reverse(made);
        if (truth != null) {
            made.removeIf(p -> !truth.test(p.kept));
        }
        synchronized (this) {
            for (Part p : made) open.push(p);
            notifyAll();
        }
    }
}
