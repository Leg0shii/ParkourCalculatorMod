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

    final List<ExactLand.Move> found = new ArrayList<ExactLand.Move>();
    Consumer<String> say;
    int threads = Integer.getInteger("pkc.rival.threads", 1);
    int failed;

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
        long begin = System.nanoTime();
        ExactRival rival = new ExactRival(problem);
        ExactRivalField field = rival.graph(open);
        long left = Math.min(nanos, most) - (System.nanoTime() - begin);
        ExactRivalTree tree = new ExactRivalTree(rival.places, left / 1.0e9);
        tree.say = say;
        tree.stop = stop;
        tree.lander = this::land;
        tell("RIVAL graph places %d ways %d open %d %d unsure %s seconds %.2f", field.nodes, field.edges, field.openNodes(), field.openEdges(), rival.unsure, (System.nanoTime() - begin) / 1.0e9);
        tree.run(field, threads);
        failed = tree.failed;
        tell("%s", tree.state());
        if (!found.isEmpty()) return FOUND;
        return tree.refused() && !rival.unsure && !stop.getAsBoolean() ? REFUSED : UNKNOWN;
    }

    static int[] DEBUG;

    private static boolean dbg(ProofNode next, double[] q, ExactRivalPlace place, ProofRules rules) {
        System.out.println("DEBUG next " + new ExactRivalPlace(next, next.y, next.y, rules.tile(next), false) + " empty " + (next.set == null || next.set.empty()) + " meets " + place.meets(rules.tile(next)) + " has " + next.set.contains(q[0], q[1], q[2], q[3], 1.0e-3));
        return true;
    }

    private void tell(String format, Object... values) {
        if (say != null) say.accept(String.format(Locale.ROOT, format, values));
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
        for (int t = 0; t < at.length; t++) {
            double[] p = at[t];
            double[] q = t + 1 < at.length ? at[t + 1] : null;
            ExactRivalPlace place = q == null ? null : places.get(t + 1);
            ProofNode[] best = new ProofNode[1];
            ExactLandStep[] made = new ExactLandStep[1];
            double[] score = {Double.POSITIVE_INFINITY};
            int[] seen = new int[1];
            ProofNode from = ExactLandWay.wrapped(now);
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
                if (q != null && !next.set.contains(q[0], q[1], q[2], q[3], SAME)) wrong += SAME;
                if (wrong >= score[0]) return;
                score[0] = wrong;
                best[0] = bare;
                made[0] = step;
            });
            if ((best[0] == null || score[0] > OFF) && DEBUG == null) {
                DEBUG = new int[] {t};
                System.out.println("DEBUG at " + java.util.Arrays.toString(p) + " to " + java.util.Arrays.toString(q) + " box " + now.set.support(1, 0, 0) + " " + -now.set.support(-1, 0, 0) + " " + now.set.support(0, 1, 0) + " " + -now.set.support(0, -1, 0) + " speed " + now.set.supportSpeed(1, 0) + " " + -now.set.supportSpeed(-1, 0) + " " + now.set.supportSpeed(0, 1) + " " + -now.set.supportSpeed(0, -1) + " y " + now.y + " vy " + now.vy + " tile " + new ExactRivalPlace(now, now.y, now.y, rules.tile(now), false));
                rules.step(from, next -> dbg(next, q, place, rules));
            }
            if (best[0] == null || score[0] > OFF) {
                tell("RIVAL way lost at tick %d of %d, places %d, off %.6f, wanted %s", t, at.length, seen[0], score[0], place);
                return null;
            }
            way.steps.add(made[0]);
            now = best[0];
            way.nodes.add(now);
        }
        way.free();
        return way;
    }
}
