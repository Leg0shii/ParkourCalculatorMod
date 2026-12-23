package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;

final class ExactSplit {

    private static final int PARTS = Integer.getInteger("pkc.proof.split.parts", 8);
    private static final double SMALLEST = 1.0e-5;
    private static final double SPREAD = Double.parseDouble(System.getProperty("pkc.proof.split.spread", "0.25"));

    private static final class Cell {
        final double[][] cuts;
        final ProofTrail trail;
        final int depth;

        Cell(double[][] cuts, ProofTrail trail, int depth) {
            this.cuts = cuts;
            this.trail = trail;
            this.depth = depth;
        }
    }

    private static final class Choice {
        double score = Double.POSITIVE_INFINITY;
        int tick;
        int axis;
        double at;
    }

    private final ExactCase problem;
    private final ProofTiles tiles;
    private final ExactRun.Pass pass;
    private final List<ExactLookAhead> ahead;
    private final BooleanSupplier stopped;
    private final long deadline;
    private final ArrayDeque<Cell> open = new ArrayDeque<Cell>();
    private int busy;
    private boolean over;
    boolean unsupported;
    boolean leftRegion;
    int cells;
    int refused;
    int deepest;
    long nodes;
    long made;
    ProofSearch.Entry stuck;
    Throwable fault;

    ExactSplit(ExactCase problem, ProofTiles tiles, ExactRun.Pass pass, List<ExactLookAhead> ahead, BooleanSupplier stopped, long deadline) {
        this.problem = problem;
        this.tiles = tiles;
        this.pass = pass;
        this.ahead = ahead;
        this.stopped = stopped;
        this.deadline = deadline;
    }

    boolean refuse(List<List<ProofSearch.Entry>> layers, ProofSearch.Entry goal, int threads) throws InterruptedException {
        if (!settle(layers, problem.rules(), unsupported)) return true;
        divide(layers, new double[problem.horizon + 1][], 0, goal);
        List<Thread> crew = new ArrayList<Thread>();
        for (int i = 0; i < threads; i++) {
            Thread worker = new Thread(this::work, "pkc-route-exact-split-" + i);
            worker.setDaemon(true);
            worker.setPriority(Thread.MIN_PRIORITY);
            crew.add(worker);
            worker.start();
        }
        for (Thread worker : crew) worker.join();
        if (fault != null) throw new IllegalStateException(fault);
        return !over && stuck == null;
    }

    private boolean settle(List<List<ProofSearch.Entry>> layers, ProofRules rules, boolean unsupported) {
        if (ExactRun.BACK) return ExactRun.pulled(new ExactBack(rules, problem.goal), layers, unsupported);
        ProofTrail.revive(layers);
        return true;
    }

    int left() {
        return open.size();
    }

