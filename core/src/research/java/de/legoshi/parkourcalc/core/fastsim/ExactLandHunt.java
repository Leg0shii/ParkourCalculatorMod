package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class ExactLandHunt {

    private ExactLandHunt() {
    }

    static List<ExactLand.Move> land(ExactCase c, ExactLandWay way) {
        ProofRules rules = c.rules();
        rules.horizon = c.horizon;
        rules.liquids = c.liquids;
        ExactLand land = new ExactLand(rules, c.start, c.goal, way);
        double room = land.settled(c.start, 0);
        List<ExactLand.Move> out = room < -1.0e-3 ? null : land.land(-1.0e-4);
        System.out.println(String.format(Locale.ROOT, "HUNT way of %d ticks room %.7f choices %d landed %s reached %d last room %.7f", way.ticks(), room, land.choices, out != null, land.reached, land.bestRoom));
        if (out == null && SAY) {
            land.settled(c.start, 0);
            System.out.println("WHY" + land.why());
        }
        return out;
    }

    private static void slides(ExactLearn learn, ExactLandWay way) {
        for (int t = 0; t < way.ticks(); t++) {
            double clamp = way.steps.get(t).clamp;
            if (clamp >= ExactLandStep.FAR) continue;
            for (int axis = 0; axis < 2; axis++) {
                double move = learn.solver.value[ExactChainSolver.MOVE][2 * t + axis];
                double drift = learn.solver.value[ExactChainSolver.DRIFT][2 * t + axis];
                if (Math.abs(move) > clamp - 1.0e-6 && drift * move < -1.0e-9) way.slides[axis][t] = move > 0.0 ? 1 : -1;
            }
        }
    }

    private static String line(ExactLandWay way, int t) {
        ProofNode n = way.nodes.get(t);
        ExactLandStep s = way.steps.get(t);
        return String.format(Locale.ROOT, "%d y %.5f vy %.5f ground %s gait %d push %.4f keep %.3f %.3f slow %.4f clamp %.2f stop %.3f %.3f place %.3f %.3f %.3f %.3f next %.3f %.3f %.3f %.3f after %.3f %.3f %.3f %.3f rests %d %d crept %s unknown %s", t, n.y, n.vy, n.ground, n.gait,
                s.push, s.keep[0], s.keep[1], s.slow, s.clamp, s.stop[0], s.stop[1], s.place[0], s.place[1], s.place[2], s.place[3], s.next[0], s.next[1], s.next[2], s.next[3], s.after[0], s.after[1], s.after[2], s.after[3],
                way.rests[0][t], way.rests[1][t], s.crept, s.unknown);
    }

    static List<ExactLand.Move> hunt(final ExactCase c, long nanos, final long learnNanos, final List<FastPlayer> known) throws Exception {
        final List<List<ExactLand.Move>> landed = new ArrayList<List<ExactLand.Move>>();
        ExactRun run = new ExactRun(c);
        run.say = System.out::println;
        List<ExactRun.Pass> plain = new ArrayList<ExactRun.Pass>();
        for (ExactRun.Pass pass : run.passes) if (!pass.paired) plain.add(pass);
        run.passes = plain;
        run.decide = (trail, open, left) -> {
            final ExactLearn learn = new ExactLearn(c, trail, open);
            learn.lander = way -> {
                slides(learn, way);
                if (SAY) say(learn, way);
                List<ExactLand.Move> out = land(c, way);
                if (out != null) landed.add(out);
                return out != null;
            };
            ExactLearnRun judge = new ExactLearnRun(learn);
            learn.judge = judge;
            if (known != null) System.out.println("HUNT known route followed to tick " + judge.follow(known));
            int end = learn.run(Math.min(left, learnNanos));
            System.out.println(learn.state());
            System.out.println("HUNT learn " + (end == ExactLearn.FREE ? "way" : end == ExactLearn.DEAD ? "refused" : "time out") + " ways not landed " + learn.failed + " broken " + judge.broken + (learn.unsure ? " unsure" : ""));
            return end == ExactLearn.FREE ? ExactRun.Decide.FOUND : learn.refused(end) && ExactLandSet.KNIFE == 0.0 ? ExactRun.Decide.REFUSED : ExactRun.Decide.UNKNOWN;
        };
        ExactReport report = run.run(nanos);
        System.out.println(String.format(Locale.ROOT, "HUNT horizon %d refused %d stopped %s unsupported %s left region %s landed %s setup %.1f s sets %.1f s", c.horizon, report.refused, report.stopped, report.unsupported, report.leftRegion,
                !landed.isEmpty(), c.seconds, report.seconds));
        return landed.isEmpty() ? null : landed.get(0);
    }

    private static final boolean SAY = Boolean.getBoolean("pkc.land.why");

    private static void say(ExactLearn learn, ExactLandWay way) {
        double[][] v = learn.solver.value;
        System.out.println(String.format(Locale.ROOT, "CHAIN miss %.7f to %.7f rounds %d", learn.solver.lower, learn.solver.upper, learn.solver.rounds));
        for (int t = 0; t < way.ticks(); t++) {
            System.out.println("WAY " + line(way, t));
            System.out.println(String.format(Locale.ROOT, "  %d place %.4f %.4f speed %.4f %.4f move %.4f %.4f drift %.4f %.4f push %.4f %.4f of %.4f", t, v[0][2 * t], v[0][2 * t + 1], v[1][2 * t], v[1][2 * t + 1], v[2][2 * t], v[2][2 * t + 1],
                    v[4][2 * t], v[4][2 * t + 1], learn.solver.thrust[2 * t], learn.solver.thrust[2 * t + 1], way.steps.get(t).push));
        }
    }

    public static void main(String[] args) throws Exception {
        int target = Integer.parseInt(args[0]);
        RouteBenchSuite.Problem p = ProofMain.load();
        ExactCase c = ProofMain.problem(p, target);
        List<FastPlayer> known = System.getProperty("pkc.land.trace") == null ? null : ProofMain.route(p, System.getProperty("pkc.proof.route"));
        List<ExactLand.Move> out = hunt(c, (long) (Double.parseDouble(System.getProperty("pkc.proof.seconds", "60")) * 1e9), (long) (Double.parseDouble(System.getProperty("pkc.learn.seconds", "30")) * 1e9), known);
        if (out != null) for (ExactLand.Move m : out) System.out.println("ROW " + m.keys + " " + m.yaw);
    }
}
