package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class ExactLandHunt {

    private ExactLandHunt() {
    }

    static List<ExactLand.Move> hunt(ExactCase c, long nanos, long learnNanos, List<FastPlayer> known) throws Exception {
        ExactRun run = new ExactRun(c);
        run.say = System.out::println;
        List<ExactRun.Pass> plain = new ArrayList<ExactRun.Pass>();
        for (ExactRun.Pass pass : run.passes) if (!pass.paired) plain.add(pass);
        run.passes = plain;
        ExactLandDecide decide = new ExactLandDecide(c, () -> false, learnNanos);
        decide.say = System.out::println;
        if (known != null) decide.before = learn -> {
            ExactLearnRun judge = new ExactLearnRun(learn);
            learn.judge = judge;
            System.out.println("HUNT known route followed to tick " + judge.follow(known));
        };
        run.decide = decide;
        ExactReport report = run.run(nanos);
        System.out.println(String.format(Locale.ROOT, "HUNT horizon %d refused %d stopped %s unsupported %s left region %s landed %s setup %.1f s sets %.1f s", c.horizon, report.refused, report.stopped, report.unsupported, report.leftRegion,
                !decide.found.isEmpty(), c.seconds, report.seconds));
        return decide.found.isEmpty() ? null : decide.found;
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
