package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

final class ExactRivalDecide implements ExactRun.Decide {

    private static final double HOPELESS = -1.0e-3;
    private static final double LEAST = -1.0e-4;
    private static final double LEVEL = 1.0e-6;
    private static final double OFF = 0.02;
    private static final double SAME = 1.0e-3;
    private static final double WON = 0.03;
    private static final int DULL = 8;

    final List<ExactLand.Move> found = new ArrayList<ExactLand.Move>();
    Consumer<String> say;
    int threads = Integer.getInteger("pkc.rival.threads", 1);
    int failed;
    int faults;
    double[][] truth;
    ExactRivalField rest;
    List<ExactRivalPlace> places;
    boolean probing;
    private boolean thinned;
    private int dull;

    private final ExactCase problem;
    private final BooleanSupplier stop;
    private final long most;

    ExactRivalDecide(ExactCase problem, BooleanSupplier stop, long nanos) {
        this.problem = problem;
        this.stop = stop;
        most = nanos;
    }

    @Override
    public int decide(ProofTrail trail, List<List<ProofSearch.Entry>> open, long nanos) throws Exception {
        thinned = false;
        long begin = System.nanoTime();
        ExactRival rival = new ExactRival(problem);
        ExactRivalField field = rival.graph(open);
        if (rival.unsure && probing) return UNKNOWN;
        int asked = field.openEdges();
        long left = Math.min(nanos, most) - (System.nanoTime() - begin);
        if (probing && dull > 0 && asked > dull / 2) left /= DULL;
        ExactRivalTree tree = new ExactRivalTree(rival.places, left / 1.0e9);
        tree.say = say;
        tree.stop = stop;
        tree.lander = this::land;
        tree.probing = probing;
        tell("RIVAL graph places %d ways %d open %d %d unsure %s crept %d seconds %.2f", field.nodes, field.edges, field.openNodes(), field.openEdges(), rival.unsure, rival.crept, (System.nanoTime() - begin) / 1.0e9);
        tree.truth = truth;
        if (truth != null) tell("TRUTH in the graph %s after tick %d", tree.holds(field), tree.deepest);
        tree.run(field, threads);
        failed = tree.failed;
        faults += tree.faults;
        tell("%s", tree.state());
        rest = tree.thin;
        if (probing && tree.thin != null) dull = tree.thin.openEdges() > (1 - WON) * asked ? asked : 0;
        places = rival.places;
        if (!found.isEmpty()) return FOUND;
        if (!rival.unsure && tree.thin != null) {
            int gone = 0;
            for (int n = 0; n < tree.thin.nodes; n++) {
                int at = tree.thin.origin[n];
                if (tree.thin.nodeOpen[n] || at >= rival.entries.size()) continue;
                rival.entries.get(at).alive = false;
                gone++;
            }
            int cut = !probing ? 0 : ExactTrim.trim(tree.thin, rival.entries, problem.start.posX, problem.start.posZ);
            thinned = gone > 0 || cut > 0;
            tell("RIVAL thinned %d of %d places, %d made smaller", gone, rival.entries.size(), cut);
        }
        return tree.refused() && !rival.unsure && !stop.getAsBoolean() ? REFUSED : UNKNOWN;
    }

    @Override
    public int thin(ProofTrail trail, List<List<ProofSearch.Entry>> open, long nanos) throws Exception {
        boolean own = probing;
        probing = true;
        try {
            return decide(trail, open, nanos);
        } finally {
            probing = own;
        }
    }

    private void tell(String format, Object... values) {
        if (say != null) say.accept(String.format(Locale.ROOT, format, values));
    }

    @Override
    public boolean thinned() {
        return thinned;
    }

    boolean land(List<double[]> states, List<ExactRivalPlace> places) {
        ProofRules rules = problem.rules();
        rules.horizon = problem.horizon;
        rules.liquids = problem.liquids;
        ExactLandWay way = way(rules, states, places);
        if (way == null) return false;
        ExactLand land = new ExactLand(rules, problem.start, problem.goal, way);
        land.stop = stop;
        double room = land.settled(problem.start, 0);
        List<ExactLand.Move> out = room < HOPELESS || stop.getAsBoolean() ? null : land.land(LEAST);
        tell("RIVAL way of %d ticks room %.7f choices %d landed %s reached %d last room %.7f", way.ticks(), room, land.choices, out != null, land.reached, land.bestRoom);
        synchronized (found) {
            if (out != null && found.isEmpty()) found.addAll(out);
        }
        return out != null;
    }

    private static double off(double at, double low, double high) {
        return Math.max(0.0, Math.max(low - at, at - high));
    }

