package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class ExactCheckWrite {

    private static final double ROOM = 1.0e-6;
    static final ExactSetShape SHAPE = ExactSetShape.of(16, 2, 3);

    final ExactCase problem;
    String said = "";

    ExactCheckWrite(FastWorld[] times, FastWorld world, FastPlayer start, ProofSearch.Goal goal, int horizon) {
        ProofSearch.Goal wide = new ProofSearch.Goal(goal.minX - ROOM, goal.maxX + ROOM, goal.minZ - ROOM, goal.maxZ + ROOM, goal.y, goal.tolerance + ROOM);
        problem = new ExactCase(times, world, start, wide, horizon, false);
    }

    static double[] directions(ExactSetShape shape) {
        double[] out = new double[4 * shape.angles * (shape.count + 1)];
        int n = 0;
        for (int p = 0; p < shape.angles; p++) {
            for (int k = 0; k <= shape.count; k++) {
                double place = k == shape.count ? 0.0 : 1.0;
                double lead = k == shape.count ? 1.0 : shape.leads[k];
                out[n++] = place * shape.px[p];
                out[n++] = place * shape.pz[p];
                out[n++] = lead * shape.px[p];
                out[n++] = lead * shape.pz[p];
            }
        }
        return out;
    }

    static double[] rows(ProofSet set, ExactSetShape shape) {
        double[] out = new double[shape.angles * (shape.count + 1)];
        boolean box = set instanceof ProofBox;
        int n = 0;
        for (int p = 0; p < shape.angles; p++) {
            for (int k = 0; k <= shape.count; k++) {
                if (box && (p % (shape.angles / 8) != 0 || k < shape.count && shape.leads[k] != 0.0 && shape.leads[k] != 1.0)) out[n++] = ExactCheckRows.NONE;
                else out[n++] = k == shape.count ? set.supportSpeed(shape.px[p], shape.pz[p]) : set.support(shape.px[p], shape.pz[p], shape.leads[k]);
            }
        }
        return out;
    }

    static ExactCheckFile.Node node(ProofSearch.Entry e, ProofRules rules, ExactSetShape shape) {
        ExactCheckFile.Node n = new ExactCheckFile.Node();
        ProofTiles.Tile tile = rules.tile(e.node);
        n.low = e.low;
        n.high = e.high;
        n.vy = e.node.vy;
        n.ground = e.node.ground;
        n.gait = e.node.gait;
        n.alive = e.alive;
        n.tile = new double[] {tile.x0, tile.x1, tile.z0, tile.z1};
        for (int i = 0; i < 4; i++) n.tile[i] = Math.max(-1.0e9, Math.min(1.0e9, n.tile[i]));
        n.rows = rows(e.node.set, shape);
        return n;
    }

    ExactCheckFile write(long nanos, int threads) throws Exception {
        long deadline = System.nanoTime() + nanos;
        ExactCheckFile file = new ExactCheckFile();
        file.horizon = problem.horizon;
        file.directions = directions(SHAPE);
        ProofRules rules = problem.rules();
        List<ExactRun.Pass> plan = new ArrayList<ExactRun.Pass>();
        for (ExactRun.Pass pass : ExactRun.passes()) if (!pass.paired) plan.add(pass);
        ProofTrail trail = null;
        StringBuilder text = new StringBuilder();
        for (ExactRun.Pass pass : plan) {
            final List<List<ProofSearch.Entry>> layers = new ArrayList<List<ProofSearch.Entry>>();
            ProofSearch search = new ProofSearch(problem::rules, problem.reach, problem.goal, problem.horizon, threads, pass.sets, pass.near, true, deadline - System.nanoTime(),
                    new ProofSearch.Watch() {
                        @Override
                        public void layer(int tick, Collection<ProofSearch.Entry> entries) {
                            layers.add(new ArrayList<ProofSearch.Entry>(entries));
                        }
                    });
            search.trail = trail;
            search.tiles = pass.tile == ProofTiles.LIMIT ? rules.tiles : new ProofTiles(rules.tiles, pass.tile);
            search.wide = ProofReach.WIDEST * pass.coarse;
            search.through = true;
            ProofSearch.Result r = search.run(problem.first(rules, pass.box, false, SHAPE));
            text.append(String.format(Locale.ROOT, " %s%d:%d nodes%s", pass.box ? "b" : "", pass.sets, r.nodes, r.goal == null ? "" : " open"));
            said = text.toString();
            if (r.stopped || search.unsupported || search.leftRegion) {
                said += r.stopped ? " stopped" : " unsupported";
                return null;
            }
            trail = new ProofTrail(layers);
            Map<ProofSearch.Entry, ExactCheckFile.Node> made = new IdentityHashMap<ProofSearch.Entry, ExactCheckFile.Node>();
            List<List<ExactCheckFile.Node>> out = new ArrayList<List<ExactCheckFile.Node>>();
            for (List<ProofSearch.Entry> layer : layers) {
                List<ExactCheckFile.Node> nodes = new ArrayList<ExactCheckFile.Node>();
                for (ProofSearch.Entry e : layer) nodes.add(node(e, rules, SHAPE));
                out.add(nodes);
            }
            file.passes.add(out);
            if (r.goal == null) return file;
        }
        said += " still open";
        return null;
    }
}
