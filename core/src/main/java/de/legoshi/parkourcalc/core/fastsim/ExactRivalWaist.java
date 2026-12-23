package de.legoshi.parkourcalc.core.fastsim;

import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;

final class ExactRivalWaist {

    static final double FIRST = Double.parseDouble(System.getProperty("pkc.proof.waist", "0"));
    private static final boolean APART = !"false".equals(System.getProperty("pkc.press.apart"));
    private static final double THIN = Double.parseDouble(System.getProperty("pkc.proof.waistThin", "2"));
    private static final double QUICK = Double.parseDouble(System.getProperty("pkc.proof.waistQuick", "0.3"));
    private static final int THIN_MOST = Integer.getInteger("pkc.proof.waistThinMost", 500);
    private static final int THINS = Integer.getInteger("pkc.proof.waistThins", 2);
    private static final int SMALL = Integer.getInteger("pkc.proof.waistSmall", 80);
    private static final double WALK = Double.parseDouble(System.getProperty("pkc.proof.waistWalk", "2"));
    private static final double EACH = Double.parseDouble(System.getProperty("pkc.proof.waistEach", "0.006"));
    private static final int FINE_SETS = Integer.getInteger("pkc.proof.waistFineSets", 4);
    private static final double MIDDLE = Double.parseDouble(System.getProperty("pkc.proof.waistMiddle", "3"));
    private static final double LONG = Double.parseDouble(System.getProperty("pkc.proof.waistLong", "12"));
    private static final double LAST = Double.parseDouble(System.getProperty("pkc.proof.waistLast", "20"));
    private static final String PARTS = System.getProperty("pkc.proof.waistParts", "");
    private static final boolean TRIP = Boolean.getBoolean("pkc.proof.waistTrip");
    private static final boolean OLDER = Boolean.getBoolean("pkc.proof.waistOlder");
    private static final double TREE = Double.parseDouble(System.getProperty("pkc.proof.waistTree", "0"));
    private static final int TREE_MOST = Integer.getInteger("pkc.proof.waistTreeMost", 200);
    private static final double[] COARSE = {1.0, 0.25, 0.06};
    private static final int[] FINER = {Integer.getInteger("pkc.proof.waistFiner", 0), Integer.getInteger("pkc.proof.waistFinest", 400)};
    private static final double SHRUNK = Double.parseDouble(System.getProperty("pkc.proof.waistShrunk", "99"));
    private static final int SILENT = Integer.getInteger("pkc.proof.waistSilent", 3);
    private static final int TICKS = Integer.getInteger("pkc.proof.waistTicks", 1);
    private static final int WIDEST = Integer.getInteger("pkc.proof.waistWidest", 60);
    private static final double NEAR = Double.parseDouble(System.getProperty("pkc.proof.waistNear", "0.01"));
    private static final int SETS = Integer.getInteger("pkc.proof.waistSets", 1);
    private static final int MORE_SETS = Integer.getInteger("pkc.proof.waistMoreSets", 1);
    private static final int FEW = Integer.getInteger("pkc.proof.waistFew", 150);
    private static final int ROUNDS = Integer.getInteger("pkc.proof.waistRounds", 4);
    private static final double WORTH = 0.9;
    private static final double ACTIVE = Double.parseDouble(System.getProperty("pkc.proof.waistActive", "1"));
    private static final int LOOKS = Integer.getInteger("pkc.proof.waistLooks", 0);
    private static final int LEVELS = Integer.getInteger("pkc.proof.waistLevels", 3);
    private static final int LEAN = Integer.getInteger("pkc.proof.waistLean", 0);
    private static final String ONLY = System.getProperty("pkc.proof.waistOnly") == null ? null : " " + System.getProperty("pkc.proof.waistOnly");
    private static final int LOUD = Integer.getInteger("pkc.proof.waistLoud", 1000);

    private static final boolean HANDS = !"false".equals(System.getProperty("pkc.proof.waistHands"));
    private static final int LINES = Integer.getInteger("pkc.proof.waistLines", 0);
    private static final int SHOW = Integer.getInteger("pkc.proof.waistShow", 0);

