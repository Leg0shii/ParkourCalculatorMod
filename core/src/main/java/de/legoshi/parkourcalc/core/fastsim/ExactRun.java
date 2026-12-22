package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

final class ExactRun {

    static final class Pass {
        final boolean box;
        final boolean paired;
        final int sets;
        final double near;
        final double coarse;
        final double tile;

        Pass(boolean box, boolean paired, int sets, double near, double coarse, double tile) {
            this.box = box;
            this.paired = paired;
            this.sets = sets;
            this.near = near;
            this.coarse = coarse;
            this.tile = tile;
        }
    }

    final ExactCase problem;
    final List<ExactLookAhead> ahead = new ArrayList<ExactLookAhead>();
    ExactRefine refine;
    List<Pass> passes = passes();
    int threads = Integer.getInteger("pkc.proof.threads", 2);
    int rounds = Integer.getInteger("pkc.proof.rounds", 64);
    boolean prune = !"false".equals(System.getProperty("pkc.proof.prune"));
    ProofSearch.Watch watch;
    Consumer<String> say;
    BooleanSupplier stopped;
    ProofSearch.Result last;
    ProofTrail trail;
    Pass cell = SPLIT == null ? null : passes(SPLIT, System.getProperty("pkc.proof.split.near", "0.01"), "1", System.getProperty("pkc.proof.split.tiles", "2")).get(0);
    static final boolean BACK = !"false".equals(System.getProperty("pkc.proof.back"));
    static final boolean FIELD = !"false".equals(System.getProperty("pkc.proof.field"));
    private static final String SPLIT = System.getProperty("pkc.proof.split");

    ExactRun(ExactCase problem) {
        this.problem = problem;
    }

    static List<Pass> passes() {
        return passes(System.getProperty("pkc.proof.sets", "b1,1,1,1,4,4,p4"), System.getProperty("pkc.proof.near", "0.02,0.02,0.02,0.01,0.01,0.004,0.004"),
                System.getProperty("pkc.proof.coarse", "4,1"), System.getProperty("pkc.proof.tiles", "2,2,2,2,1"));
    }

    private static List<Pass> passes(String set, String near, String coarse, String tile) {
        String[] sets = set.split(",");
        String[] nears = near.split(",");
        String[] wides = coarse.split(",");
        String[] tiles = tile.split(",");
        List<Pass> out = new ArrayList<Pass>();
        for (int i = 0; i < sets.length; i++) {
            boolean box = sets[i].startsWith("b");
            boolean paired = sets[i].startsWith("p");
            out.add(new Pass(box, paired, Integer.parseInt(box || paired ? sets[i].substring(1) : sets[i]), number(nears, i), number(wides, i), number(tiles, i)));
        }
        return out;
    }

    private static double number(String[] list, int i) {
        return Double.parseDouble(list[Math.min(i, list.length - 1)]);
    }

