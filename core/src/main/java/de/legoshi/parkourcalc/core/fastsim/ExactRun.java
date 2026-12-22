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

    ExactRun(ExactCase problem) {
        this.problem = problem;
    }

    static List<Pass> passes() {
        String[] sets = System.getProperty("pkc.proof.sets", "b1,1,4,p4,p16").split(",");
        String[] nears = System.getProperty("pkc.proof.near", "0.02,0.02,0.01,0.004,0.001").split(",");
        String[] wides = System.getProperty("pkc.proof.coarse", "4,1").split(",");
        String[] tiles = System.getProperty("pkc.proof.tiles", "2,2,2,1,1").split(",");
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
        report.unsupported = !problem.plain();
        ProofRules rules = problem.rules();
        ProofTiles tiles = rules.tiles;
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
            search.through = i + 1 < turns;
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
                if (!search.leftRegion && problem.plain()) report.refused = problem.horizon;
                break;
            }
            if (!search.through) break;
            trail = new ProofTrail(r.layers);
            r.layers.clear();
            tell("KEPT %s", trail.kept);
            if (i + 1 >= passes.size() && (report.open == null || refine == null || !refine.refine(report.open, problem.horizon))) break;
        }
        return report;
    }

    private void tell(String format, Object... values) {
        if (say != null) say.accept(String.format(Locale.ROOT, format, values));
    }
}
