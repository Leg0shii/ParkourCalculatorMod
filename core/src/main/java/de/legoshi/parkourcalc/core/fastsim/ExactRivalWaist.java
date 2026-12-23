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
    private static final double COARSE = Double.parseDouble(System.getProperty("pkc.proof.waistCoarse", "1"));
    private static final double NEAR = Double.parseDouble(System.getProperty("pkc.proof.waistNear", "0.01"));
    private static final int SETS = Integer.getInteger("pkc.proof.waistSets", 1);
    private static final int ROUNDS = Integer.getInteger("pkc.proof.waistRounds", 4);
    private static final double TREE = Double.parseDouble(System.getProperty("pkc.proof.waistTree", "0"));
    private static final int TREE_MOST = Integer.getInteger("pkc.proof.waistTreeMost", 300);
    private static final boolean AGAIN = Boolean.getBoolean("pkc.proof.waistAgain");
    private static final double WORTH = 0.9;
    private static final int LOUD = Integer.getInteger("pkc.proof.waistLoud", 1000);

    private static final class Part {
        final List<List<ProofSearch.Entry>> kept;
        final long used;
        final int depth;
        final String name;

        Part(List<List<ProofSearch.Entry>> kept, long used, int depth, String name) {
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
    int parts;
    int bySets;
    int byWalk;
    int byTree;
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
        divide(new Part(kept, 0L, 0, ""));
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
        if (say != null) say.accept(String.format(Locale.ROOT, "WAIST parts %d refused by sets %d by the walk %d by the tree %d split %d deepest %d left %d", parts, bySets, byWalk, byTree, split, deepest, open.size()));
        if (truth != null && !over) wrong = "WAIST REFUSED A REAL PATH, by sets " + bySets + " by the walk " + byWalk;
        if (found != null) return ExactRun.Decide.FOUND;
        return over ? ExactRun.Decide.UNKNOWN : ExactRun.Decide.REFUSED;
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

    private void look(Part part) throws Exception {
        long begin = System.nanoTime();
        int size = part.size();
        ProofTrail trail = new ProofTrail(part.kept, true);
        List<List<ProofSearch.Entry>> kept = part.kept;
        for (int round = 0; round < ROUNDS; round++) {
            ProofSearch.Result r = pass(trail);
            if (r == null) {
                over = true;
                return;
            }
            if (r.goal == null || !ExactRun.pulled(new ExactBack(problem.rules(), problem.goal), r.layers, false)) {
                done(part, "refused by sets", size, begin);
                return;
            }
            kept = alive(r.layers);
            trail = new ProofTrail(kept, true);
            int now = new Part(kept, 0L, 0, "").size();
            boolean worth = now < WORTH * size;
            size = now;
            if (!worth) break;
        }
        Part rest = new Part(kept, part.used, part.depth, part.name);
        ExactLandDecide walk = new ExactLandDecide(problem, this::late, Math.max(1L, deadline - System.nanoTime()));
        walk.threads = 1;
        if (say != null && part.depth >= LOUD) walk.say = say;
        int answer = walk.decide(trail, kept, waist(kept, part.used) < 0 && (TREE == 0 || size > TREE_MOST) ? Long.MAX_VALUE / 4 : (long) (WALK * 1.0e9));
        if (answer == ExactRun.Decide.FOUND && truth == null) {
            synchronized (this) {
                if (found == null) found = new ArrayList<ExactLand.Move>(walk.found);
                over = true;
            }
            return;
        }
        if (answer == ExactRun.Decide.REFUSED) {
            done(part, "refused by the walk", size, begin);
            return;
        }
        if (late()) {
            over = true;
            return;
        }
        if (TREE > 0 && size <= TREE_MOST) {
            ExactRivalDecide tree = new ExactRivalDecide(problem, this::late, Math.max(1L, deadline - System.nanoTime()));
            tree.threads = 1;
            if (say != null && part.depth >= LOUD) tree.say = say;
            answer = tree.decide(trail, kept, waist(kept, part.used) < 0 ? Long.MAX_VALUE / 4 : (long) (TREE * 1.0e9));
            if (answer == ExactRun.Decide.FOUND && truth == null) {
                synchronized (this) {
                    if (found == null) found = new ArrayList<ExactLand.Move>(tree.found);
                    over = true;
                }
                return;
            }
            if (answer == ExactRun.Decide.REFUSED) {
                synchronized (this) {
                    byTree++;
                }
                done(part, "refused by the tree", size, begin);
                return;
            }
            kept = alive(kept);
            rest = new Part(kept, part.used, part.depth, part.name);
        }
        if (late() || waist(kept, part.used) < 0) {
            over = true;
            return;
        }
        synchronized (this) {
            parts++;
            split++;
        }
        tell(part, "split", size, begin);
        divide(rest);
    }

    private synchronized void done(Part part, String how, int size, long begin) {
        parts++;
        if (how.endsWith("sets")) bySets++;
        else if (how.endsWith("walk")) byWalk++;
        deepest = Math.max(deepest, part.depth);
        tell(part, how, size, begin);
    }

    private void tell(Part part, String what, int size, long begin) {
        if (say != null) say.accept(String.format(Locale.ROOT, "PART%s from %d places, %d left, %s, seconds %.2f", part.name, part.size(), size, what, (System.nanoTime() - begin) / 1e9));
    }

    private ProofSearch.Result pass(ProofTrail trail) throws Exception {
        ProofSearch search = new ProofSearch(problem::rules, problem.reach, problem.goal, problem.horizon, 1, SETS, NEAR, true, deadline - System.nanoTime(), null);
        search.map = problem.map;
        search.liquids = problem.liquids;
        search.ahead = ahead.toArray(new ExactLookAhead[0]);
        search.trail = trail;
        search.stop = this::late;
        search.tiles = problem.rules().tiles;
        search.wide = ProofReach.WIDEST * COARSE;
        search.frame = problem.region;
        search.through = true;
        ExactRun.Pass shape = ExactRun.passes().get(1);
        ProofSearch.Result r = search.run(problem.first(problem.rules(), false, false, shape.shape));
        return r.stopped || search.unsupported || search.leftRegion ? null : r;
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
        int fresh = narrowest(kept, used);
        return fresh >= 0 || !AGAIN ? fresh : narrowest(kept, 0L);
    }

    private static int narrowest(List<List<ProofSearch.Entry>> kept, long used) {
        int best = -1;
        double least = Double.POSITIVE_INFINITY;
        for (int t = 1; t < kept.size(); t++) {
            int n = kept.get(t).size();
            if (n < 2 || t < 64 && (used >>> t & 1L) != 0L) continue;
            double score = n / (2.0 + Math.min(t, kept.size() - t));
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
                made.add(new Part(own, part.used | (at < 64 ? 1L << at : 0L), part.depth + 1, part.name + " t" + at + "/" + i));
            }
            List<List<ProofSearch.Entry>> early = new ArrayList<List<ProofSearch.Entry>>(part.kept);
            boolean ends = false;
            for (int t = 0; t < at; t++) for (ProofSearch.Entry e : part.kept.get(t)) ends |= e.hit;
            for (int t = at; t < early.size(); t++) early.set(t, new ArrayList<ProofSearch.Entry>());
            if (ends) made.add(new Part(early, part.used | (at < 64 ? 1L << at : 0L), part.depth + 1, part.name + " before t" + at));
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