    ExactReport run(long nanos) throws Exception {
        long deadline = System.nanoTime() + nanos;
        ExactReport report = new ExactReport();
        ProofRules rules = problem.rules();
        ProofTiles tiles = rules.tiles;
        if (FIELD && problem.map != null) {
            ExactBackField field = new ExactBackField(problem);
            ahead.add(field);
            report.seconds += field.seconds;
            tell("FIELD pads %d options %d seconds %.2f", field.pads.length, field.options, field.seconds);
        }
        int turns = passes.size() + (refine == null ? 0 : rounds);
        for (int i = 0; i < turns; i++) {
            Pass pass = passes.get(Math.min(i, passes.size() - 1));
            ProofSearch search = new ProofSearch(problem::rules, problem.reach, problem.goal, problem.horizon, threads,
                    pass.sets, pass.near, prune, deadline - System.nanoTime(), watch);
            search.map = problem.map;
            search.liquids = problem.liquids;
            search.ahead = ahead.toArray(new ExactLookAhead[0]);
            search.trail = trail;
            search.stop = stopped;
            search.tiles = pass.tile == ProofTiles.LIMIT ? tiles : new ProofTiles(tiles, pass.tile);
            search.wide = ProofReach.WIDEST * pass.coarse;
            search.through = i + 1 < turns || cell != null;
            ProofSearch.Result r = search.run(problem.first(rules, pass.box, pass.paired));
            last = r;
            report.passes++;
            report.nodes += r.nodes;
            report.made += r.made;
            report.seconds += r.seconds;
            report.stopped = r.stopped;
            report.unsupported |= search.unsupported;
            report.leftRegion |= search.leftRegion;
            tell("PASS %s%d first %d stopped %s nodes %d made %d joins %d pruned %d ahead %d seconds %.2f partitions %d layers %s", pass.box ? "box " : pass.paired ? "paired " : "sets ", pass.sets, r.goalTick, r.stopped,
                    r.nodes, r.made, r.joins, r.pruned, r.ahead, r.seconds, tiles.partitions(), r.perLayer);
            if (r.stopped) break;
            report.open = r.goal == null ? null : ExactChain.of(r.goal);
            if (r.goal == null && !search.unsupported) {
                if (!search.leftRegion) report.refused = problem.horizon;
                break;
            }
            if (i + 1 == turns && cell != null) {
                split(report, r, tiles, deadline);
                break;
            }
            if (!search.through) break;
            if (BACK) {
                ExactBack back = new ExactBack(rules, problem.goal);
                long begin = System.nanoTime();
                boolean any = pulled(back, r.layers, search.unsupported || search.leftRegion);
                double seconds = (System.nanoTime() - begin) / 1e9;
                report.seconds += seconds;
                tell("BACK edges %d open %d seconds %.2f linked %s kept %s", back.edges, back.open, seconds, back.linked, back.kept);
                if (!any) {
                    report.open = null;
                    if (!search.leftRegion && !search.unsupported) report.refused = problem.horizon;
                    break;
                }
            }
            trail = new ProofTrail(r.layers, BACK);
            for (int t = 0; watch != null && t < r.layers.size(); t++) {
                List<ProofSearch.Entry> alive = new ArrayList<ProofSearch.Entry>();
                for (ProofSearch.Entry e : r.layers.get(t)) if (e.alive) alive.add(e);
                watch.layer(t, alive);
            }
            r.layers.clear();
            tell("KEPT %s", trail.kept);
            if (i + 1 >= passes.size() && (report.open == null || refine == null || !refine.refine(report.open, problem.horizon))) break;
        }
        return report;
    }

    static boolean pulled(ExactBack back, List<List<ProofSearch.Entry>> layers, boolean unsupported) {
        boolean any = back.tighten(layers, unsupported);
        for (List<ProofSearch.Entry> layer : layers) for (ProofSearch.Entry e : layer) e.hit &= e.alive;
        return any;
    }

    private void split(ExactReport report, ProofSearch.Result r, ProofTiles tiles, long deadline) throws InterruptedException {
        long begin = System.nanoTime();
        ExactSplit split = new ExactSplit(problem, cell.tile == ProofTiles.LIMIT ? tiles : new ProofTiles(tiles, cell.tile), cell, ahead, stopped, deadline);
        split.unsupported = report.unsupported;
        boolean refused = split.refuse(r.layers, r.goal, threads);
        report.nodes += split.nodes;
        report.made += split.made;
        report.seconds += (System.nanoTime() - begin) / 1e9;
        report.unsupported |= split.unsupported;
        report.leftRegion |= split.leftRegion;
        report.stopped = !refused && split.stuck == null;
        tell("SPLIT refused %s cells %d closed %d left %d deepest %d nodes %d made %d seconds %.2f", refused, split.cells, split.refused, split.left(), split.deepest,
                split.nodes, split.made, (System.nanoTime() - begin) / 1e9);
        if (!refused) return;
        report.open = null;
        if (!report.unsupported && !report.leftRegion) report.refused = problem.horizon;
    }

    private void tell(String format, Object... values) {
        if (say != null) say.accept(String.format(Locale.ROOT, format, values));
    }
}
