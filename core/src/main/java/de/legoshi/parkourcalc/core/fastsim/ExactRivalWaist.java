package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.function.BooleanSupplier;

final class ExactRivalWaist {

    private static final double THIN = 2.0;
    private static final double QUICK = 0.3;
    private static final int THIN_MOST = 500;
    private static final int THINS = 2;
    private static final int SMALL = 80;
    private static final double WALK = 2.0;
    private static final double EACH = 0.006;
    private static final int FINE_SETS = 4;
    private static final double MIDDLE = 3.0;
    private static final double LONG = 12.0;
    private static final double LAST = 20.0;
    private static final double[] COARSE = {1.0, 0.25, 0.06};
    private static final int[] FINER = {0, 400};
    private static final double SHRUNK = 99.0;
    private static final int SILENT = 3;
    private static final int TICKS = 1;
    private static final int WIDEST = 60;
    private static final double NEAR = 0.01;
    private static final int SETS = 1;
    private static final int MORE_SETS = 1;
    private static final int FEW = 150;
    private static final int ROUNDS = 4;
    private static final double WORTH = 0.9;
    private static final double ACTIVE = 1.0;
    private static final int LOOKS = 0;
    private static final int LEVELS = 3;

    private static final int SHOW = 0;

    private final ExactCase problem;
    private final List<ExactLookAhead> ahead;
    private final BooleanSupplier stopped;
    private final long deadline;
    private final ArrayDeque<ExactRivalParts.Part> open = new ArrayDeque<ExactRivalParts.Part>();
    private int busy;
    private volatile boolean shown;
    private final List<ExactRivalParts.Part> hard = new ArrayList<ExactRivalParts.Part>();
    private double[] won;
    private double[] asked;
    private volatile boolean over;
    private Throwable fault;
    ExactLearn learned;
    ExactGate gate;
    List<ExactLand.Move> found;
    boolean rounded = ExactRun.ROUNDED;
    double closed;
    int stuck;
    int deepest;

    ExactRivalWaist(ExactCase problem, List<ExactLookAhead> ahead, BooleanSupplier stopped, long deadline) {
        this.problem = problem;
        this.ahead = ahead;
        this.stopped = stopped;
        this.deadline = deadline;
    }

    int decide(List<List<ProofSearch.Entry>> layers, int threads) throws InterruptedException {
        won = new double[problem.horizon + 3];
        asked = new double[problem.horizon + 3];
        ExactRivalParts.Part whole = new ExactRivalParts.Part(alive(layers), 0L, 0, "", 1.0);
        whole.learned = learned;
        divide(whole);
        if (problem.modes != null) meet();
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
        if (found != null) return ExactRun.Decide.FOUND;
        return over || stuck > 0 ? ExactRun.Decide.UNKNOWN : ExactRun.Decide.REFUSED;
    }

    private void meet() {
        List<List<ProofSearch.Entry>> all = new ArrayList<List<ProofSearch.Entry>>();
        for (ExactRivalParts.Part part : open) all.addAll(part.kept);
        problem.modes.width = 1;
        problem.modes.meet(all);
    }

    private static int size(List<List<ProofSearch.Entry>> kept) {
        int n = 0;
        for (List<ProofSearch.Entry> layer : kept) n += layer.size();
        return n;
    }

    private boolean late() {
        return over || System.nanoTime() > deadline || stopped != null && stopped.getAsBoolean();
    }

