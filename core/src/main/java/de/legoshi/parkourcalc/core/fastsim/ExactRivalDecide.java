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
    private static final int LOOKS = Integer.getInteger("pkc.rival.looks", 600);

    final List<ExactLand.Move> found = new ArrayList<ExactLand.Move>();
    Consumer<String> say;
    int threads = Integer.getInteger("pkc.rival.threads", 1);
    int failed;
    int faults;
    double[][] truth;
    ExactRivalField rest;
    List<ExactRivalPlace> places;
    boolean probing;
    boolean shaves;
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
        if (!rival.unsure) tree.walker = (kept, seconds) -> walk(problem, rival.entries, kept, trail, seconds, stop, found);
        tree.probing = probing;
        tree.shaves |= shaves;
        tell("RIVAL graph places %d ways %d open %d %d unsure %s crept %d grazed %d of %d seconds %.2f", field.nodes, field.edges, field.openNodes(), field.openEdges(), rival.unsure, rival.crept, rival.grazed, rival.asked, (System.nanoTime() - begin) / 1.0e9);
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

    static int walk(ExactCase problem, List<ProofSearch.Entry> entries, java.util.BitSet kept, ProofTrail trail, double seconds, BooleanSupplier stop, List<ExactLand.Move> found) throws Exception {
        List<List<ProofSearch.Entry>> layers = new ArrayList<List<ProofSearch.Entry>>();
        for (int t = 0; t <= problem.horizon; t++) layers.add(new ArrayList<ProofSearch.Entry>());
        for (int i = kept.nextSetBit(0); i >= 0 && i < entries.size(); i = kept.nextSetBit(i + 1)) layers.get(entries.get(i).node.tick).add(entries.get(i));
        ExactLandDecide walk = new ExactLandDecide(problem, stop, (long) (1.0e9 * seconds));
        walk.threads = 1;
        int end = walk.decide(trail, layers, (long) (1.0e9 * seconds));
        if (end == FOUND) synchronized (found) {
            if (found.isEmpty()) found.addAll(walk.found);
        }
        return end == FOUND ? ExactRivalTree.LANDS : end == REFUSED ? ExactRivalTree.GONE : 0;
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
        tell("RIVAL way of %d ticks room %.7f choices %d landed %s reached %d last room %.7f%s", way.ticks(), room, land.choices, out != null, land.reached, land.bestRoom, out == null && land.stuck != null ? land.stuck : "");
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

    private static final class Option {
        final ProofNode node;
        final ExactLandStep step;
        final double wrong;
        final int mode;

        Option(ProofNode node, ExactLandStep step, double wrong, int mode) {
            this.node = node;
            this.step = step;
            this.wrong = wrong;
            this.mode = mode;
        }
    }

    private List<Option> options(ProofRules rules, ProofNode now, double[] p, double[] q, ExactRivalPlace place, int[] seen, Option[] near) {
        List<Option> out = new ArrayList<Option>();
        ProofNode from = ExactLandWay.wrapped(now);
        for (int mode : rules.modesOf(now)) {
            rules.enter(now, mode);
            rules.step(from, next -> {
                if (next.set == null || next.set.empty()) return;
                ProofNode bare = ExactLandWay.unwrapped(next);
                if (q == null) {
                    if (!problem.goal.possible(bare, next.y, next.y)) return;
                } else if (Math.abs(next.y - q[4]) > LEVEL || next.vy != place.vy || next.ground != place.ground || !ExactRivalPlace.takes(next, place.flags, place.either) || !place.meets(rules.tile(next))) return;
                seen[0]++;
                ExactLandStep step = ExactLandSet.step(next.set);
                if (step == null || step.lost()) step = ExactLandWay.step(rules, from, bare);
                double wrong = off(step, p, q) - 1.0e-7 * step.push;
                if (q == null) wrong += ends(step, p);
                if (q != null && !next.set.contains(q[0], q[1], q[2], q[3], SAME)) wrong += SAME;
                Option made = new Option(bare, step, wrong, mode);
                if (near[0] == null || wrong < near[0].wrong) near[0] = made;
                if (wrong <= OFF) out.add(made);
            });
        }
        out.sort((a, b) -> Double.compare(a.wrong, b.wrong));
        return out;
    }

    private ExactLandWay way(ProofRules rules, List<double[]> states, List<ExactRivalPlace> places) {
        FastPlayer start = problem.start;
        double[][] at = new double[states.size()][];
        for (int t = 0; t < at.length; t++) {
            at[t] = states.get(t).clone();
            at[t][0] += start.posX;
            at[t][1] += start.posZ;
        }
        if (ExactStart.top != null) {
            start = start.copy();
            start.posX = at[0][0];
            start.posZ = at[0][1];
            start.motionX = at[0][2];
            start.motionZ = at[0][3];
        }
        ProofNode first = new ProofNode(0, start.posY, start.motionY, start.onGround, rules.cellX(start), rules.cellZ(start), ProofNode.gait(start),
                ProofSet.point(start.posX, start.posZ, start.motionX, start.motionZ), null);
        List<List<Option>> open = new ArrayList<List<Option>>();
        int[] taken = new int[at.length];
        if (ExactStart.top != null && Boolean.getBoolean("pkc.rival.show")) {
            for (int i = 0; i < at.length; i++) tell("CHAIN %d x %.5f z %.5f v %.5f %.5f %s", i, at[i][0], at[i][1], at[i][2], at[i][3], places.get(i));
            for (int mode : rules.modesOf(first)) {
                rules.mode = mode;
                rules.step(ExactLandWay.wrapped(first), next -> tell("  STEP y %.4f vy %.4f ground %s flags %d tile %s set %s", next.y, next.vy, next.ground, ExactRivalPlace.flags(next), rules.tile(next), next.set == null || next.set.empty() ? "none" : ExactGate.class.getSimpleName()));
            }
        }
        int looked = 0;
        int far = -1;
        String lost = "";
        int t = 0;
        while (t < at.length) {
            if (open.size() == t) {
                ProofNode now = t == 0 ? first : open.get(t - 1).get(taken[t - 1]).node;
                double[] q = t + 1 < at.length ? at[t + 1] : null;
                ExactRivalPlace place = q == null ? null : places.get(t + 1);
                int[] seen = new int[1];
                Option[] near = new Option[1];
                List<Option> own = ++looked > LOOKS || stop.getAsBoolean() ? new ArrayList<Option>() : options(rules, now, at[t], q, place, seen, near);
                if (own.isEmpty() && t > far) {
                    far = t;
                    lost = String.format(Locale.ROOT, "RIVAL way lost at tick %d of %d, places %d, off %.6f, wanted %s", t, at.length, seen[0], near[0] == null ? Double.POSITIVE_INFINITY : near[0].wrong, place);
                }
                open.add(own);
                taken[t] = 0;
            }
            if (taken[t] < open.get(t).size()) {
                t++;
                continue;
            }
            open.remove(t);
            if (--t < 0) {
                tell("%s, looked %d", lost, looked);
                return null;
            }
            taken[t]++;
        }
        ExactLandWay way = new ExactLandWay();
        way.nodes.add(first);
        if (rules.modes != null) {
            way.modes = new int[at.length];
            way.spots = at;
        }
        for (t = 0; t < at.length; t++) {
            Option own = open.get(t).get(taken[t]);
            if (Boolean.getBoolean("pkc.rival.show")) tell("STEP %d of %d off %.7f y %.4f vy %.4f ground %s flags %d at %.5f %.5f v %.5f %.5f push %.5f next %s after %s place %s", t, open.get(t).size(), own.wrong, own.node.y, own.node.vy, own.node.ground, own.node.gait, at[t][0], at[t][1], at[t][2], at[t][3], own.step.push, java.util.Arrays.toString(own.step.next), java.util.Arrays.toString(own.step.after), java.util.Arrays.toString(own.step.place));
            if (way.modes != null) way.modes[t] = own.mode;
            way.steps.add(own.step);
            way.nodes.add(own.node);
        }
        if (ExactStart.top != null) {
            for (t = 0; t < at.length; t++) tell("START WAY %d y %.4f vy %.4f ground %s x %.5f z %.5f v %.5f %.5f", t, way.nodes.get(t).y, way.nodes.get(t).vy, way.nodes.get(t).ground, at[t][0], at[t][1], at[t][2], at[t][3]);
            return null;
        }
        way.free();
        return way;
    }
}