    private final ExactCase problem;
    private final List<ExactLookAhead> ahead;
    private final BooleanSupplier stopped;
    private final long deadline;
    private final ArrayDeque<ExactRivalParts.Part> open = new ArrayDeque<ExactRivalParts.Part>();
    private int busy;
    private volatile boolean shown;
    private final List<ExactRivalParts.Part> hard = new ArrayList<ExactRivalParts.Part>();
    private int before;
    private int runs;
    private volatile String question;
    private final List<String> history = new ArrayList<String>();
    private double[] won;
    private double[] asked;
    private volatile boolean over;
    private volatile boolean partly;
    private Throwable fault;
    ExactLearn learned;
    ExactGate gate;
    Consumer<String> say;
    List<ExactLand.Move> found;
    Predicate<List<List<ProofSearch.Entry>>> truth;
    String wrong;
    boolean rounded = ExactRun.ROUNDED;
    int parts;
    double closed;
    int bySets;
    int byTree;
    int byFirst;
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
        won = new double[problem.horizon + 3];
        asked = new double[problem.horizon + 3];
        File file = truth != null ? null : file(problem);
        if (file != null && file.exists()) resume(file);
        else {
            ExactRivalParts.Part whole = new ExactRivalParts.Part(alive(layers), 0L, 0, "", 1.0);
            whole.learned = HANDS ? learned : null;
            divide(whole);
        }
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
        if (say != null) say.accept(String.format(Locale.ROOT, "WAIST closed %.5f parts %d refused by sets %d by the walk %d (tree %d) split %d stuck %d deepest %d left %d first %d", closed, parts, bySets, byWalk, byTree, split, stuck, deepest, open.size(), byFirst));
        if (file != null && found == null && (!open.isEmpty() || !hard.isEmpty())) store(file);
        if (truth != null && !over && stuck == 0) wrong = "WAIST REFUSED A REAL PATH, by sets " + bySets + " by the walk " + byWalk;
        if (found != null) return ExactRun.Decide.FOUND;
        return over || partly || stuck > 0 ? ExactRun.Decide.UNKNOWN : ExactRun.Decide.REFUSED;
    }

    private void meet() {
        List<List<ProofSearch.Entry>> all = new ArrayList<List<ProofSearch.Entry>>();
        for (ExactRivalParts.Part part : open) all.addAll(part.kept);
        problem.modes.width = 1;
        problem.modes.meet(all);
        if (say != null) say.accept("WAIST BUTTONS MATTER AT" + problem.modes.times());
    }

    private String question() {
        if (question == null) question = ExactRivalParts.question(problem);
        return question;
    }

    private static File file(ExactCase problem) {
        return FIRST <= 0.0 || PARTS.isEmpty() || ONLY != null ? null : new File(problem.modes == null ? PARTS : PARTS + ".presses");
    }

    static boolean stored(ExactCase problem) {
        File file = file(problem);
        return file != null && file.exists();
    }

    private void resume(File file) {
        try {
            ExactRivalParts had = ExactRivalParts.load(file, question(), shape(), problem.modes);
            closed = had.closed;
            before = had.refused;
            runs = had.runs;
            rounded |= had.rounded;
            history.addAll(had.history);
            String now = ExactRivalParts.program();
            for (String line : history) {
                if (!OLDER && !line.equals(now)) throw new IllegalStateException("the parts in " + file + " were refused by another program or other settings: " + line);
            }
            for (int i = had.open.size() - 1; i >= 0; i--) {
                had.open.get(i).learned = HANDS ? learned : null;
                open.push(had.open.get(i));
            }
            if (say != null) say.accept(String.format(Locale.ROOT, "WAIST GOES ON from %s, run %d, %d parts refused before, %d open, closed %.5f", file, runs + 1, before, open.size(), closed));
            if (say != null) for (String line : new LinkedHashSet<String>(history)) say.accept("WAIST PROGRAM of the runs before " + line);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private void store(File file) {
        List<ExactRivalParts.Part> left = new ArrayList<ExactRivalParts.Part>(open);
        left.addAll(hard);
        history.add(ExactRivalParts.program());
        try {
            ExactRivalParts out = ExactRivalParts.of(left, closed, before + bySets + byWalk, runs + 1, rounded, history);
            out.modes = problem.modes;
            out.save(file, question(), shape());
            if (say != null) say.accept(String.format(Locale.ROOT, "WAIST STORED %d open parts in %s after run %d", left.size(), file, runs + 1));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ExactSetShape shape() {
        return ExactRun.passes().get(1).shape;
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
                settled = look(TRIP ? ExactRivalParts.again(part, question(), shape()) : part);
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
        return problem.modes == null || !APART ? problem : problem.with(problem.modes.near(kept));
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
            if (THIN <= 0.0 || size > THIN_MOST || thins >= THINS || late()) break;
            if (thins++ == 0 && QUICK > 0.0) {
                ExactLandDecide quick = new ExactLandDecide(problem, this::late, Math.max(1L, deadline - System.nanoTime()));
                quick.threads = 1;
                quick.last = learned;
                int answer = quick.decide(trail, kept, (long) (QUICK * 1.0e9));
                learned = quick.last;
                if (answer == ExactRun.Decide.FOUND && truth == null) {
                    keep(quick.found);
                    return true;
                }
                if (answer == ExactRun.Decide.REFUSED) {
                    synchronized (this) {
                        byFirst++;
                    }
                    done(part, false, size, begin);
                    return true;
                }
            }
            ExactRivalDecide tree = new ExactRivalDecide(problem, this::late, (long) (THIN * 1.0e9));
            tree.shaves = true;
            if (say != null && (part.depth >= LOUD || ONLY != null && narrow(kept, part.used).isEmpty())) tree.say = say;
            if (tree.thin(trail, kept, (long) (THIN * 1.0e9)) == ExactRun.Decide.REFUSED) {
                synchronized (this) {
                    byTree++;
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
            tell(part, "shown", size, begin);
            chain(kept);
        }
        List<ExactLand.Move> way = null;
        ExactLandDecide walk = new ExactLandDecide(problem, this::late, Math.max(1L, deadline - System.nanoTime()));
        walk.threads = 1;
        walk.last = learned;
        long used = finest < part.coarse ? 0L : part.used;
        boolean last = narrow(kept, used).isEmpty();
        if (say != null && (part.depth >= LOUD || ONLY != null && last)) walk.say = say;
        if (!last && size > SHRUNK * part.asked && part.silent < SILENT) {
            synchronized (this) {
                parts++;
                split++;
            }
            tell(part, "split unasked", size, begin);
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
        if (answer == ExactRun.Decide.UNKNOWN && size <= TREE_MOST && TREE > 0.0 && !late()) {
            ExactRivalDecide tree = new ExactRivalDecide(problem, this::late, (long) (TREE * 1.0e9));
            if (say != null && part.depth >= LOUD) tree.say = say;
            answer = tree.decide(trail, kept, (long) (TREE * 1.0e9));
            if (answer == ExactRun.Decide.REFUSED) synchronized (this) {
                byTree++;
            }
            way = tree.found;
            kept = alive(kept);
        }
        if (answer == ExactRun.Decide.FOUND && truth == null) {
            keep(way == null ? walk.found : way);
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
            again.learned = HANDS ? walk.last : null;
            tell(part, "put back", size, begin);
            synchronized (this) {
                open.addLast(again);
                notifyAll();
            }
            return true;
        }
        if (last) {
            synchronized (this) {
                parts++;
                stuck++;
                hard.add(new ExactRivalParts.Part(kept, part.used, part.depth, part.name, part.share));
            }
            tell(part, "stuck", size, begin);
            chain(kept);
            return true;
        }
        synchronized (this) {
            parts++;
            split++;
        }
        tell(part, "split", size, begin);
        if (LINES > part.depth && say != null) line(part, kept);
        ExactRivalParts.Part next = new ExactRivalParts.Part(kept, used, part.depth, part.name, part.share);
        next.asked = size;
        next.same = same;
        next.coarse = Math.min(part.coarse, finest);
        next.level = part.level;
        next.learned = HANDS ? walk.last : null;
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
        parts++;
        if (sets) bySets++;
        else byWalk++;
        deepest = Math.max(deepest, part.depth);
        closed += part.share;
        tell(part, sets ? "refused by sets" : "refused by the walk", size, begin);
    }

    private void tell(ExactRivalParts.Part part, String what, int size, long begin) {
        if (say != null) say.accept(String.format(Locale.ROOT, "PART %.5f closed%s from %d places, %d left, %s, seconds %.2f", closed, part.name, size(part.kept), size, what, (System.nanoTime() - begin) / 1e9));
    }

    private void chain(List<List<ProofSearch.Entry>> kept) {
        if (say == null) return;
        for (int t = 0; t < kept.size(); t++) {
            for (ProofSearch.Entry e : kept.get(t)) {
                ProofSet set = e.node.set;
                say.accept(String.format(Locale.ROOT, "STUCK %d y %.4f vy %.4f ground %b kind %d x %.6f..%.6f z %.6f..%.6f vx %.5f..%.5f vz %.5f..%.5f", t, e.node.y, e.node.vy, e.node.ground, e.node.gait, -set.support(-1, 0, 0), set.support(1, 0, 0), -set.support(0, -1, 0), set.support(0, 1, 0), -set.supportSpeed(-1, 0), set.supportSpeed(1, 0), -set.supportSpeed(0, -1), set.supportSpeed(0, 1)));
            }
        }
    }

    private void line(ExactRivalParts.Part part, List<List<ProofSearch.Entry>> kept) {
        Ways ways = new Ways(kept);
        ProofSearch.Entry at = kept.get(kept.size() - 1).get(0);
        ArrayDeque<ProofSearch.Entry> line = new ArrayDeque<ProofSearch.Entry>();
        while (at != null) {
            line.push(at);
            int[] from = ways.in[ways.ids.get(at)];
            at = from.length == 0 ? null : ways.all.get(from[from.length / 2]);
        }
        int t = 0;
        for (ProofSearch.Entry e : line) {
            ProofSet set = e.node.set;
            say.accept(String.format(Locale.ROOT, "LINE%s %d of %d y %.5f..%.5f vy %.4f..%.4f ground %b kind %d x %.3f..%.3f z %.3f..%.3f vx %.3f..%.3f vz %.3f..%.3f", part.name, t, kept.get(t).size(), e.low, e.high, e.shape == null ? e.node.vy : e.shape.slowest(), e.shape == null ? e.node.vy : e.shape.fastest(), e.node.ground, e.node.gait, -set.support(-1, 0, 0), set.support(1, 0, 0), -set.support(0, -1, 0), set.support(0, 1, 0), -set.supportSpeed(-1, 0), set.supportSpeed(1, 0), -set.supportSpeed(0, -1), set.supportSpeed(0, 1)));
            t++;
        }
    }

    private static double coarse(int size) {
        return size > FINER[0] ? COARSE[0] : size > FINER[1] ? COARSE[1] : COARSE[2];
    }

    private int[] lean(ProofTrail trail) {
        int[] out = new int[problem.horizon + 2];
        for (int t = 0; t < out.length; t++) {
            int places = t < trail.kept.size() ? trail.kept.get(t) : 0;
            out[t] = Math.max(SETS, places == 0 ? SETS : Math.min(64, LEAN / places));
        }
        return out;
    }

    private ProofSearch.Result pass(ExactCase problem, ProofTrail trail, double coarse, int sets, int fine) throws Exception {
        ProofSearch search = new ProofSearch(problem::rules, problem.reach, problem.goal, problem.horizon, 1, fine == 0 ? sets : FINE_SETS, NEAR / Math.pow(4.0, fine), true, deadline - System.nanoTime(), null);
        search.map = problem.map;
        search.gate = ExactGate.pinned(gate);
        search.liquids = problem.liquids;
        search.ahead = ahead.toArray(new ExactLookAhead[0]);
        search.trail = trail;
        search.setsAt = LEAN <= 0 ? null : lean(trail);
        search.stop = this::late;
        search.tiles = problem.rules().tiles;
        search.wide = ProofReach.WIDEST * coarse / Math.pow(4.0, fine);
        search.frame = problem.region;
        search.through = true;
        ExactSetShape shape = fine == 0 ? ExactRun.passes().get(1).shape : ExactSetShape.of(32, 12, 12);
        search.branches = fine > 0;
        ProofSearch.Result r = search.run(problem.first(problem.rules(), false, false, shape));
        if (!r.stopped && !search.unsupported && !search.leftRegion) return r;
        if (say != null) say.accept("WAIST pass gives no answer, stopped " + r.stopped + " late " + late() + " unsupported " + search.unsupported + " left the region " + search.leftRegion);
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
        if (ONLY != null) {
            over |= made.removeIf(p -> !(ONLY + " ").startsWith(p.name + " ") && !(p.name + " ").startsWith(ONLY + " ")) && made.isEmpty();
            partly = true;
        }
        if (truth != null) {
            made.removeIf(p -> !truth.test(p.kept));
        }
        synchronized (this) {
            for (ExactRivalParts.Part p : made) open.push(p);
            notifyAll();
        }
    }
}
