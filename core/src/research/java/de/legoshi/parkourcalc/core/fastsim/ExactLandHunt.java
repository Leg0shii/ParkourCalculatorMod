package de.legoshi.parkourcalc.core.fastsim;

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
        return out;
    }

    public static void main(String[] args) throws Exception {
        int target = Integer.parseInt(args[0]);
        RouteBenchSuite.Problem p = ProofMain.load();
        ExactCase c = ProofMain.problem(p, target);
        ExactRun run = new ExactRun(c);
        ExactLearn.Layers seen = new ExactLearn.Layers();
        run.watch = seen;
        run.say = System.out::println;
        run.refine = (open, horizon) -> false;
        run.rounds = 1;
        ExactReport report = run.run((long) (Double.parseDouble(System.getProperty("pkc.proof.seconds", "60")) * 1e9));
        if (report.open == null || report.stopped) {
            System.out.println("HUNT sets alone: refused " + report.refused + " stopped " + report.stopped);
            return;
        }
        ExactLearn learn = new ExactLearn(c, run.trail, seen.layers);
        int end = learn.run((long) (Double.parseDouble(System.getProperty("pkc.learn.seconds", "30")) * 1e9));
        System.out.println(learn.state());
        System.out.println("HUNT learn " + (end == ExactLearn.FREE ? "way" : end == ExactLearn.DEAD ? "refused" : "time out") + " horizon " + target);
        if (learn.found == null) return;
        List<ExactLand.Move> out = land(c, learn.found);
        if (out != null) for (ExactLand.Move m : out) System.out.println("ROW " + m.keys + " " + m.yaw);
    }
}
