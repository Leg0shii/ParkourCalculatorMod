package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

final class ExactLandDecide implements ExactRun.Decide {

    private static final double HOPELESS = -1.0e-3;
    private static final double HELD = 1.0e-5;
    private static final double LEAST = -1.0e-4;

    final List<ExactLand.Move> found = new ArrayList<ExactLand.Move>();
    Consumer<String> say;
    Consumer<ExactLearn> before;
    long failed;

    private static final boolean HANDED = !"false".equals(System.getProperty("pkc.learn.handed"));
    private final ExactCase problem;
    private ExactLearn last;
    private final BooleanSupplier stop;
    private final long most;

    ExactLandDecide(ExactCase problem, BooleanSupplier stop, long nanos) {
        this.problem = problem;
        this.stop = stop;
        most = nanos;
    }

    @Override
    public int decide(ProofTrail trail, List<List<ProofSearch.Entry>> open, long nanos) throws Exception {
        final long end = System.nanoTime() + Math.min(nanos, most);
        final BooleanSupplier over = () -> stop.getAsBoolean() || System.nanoTime() > end;
        ExactLearn learn = new ExactLearn(problem, trail, open);
        learn.lander = way -> {
            hold(learn, way);
            List<ExactLand.Move> moves = land(way, over);
            if (moves == null) {
                if (say != null && SHOW) show(learn, way);
                return false;
            }
            found.addAll(moves);
            return true;
        };
        learn.stop = over;
        if (HANDED) learn.older = last;
        last = learn;
        if (before != null) before.accept(learn);
        int answer = learn.run(end - System.nanoTime());
        failed = learn.failed;
        tell(learn.state());
        tell("HUNT learn " + (answer == ExactLearn.FREE ? "way" : answer == ExactLearn.DEAD ? "refused" : "time out") + " ways not landed " + failed + (learn.unsure ? " unsure" : ""));
        if (!found.isEmpty()) return FOUND;
        return learn.refused(answer) && ExactLandSet.KNIFE == 0.0 && !stop.getAsBoolean() ? REFUSED : UNKNOWN;
    }

    private static void hold(ExactLearn learn, ExactLandWay way) {
        for (int t = 0; t < way.ticks(); t++) {
            ExactLandStep step = way.steps.get(t);
            if (!step.crept || step.unknown) continue;
            for (int axis = 0; axis < 2; axis++) {
                if (!step.free(axis)) continue;
                double wanted = learn.solver.value[ExactChainSolver.MOVE][2 * t + axis];
                double move = learn.solver.value[ExactChainSolver.CREEP][2 * t + axis];
                if (Math.abs(wanted - move) > HELD) way.hold(t, axis, move, wanted);
            }
        }
    }

    private List<ExactLand.Move> land(ExactLandWay way, BooleanSupplier over) {
        ProofRules rules = problem.rules();
        rules.horizon = problem.horizon;
        rules.liquids = problem.liquids;
        ExactLand land = new ExactLand(rules, problem.start, problem.goal, way);
        land.stop = over;
        double room = land.settled(problem.start, 0);
        List<ExactLand.Move> out = room < HOPELESS || over.getAsBoolean() ? null : land.land(LEAST);
        if (say != null) tell(String.format(Locale.ROOT, "HUNT way of %d ticks room %.7f choices %d landed %s reached %d last room %.7f", way.ticks(), room, land.choices, out != null, land.reached, land.bestRoom) + (out == null ? loose(way) + land.why() : ""));
        return out;
    }

    private static final boolean SHOW = Boolean.getBoolean("pkc.land.show");

    private void show(ExactLearn learn, ExactLandWay way) {
        for (int t = 0; t < way.ticks(); t++) {
            ExactLandStep s = way.steps.get(t);
            ProofNode n = way.nodes.get(t);
            tell(String.format(Locale.ROOT, "WALK %d y %.4f vy %.4f %s x %.5f z %.5f v %.5f %.5f push %.5f %.5f of %.5f keep %.4f %.4f stop %.3f %.3f clamp %.3f slides %d %d rests %d %d crept %s place %s", t, n.y, n.vy, n.ground ? "g" : "a", learn.place(t, 0), learn.place(t, 1),
                    learn.solver.value[ExactChainSolver.SPEED][2 * t], learn.solver.value[ExactChainSolver.SPEED][2 * t + 1], learn.solver.thrust[2 * t], learn.solver.thrust[2 * t + 1], s.push, s.keep[0], s.keep[1], s.stop[0], s.stop[1], s.clamp, way.slides[0][t], way.slides[1][t], way.rests[0][t], way.rests[1][t], s.crept, java.util.Arrays.toString(s.place)));
        }
    }

    private static String loose(ExactLandWay way) {
        StringBuilder out = new StringBuilder(" loose");
        for (int t = 0; t < way.ticks(); t++) if (way.steps.get(t).unknown) out.append(' ').append(t);
        return out.toString();
    }

    private void tell(String line) {
        if (say != null) say.accept(line);
    }
}
