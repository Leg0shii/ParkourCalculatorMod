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

    private static String line(ExactLandWay way, int t) {
        ProofNode n = way.nodes.get(t);
        ExactLandStep s = way.steps.get(t);
        return String.format(Locale.ROOT, "%d y %.5f vy %.5f ground %s gait %d push %.4f keep %.3f %.3f slow %.4f clamp %.2f stop %.3f %.3f place %.3f %.3f %.3f %.3f next %.3f %.3f %.3f %.3f after %.3f %.3f %.3f %.3f rests %d %d crept %s unknown %s", t, n.y, n.vy, n.ground, n.gait,
                s.push, s.keep[0], s.keep[1], s.slow, s.clamp, s.stop[0], s.stop[1], s.place[0], s.place[1], s.place[2], s.place[3], s.next[0], s.next[1], s.next[2], s.next[3], s.after[0], s.after[1], s.after[2], s.after[3],
                way.rests[0][t], way.rests[1][t], s.crept, s.unknown);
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
        for (int t = 0; Boolean.getBoolean("pkc.land.say") && t < learn.found.ticks(); t++) System.out.println("WAY " + ExactLandHunt.line(learn.found, t));
        List<ExactLand.Move> out = land(c, learn.found);
        if (out != null) for (ExactLand.Move m : out) System.out.println("ROW " + m.keys + " " + m.yaw);
    }
}