    private void work() {
        while (true) {
            ExactRivalParts.Part part;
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
            boolean settled = false;
            try {
                settled = look(part);
            } catch (Throwable e) {
                synchronized (this) {
                    fault = e;
                    over = true;
                }
            }
            synchronized (this) {
                if (!settled) open.push(part);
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

    private ExactCase own(List<List<ProofSearch.Entry>> kept) {
        return problem.modes == null ? problem : problem.with(problem.modes.near(kept));
    }

    private boolean look(ExactRivalParts.Part part) throws Exception {
        long begin = System.nanoTime();
        int size = size(part.kept);
        ProofTrail trail = trail(part.kept);
        List<List<ProofSearch.Entry>> kept = part.kept;
        ExactCase problem = own(kept);
        double before = 0.0;
        double finest = Double.POSITIVE_INFINITY;
        int thins = 0;
        ExactLearn learned = part.learned;
        for (int round = 0; round < ROUNDS; round++) {
            double coarse = coarse(size);
            finest = Math.min(finest, coarse / Math.pow(4.0, part.level));
            if (round > 0) problem = own(kept);
            ProofSearch.Result r = pass(problem, trail, coarse, size > FEW ? SETS : MORE_SETS, part.level);
            if (r == null) {
                over = true;
                return false;
            }
            if (r.goal == null || !ExactRun.pulled(new ExactBack(problem.rules(), problem.goal), r.layers, false)) {
                done(part, true, size, begin);
                return true;
            }
            kept = alive(r.layers);
            trail = trail(kept);
            int now = size(kept);
            boolean worth = now < WORTH * size || coarse != before && round > 0 || coarse(now) < coarse(size);
            before = coarse;
            size = now;
            if (worth && round + 1 < ROUNDS) continue;
            if (size > THIN_MOST || thins >= THINS || late()) break;
            if (thins++ == 0) {
                ExactLandDecide quick = new ExactLandDecide(problem, this::late, Math.max(1L, deadline - System.nanoTime()));
                quick.threads = 1;
                quick.last = learned;
                int answer = quick.decide(trail, kept, (long) (QUICK * 1.0e9));
                learned = quick.last;
                if (answer == ExactRun.Decide.FOUND) {
                    keep(quick.found);
                    return true;
                }
                if (answer == ExactRun.Decide.REFUSED) {
                    synchronized (this) {
                    }
                    done(part, false, size, begin);
                    return true;
                }
            }
            ExactRivalDecide tree = new ExactRivalDecide(problem, this::late, (long) (THIN * 1.0e9));
            tree.shaves = true;
            if (tree.thin(trail, kept, (long) (THIN * 1.0e9)) == ExactRun.Decide.REFUSED) {
                synchronized (this) {
                }
                done(part, false, size, begin);
                return true;
            }
            if (!tree.thinned()) break;
            kept = alive(kept);
            trail = trail(kept);
            round = -1;
        }
        problem = own(kept);
        if (size <= SHOW && part.depth >= 4 && !shown) {
            shown = true;
        }
        ExactLandDecide walk = new ExactLandDecide(problem, this::late, Math.max(1L, deadline - System.nanoTime()));
        walk.threads = 1;
        walk.last = learned;
        long used = finest < part.coarse ? 0L : part.used;
        boolean last = narrow(kept, used).isEmpty();
        if (!last && size > SHRUNK * part.asked && part.silent < SILENT) {
            synchronized (this) {
            }
            ExactRivalParts.Part next = new ExactRivalParts.Part(kept, used, part.depth, part.name, part.share);
            next.asked = part.asked;
            next.coarse = Math.min(part.coarse, finest);
            next.silent = part.silent + 1;
            next.same = part.same;
            next.level = part.level;
            next.learned = learned;
            next.at = part.at;
            divide(next);
            return true;
        }
        int same = size > WORTH * part.asked ? part.same + 1 : 0;
        int answer = walk.decide(trail, kept, (long) ((last ? LAST * (1 << 2 * part.level) : patience(size, same)) * 1.0e9));
        if (answer == ExactRun.Decide.FOUND) {
            keep(walk.found);
            return true;
        }
        if (answer == ExactRun.Decide.REFUSED) {
            done(part, false, size, begin);
            return true;
        }
        if (late()) {
            over = true;
            return false;
        }
        if (last && part.level < LEVELS) {
            ExactRivalParts.Part again = new ExactRivalParts.Part(kept, 0L, part.depth, part.name + " again", part.share);
            again.level = part.level + 1;
            again.learned = walk.last;
            synchronized (this) {
                open.addLast(again);
                notifyAll();
            }
            return true;
        }
        if (last) {
            synchronized (this) {
                stuck++;
                hard.add(new ExactRivalParts.Part(kept, part.used, part.depth, part.name, part.share));
            }
            return true;
        }
        synchronized (this) {
        }
        ExactRivalParts.Part next = new ExactRivalParts.Part(kept, used, part.depth, part.name, part.share);
        next.asked = size;
        next.same = same;
        next.coarse = Math.min(part.coarse, finest);
        next.level = part.level;
        next.learned = walk.last;
        next.at = part.at;
        divide(next);
        return true;
    }

    private synchronized void keep(List<ExactLand.Move> way) {
        if (found == null) found = new ArrayList<ExactLand.Move>(way);
        over = true;
    }

    private static double patience(int size, int same) {
        double first = size <= SMALL ? LONG : Math.min(WALK, 0.1 + EACH * size);
        return same == 0 ? first : Math.max(first, Math.min(LAST, WALK * (1 << Math.min(same / 2, 10))));
    }

    private synchronized void told(ExactRivalParts.Part part, boolean closed) {
        if (part.at < 0) return;
        asked[part.at]++;
        if (closed) won[part.at]++;
    }

    private synchronized double hope(int tick) {
        return 1.0 + ACTIVE * (1.0 - (won[tick] + 1.0) / (asked[tick] + 2.0));
    }

    private synchronized void done(ExactRivalParts.Part part, boolean sets, int size, long begin) {
        told(part, true);
        if (sets) {
}
        else {
}
        deepest = Math.max(deepest, part.depth);
        closed += part.share;
    }

    private static double coarse(int size) {
        return size > FINER[0] ? COARSE[0] : size > FINER[1] ? COARSE[1] : COARSE[2];
    }

    private ProofSearch.Result pass(ExactCase problem, ProofTrail trail, double coarse, int sets, int fine) throws Exception {
        ProofSearch search = new ProofSearch(problem::rules, problem.reach, problem.goal, problem.horizon, 1, fine == 0 ? sets : FINE_SETS, NEAR / Math.pow(4.0, fine), true, deadline - System.nanoTime(), null);
        search.map = problem.map;
        search.gate = ExactGate.pinned(gate);
        search.liquids = problem.liquids;
        search.ahead = ahead.toArray(new ExactLookAhead[0]);
        search.trail = trail;
        search.setsAt = null;
        search.stop = this::late;
        search.tiles = problem.rules().tiles;
        search.wide = ProofReach.WIDEST * coarse / Math.pow(4.0, fine);
        search.frame = problem.region;
        search.through = true;
        ExactSetShape shape = fine == 0 ? ExactRun.passes().get(1).shape : ExactSetShape.of(32, 12, 12);
        search.branches = fine > 0;
        ProofSearch.Result r = search.run(problem.first(problem.rules(), false, false, shape));
        if (!r.stopped && !search.unsupported && !search.leftRegion) return r;
        return null;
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

    private static List<Integer> narrow(List<List<ProofSearch.Entry>> kept, long used) {
        List<Integer> out = new ArrayList<Integer>();
        for (int t = 1; t < kept.size(); t++) {
            int n = kept.get(t).size();
            if (n < 2 || t < 64 && (used >>> t & 1L) != 0L) continue;
            out.add(t);
        }
        out.sort((a, b) -> Double.compare(score(kept, a), score(kept, b)));
        return out;
    }

    private static double score(List<List<ProofSearch.Entry>> kept, int t) {
        return kept.get(t).size() / Math.pow(2.0 + Math.min(t, kept.size() - t), MIDDLE);
    }

    private static final class Ways {
        final List<List<ProofSearch.Entry>> kept;
        final IdentityHashMap<ProofSearch.Entry, Integer> ids = new IdentityHashMap<ProofSearch.Entry, Integer>();
        final List<ProofSearch.Entry> all = new ArrayList<ProofSearch.Entry>();
        final int[][] in;
        final int[][] out;

        Ways(List<List<ProofSearch.Entry>> kept) {
            this.kept = kept;
            for (List<ProofSearch.Entry> layer : kept) {
                for (ProofSearch.Entry e : layer) {
                    ids.put(e, all.size());
                    all.add(e);
                }
            }
            in = new int[all.size()][];
            out = new int[all.size()][];
            int[] many = new int[all.size()];
            for (int i = 0; i < in.length; i++) {
                List<ProofSearch.Entry> from = all.get(i).sources;
                int[] own = new int[from == null ? 0 : from.size()];
                int n = 0;
                for (int k = 0; k < own.length; k++) {
                    Integer id = ids.get(from.get(k));
                    if (id == null) continue;
                    own[n++] = id;
                    many[id]++;
                }
                in[i] = Arrays.copyOf(own, n);
            }
            for (int i = 0; i < out.length; i++) out[i] = new int[many[i]];
            for (int i = 0; i < in.length; i++) for (int from : in[i]) out[from][--many[from]] = i;
        }

        BitSet through(ProofSearch.Entry e) {
            BitSet seen = new BitSet(all.size());
            int start = ids.get(e);
            seen.set(start);
            int[] stack = new int[all.size() + 1];
            for (int[][] links : new int[][][] {in, out}) {
                int n = 0;
                stack[n++] = start;
                while (n > 0) {
                    for (int other : links[stack[--n]]) {
                        if (seen.get(other)) continue;
                        seen.set(other);
                        stack[n++] = other;
                    }
                }
            }
            return seen;
        }

        List<List<ProofSearch.Entry>> only(BitSet through) {
            List<List<ProofSearch.Entry>> own = new ArrayList<List<ProofSearch.Entry>>();
            for (List<ProofSearch.Entry> layer : kept) {
                List<ProofSearch.Entry> some = new ArrayList<ProofSearch.Entry>();
                for (ProofSearch.Entry e : layer) if (through.get(ids.get(e))) some.add(e);
                own.add(some);
            }
            return own;
        }
    }

    private static double branching(List<BitSet> parts, int all) {
        double low = 0.0;
        double high = 200.0;
        for (int round = 0; round < 40; round++) {
            double middle = 0.5 * (low + high);
            double sum = 0.0;
            for (BitSet part : parts) sum += StrictMath.pow((double) part.cardinality() / all, middle);
            if (sum > 1.0) low = middle;
            else high = middle;
        }
        return high;
    }

    private void divide(ExactRivalParts.Part part) {
        told(part, false);
        List<Integer> ticks = narrow(part.kept, part.used);
        List<ExactRivalParts.Part> made = new ArrayList<ExactRivalParts.Part>();
        if (ticks.isEmpty()) made.add(part);
        else {
            Ways ways = new Ways(part.kept);
            int at = ticks.get(0);
            List<BitSet> through = null;
            double least = Double.POSITIVE_INFINITY;
            for (int k = 0; k < Math.min(Math.max(TICKS, LOOKS / ways.all.size()), ticks.size()); k++) {
                int t = ticks.get(k);
                if (k > 0 && part.kept.get(t).size() > WIDEST) continue;
                List<BitSet> own = new ArrayList<BitSet>();
                for (ProofSearch.Entry e : part.kept.get(t)) own.add(ways.through(e));
                double cost = branching(own, ways.all.size()) * hope(t);
                if (cost >= least) continue;
                least = cost;
                at = t;
                through = own;
            }
            for (int i = 0; i < part.kept.get(at).size(); i++) {
                ExactRivalParts.Part own = new ExactRivalParts.Part(ways.only(through.get(i)), part.used | (at < 64 ? 1L << at : 0L), part.depth + 1, part.name + " t" + at + "/" + i, part.share / (part.kept.get(at).size() + 1));
                own.asked = part.asked;
                own.silent = part.silent;
                own.same = part.same;
                own.coarse = part.coarse;
                own.level = part.level;
                own.learned = part.learned;
                own.at = at;
                made.add(own);
            }
            List<List<ProofSearch.Entry>> early = new ArrayList<List<ProofSearch.Entry>>(part.kept);
            boolean ends = false;
            for (int t = 0; t < at; t++) for (ProofSearch.Entry e : part.kept.get(t)) ends |= e.hit;
            for (int t = at; t < early.size(); t++) early.set(t, new ArrayList<ProofSearch.Entry>());
            if (ends) made.add(new ExactRivalParts.Part(early, part.used | (at < 64 ? 1L << at : 0L), part.depth + 1, part.name + " before t" + at, part.share / (part.kept.get(at).size() + 1)));
            else synchronized (this) {
                closed += part.share / (part.kept.get(at).size() + 1);
            }
        }
        Collections.reverse(made);
        synchronized (this) {
            for (ExactRivalParts.Part p : made) open.push(p);
            notifyAll();
        }
    }
}