    private void work() {
        ProofRules rules = problem.rules();
        rules.unsupported = false;
        while (true) {
            Cell cell;
            synchronized (this) {
                while (open.isEmpty() && busy > 0 && !over) {
                    try {
                        wait(50);
                    } catch (InterruptedException e) {
                        over = true;
                    }
                }
                if (System.nanoTime() > deadline || stopped != null && stopped.getAsBoolean()) over = !open.isEmpty() || busy > 0 || over;
                if (over || open.isEmpty()) {
                    notifyAll();
                    return;
                }
                cell = open.pop();
                busy++;
            }
            try {
                look(cell, rules);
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

    private void look(Cell cell, ProofRules rules) throws Exception {
        ProofSearch search = new ProofSearch(() -> rules, problem.reach, problem.goal, problem.horizon, 1, pass.sets, pass.near, true,
                deadline - System.nanoTime(), null);
        search.map = problem.map;
        search.liquids = problem.liquids;
        search.ahead = ahead.toArray(new ExactLookAhead[0]);
        search.trail = cell.trail;
        search.cuts = cell.cuts;
        search.stop = stopped;
        search.tiles = tiles;
        search.wide = ProofReach.WIDEST * pass.coarse;
        search.through = true;
        search.branches = true;
        ProofSearch.Result r = search.run(problem.first(rules, pass.box, pass.paired, pass.shape));
        synchronized (this) {
            cells++;
            nodes += r.nodes;
            made += r.made;
            unsupported |= search.unsupported;
            leftRegion |= search.leftRegion;
            deepest = Math.max(deepest, cell.depth);
            if (r.stopped) {
                over = true;
                return;
            }
            if (r.goal == null && !search.unsupported) {
                refused++;
                return;
            }
        }
        if (!settle(r.layers, rules, search.unsupported || search.leftRegion)) {
            synchronized (this) {
                refused++;
            }
            return;
        }
        divide(r.layers, cell.cuts, cell.depth, r.goal);
    }

    private void divide(List<List<ProofSearch.Entry>> layers, double[][] cuts, int depth, ProofSearch.Entry goal) {
        Choice choice = choose(layers);
        if (choice.score == Double.POSITIVE_INFINITY) {
            synchronized (this) {
                stuck = goal;
                over = true;
            }
            return;
        }
        List<Cell> made = new ArrayList<Cell>(2);
        for (int side = 0; side < 2; side++) {
            double[][] own = cuts.clone();
            double[] cut = own[choice.tick] == null ? new double[] {Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY}
                    : own[choice.tick].clone();
            cut[2 * choice.axis + 1 - side] = choice.at;
            own[choice.tick] = cut;
            made.add(new Cell(own, trail(layers, choice, side), depth + 1));
        }
        synchronized (this) {
            for (Cell cell : made) open.push(cell);
            notifyAll();
        }
    }

    private static double low(ProofSearch.Entry e, int axis) {
        return -e.node.set.support(axis == 0 ? -1 : 0, axis == 0 ? 0 : -1, 0.0);
    }

    private static double high(ProofSearch.Entry e, int axis) {
        return e.node.set.support(axis == 0 ? 1 : 0, axis == 0 ? 0 : 1, 0.0);
    }

    private static ProofTrail trail(List<List<ProofSearch.Entry>> layers, Choice choice, int side) {
        List<List<ProofSearch.Entry>> kept = new ArrayList<List<ProofSearch.Entry>>();
        boolean[] before = null;
        for (int t = 0; t < layers.size(); t++) {
            List<ProofSearch.Entry> layer = layers.get(t);
            boolean[] in = new boolean[layer.size()];
            List<ProofSearch.Entry> own = new ArrayList<ProofSearch.Entry>();
            for (int i = 0; i < in.length; i++) {
                ProofSearch.Entry e = layer.get(i);
                if (!e.alive) continue;
                in[i] = t == choice.tick ? side == 0 ? low(e, choice.axis) <= choice.at : high(e, choice.axis) >= choice.at : t < choice.tick;
                if (t > choice.tick) for (ProofSearch.Entry s : e.sources) in[i] |= before[s.id];
                if (in[i]) own.add(e);
            }
            before = in;
            kept.add(own);
        }
        boolean[] after = null;
        for (int t = Math.min(choice.tick, layers.size() - 1); t >= 0; t--) {
            boolean[] in = new boolean[layers.get(t).size()];
            List<ProofSearch.Entry> own = new ArrayList<ProofSearch.Entry>();
            for (ProofSearch.Entry e : kept.get(t)) {
                if (t == choice.tick || e.hit || after != null && after[e.id]) {
                    own.add(e);
                    in[e.id] = true;
                }
            }
            if (t > 0) {
                after = new boolean[layers.get(t - 1).size()];
                for (ProofSearch.Entry e : own) for (ProofSearch.Entry s : e.sources) after[s.id] = true;
            }
            kept.set(t, own);
        }
        ProofTrail out = new ProofTrail(kept, true);
        out.rounded = true;
        return out;
    }

    private static Choice choose(List<List<ProofSearch.Entry>> layers) {
        int ticks = layers.size();
        int[][][] from = new int[ticks][][];
        double[][][] spans = new double[ticks][2][];
        int total = 0;
        double widest = 0.0;
        for (int t = 0; t < ticks; t++) {
            List<ProofSearch.Entry> layer = layers.get(t);
            for (int i = 0; i < layer.size(); i++) layer.get(i).id = i;
            from[t] = new int[layer.size()][];
            for (int axis = 0; axis < 2; axis++) spans[t][axis] = new double[2 * layer.size()];
            for (int i = 0; i < layer.size(); i++) {
                ProofSearch.Entry e = layer.get(i);
                if (!e.alive) continue;
                total++;
                int n = 0;
                int[] own = new int[e.sources == null ? 0 : e.sources.size()];
                for (int k = 0; k < own.length; k++) if (e.sources.get(k).alive) own[n++] = e.sources.get(k).id;
                from[t][i] = Arrays.copyOf(own, n);
                for (int axis = 0; axis < 2; axis++) {
                    spans[t][axis][2 * i] = low(e, axis);
                    spans[t][axis][2 * i + 1] = high(e, axis);
                }
            }
            for (int axis = 0; axis < 2; axis++) widest = Math.max(widest, wide(from[t], spans[t][axis])[1] - wide(from[t], spans[t][axis])[0]);
        }
        Choice best = new Choice();
        for (int t = 1; t < ticks; t++) {
            for (int axis = 0; axis < 2; axis++) {
                double[] all = wide(from[t], spans[t][axis]);
                if (all[1] - all[0] < SMALLEST) continue;
                for (int part = 1; part < PARTS; part++) {
                    double at = all[0] + (all[1] - all[0]) * part / PARTS;
                    double way = cone(from, spans[t][axis], t, at, true) + cone(from, spans[t][axis], t, at, false);
                    double share = (double) part / PARTS;
                    double score = way / (2.0 * total) - SPREAD * 4.0 * share * (1.0 - share) * (all[1] - all[0]) / widest;
                    if (score >= best.score) continue;
                    best.score = score;
                    best.tick = t;
                    best.axis = axis;
                    best.at = at;
                }
            }
        }
        return best;
    }

    private static double[] wide(int[][] alive, double[] spans) {
        double low = Double.POSITIVE_INFINITY;
        double high = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < alive.length; i++) {
            if (alive[i] == null) continue;
            low = Math.min(low, spans[2 * i]);
            high = Math.max(high, spans[2 * i + 1]);
        }
        return new double[] {low, high};
    }

    private static int cone(int[][][] from, double[] spans, int tick, double at, boolean lower) {
        int count = 0;
        boolean[] seed = new boolean[from[tick].length];
        for (int i = 0; i < seed.length; i++) {
            if (from[tick][i] == null) continue;
            seed[i] = lower ? spans[2 * i] <= at : spans[2 * i + 1] >= at;
            if (seed[i]) count++;
        }
        boolean[] in = seed;
        for (int t = tick + 1; t < from.length; t++) {
            boolean[] next = new boolean[from[t].length];
            for (int i = 0; i < next.length; i++) {
                if (from[t][i] == null) continue;
                for (int s : from[t][i]) next[i] |= in[s];
                if (next[i]) count++;
            }
            in = next;
        }
        in = seed;
        for (int t = tick; t > 0; t--) {
            boolean[] back = new boolean[from[t - 1].length];
            for (int i = 0; i < in.length; i++) if (in[i]) for (int s : from[t][i]) back[s] = true;
            for (boolean b : back) if (b) count++;
            in = back;
        }
        return count;
    }
}