    private static double off(ExactLandStep step, double[] p, double[] q) {
        double wrong = 0.0;
        for (int a = 0; a < 2; a++) {
            wrong += off(p[a], step.place[2 * a], step.place[2 * a + 1]);
            if (q == null) continue;
            if (step.free(a)) {
                wrong += off(q[a], Math.max(step.next[2 * a], step.after[2 * a]), Math.min(step.next[2 * a + 1], step.after[2 * a + 1]));
                if (step.keep[a] == 0) wrong += Math.abs(q[2 + a]);
            } else wrong += Math.abs(step.stop[a] - q[a]) + Math.abs(q[2 + a]);
        }
        return wrong;
    }

    private static double ends(ExactLandStep step, double[] p) {
        double[] far = new double[2];
        for (int a = 0; a < 2; a++) {
            double low = step.next[2 * a];
            double high = step.next[2 * a + 1];
            if (step.free(a)) {
                low = Math.max(low, step.after[2 * a]);
                high = Math.min(high, step.after[2 * a + 1]);
            }
            far[a] = off(p[a] + p[2 + a], low, high);
        }
        return Math.max(0.0, Math.hypot(far[0], far[1]) - step.push);
    }

    private ExactLandWay way(ProofRules rules, List<double[]> states, List<ExactRivalPlace> places) {
        ExactLandWay way = new ExactLandWay();
        FastPlayer start = problem.start;
        double[][] at = new double[states.size()][];
        for (int t = 0; t < at.length; t++) {
            at[t] = states.get(t).clone();
            at[t][0] += start.posX;
            at[t][1] += start.posZ;
        }
        ProofNode now = new ProofNode(0, start.posY, start.motionY, start.onGround, rules.cellX(start), rules.cellZ(start), ProofNode.gait(start),
                ProofSet.point(start.posX, start.posZ, start.motionX, start.motionZ), null);
        way.nodes.add(now);
        if (rules.modes != null) way.modes = new int[at.length];
        for (int t = 0; t < at.length; t++) {
            double[] p = at[t];
            double[] q = t + 1 < at.length ? at[t + 1] : null;
            ExactRivalPlace place = q == null ? null : places.get(t + 1);
            ProofNode[] best = new ProofNode[1];
            ExactLandStep[] made = new ExactLandStep[1];
            double[] score = {Double.POSITIVE_INFINITY};
            int[] seen = new int[1];
            ProofNode from = ExactLandWay.wrapped(now);
            int[] used = new int[1];
            for (int mode : rules.modesOf(now)) {
                rules.mode = mode;
                rules.step(from, next -> {
                    if (next.set == null || next.set.empty()) return;
                    ProofNode bare = ExactLandWay.unwrapped(next);
                    if (q == null) {
                        if (!problem.goal.possible(bare, next.y, next.y)) return;
                    } else if (Math.abs(next.y - q[4]) > LEVEL || next.vy != place.vy || next.ground != place.ground || ExactRivalPlace.flags(next) != place.flags || !place.meets(rules.tile(next))) return;
                    seen[0]++;
                    ExactLandStep step = ExactLandSet.step(next.set);
                    if (step == null || step.unknown) step = ExactLandWay.step(rules, from, bare);
                    double wrong = off(step, p, q) - 1.0e-7 * step.push;
                    if (q == null) wrong += ends(step, p);
                    if (q != null && !next.set.contains(q[0], q[1], q[2], q[3], SAME)) wrong += SAME;
                    if (wrong >= score[0]) return;
                    score[0] = wrong;
                    best[0] = bare;
                    made[0] = step;
                    used[0] = mode;
                });
            }
            if (best[0] == null || score[0] > OFF) {
                tell("RIVAL way lost at tick %d of %d, places %d, off %.6f, wanted %s", t, at.length, seen[0], score[0], place);
                if (made[0] != null && q != null && Boolean.getBoolean("pkc.rival.show")) tell("LOST at %.5f %.5f v %.5f %.5f to %.5f %.5f v %.5f %.5f from tile %s push %.5f free %s %s stop %s keep %.4f next %s after %s place %s", p[0], p[1], p[2], p[3], q[0], q[1], q[2], q[3], rules.tile(now), made[0].push, made[0].free(0), made[0].free(1), java.util.Arrays.toString(made[0].stop), made[0].keep[0], java.util.Arrays.toString(made[0].next), java.util.Arrays.toString(made[0].after), java.util.Arrays.toString(made[0].place));
                return null;
            }
            if (Boolean.getBoolean("pkc.rival.show")) tell("STEP %d seen %d off %.7f g %s y %.4f vy %.4f flags %d at %.5f %.5f v %.5f %.5f push %.5f free %s %s keep %.4f %.4f next %s after %s place %s", t, seen[0], score[0], now.ground, now.y, now.vy, now.gait, p[0], p[1], p[2], p[3], made[0].push, made[0].free(0), made[0].free(1), made[0].keep[0], made[0].keep[1], java.util.Arrays.toString(made[0].next), java.util.Arrays.toString(made[0].after), java.util.Arrays.toString(made[0].place));
            if (way.modes != null) way.modes[t] = used[0];
            way.steps.add(made[0]);
            now = best[0];
            way.nodes.add(now);
        }
        way.free();
        return way;
    }
}
