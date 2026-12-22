package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class ExactLandHunt {

    private static final double COUNT = Double.parseDouble(System.getProperty("pkc.land.count", "0"));

    private ExactLandHunt() {
    }

    static List<ExactLand.Move> hunt(ExactCase c, long nanos, long learnNanos, List<FastPlayer> known, List<List<FastPlayer>> routes) throws Exception {
        ExactRun run = new ExactRun(c);
        run.say = System.out::println;
        if (routes != null) {
            run.ahead.add(new ExactLandNear(routes, c.horizon, Integer.getInteger("pkc.land.early", 2), Double.parseDouble(System.getProperty("pkc.land.wide", "0.6")), Double.parseDouble(System.getProperty("pkc.land.tall", "0.7"))));
        }
        List<ExactRun.Pass> plain = new ArrayList<ExactRun.Pass>();
        for (ExactRun.Pass pass : run.passes) if (!pass.paired) plain.add(pass);
        run.passes = plain;
        ExactDuel duel = new ExactDuel(c, () -> false, learnNanos, System.getProperty("pkc.proof.decide", ExactDuel.WALK));
        ExactLandDecide decide = duel.walk;
        decide.say = System.out::println;
        if (duel.tree != null) duel.tree.say = System.out::println;
        decide.before = learn -> {
            if (routes == null && COUNT != 0.0) learn.order = new ExactLandCount(learn, COUNT);
            if (known == null) return;
            ExactLearnRun judge = new ExactLearnRun(learn);
            learn.judge = judge;
            System.out.println("HUNT known route followed to tick " + judge.follow(known));
        };
        if (routes != null) {
            final ExactLearn.Order along = ExactLandNear.along(routes, c.horizon);
            decide.orders = worker -> {
                if (worker == 0) return along;
                final ExactLearn.Order noise = ExactLandDecide.shuffled(worker);
                return (from, edge) -> along.cost(from, edge) + 0.3 * worker * noise.cost(from, edge);
            };
        }
        run.decide = duel;
        ExactReport report = run.run(nanos);
        System.out.println(String.format(Locale.ROOT, "HUNT horizon %d " + (routes == null ? "" : "near known routes ") + "refused %d stopped %s unsupported %s left region %s landed %s setup %.1f s sets %.1f s", c.horizon, report.refused, report.stopped, report.unsupported, report.leftRegion,
                !duel.found().isEmpty(), c.seconds, report.seconds));
        return duel.found().isEmpty() ? null : duel.found();
    }

    public static void main(String[] args) throws Exception {
        int target = Integer.parseInt(args[0]);
        RouteBenchSuite.Problem p = ProofMain.load();
        ExactCase c = ProofMain.problem(p, target);
        List<FastPlayer> known = System.getProperty("pkc.land.trace") == null ? null : ProofMain.route(p, System.getProperty("pkc.proof.route"));
        List<List<FastPlayer>> routes = null;
        if (System.getProperty("pkc.land.near") != null) {
            routes = new ArrayList<List<FastPlayer>>();
            for (String file : System.getProperty("pkc.land.near").split(",")) routes.add(ProofMain.route(p, file));
        }
        List<ExactLand.Move> out = hunt(c, (long) (Double.parseDouble(System.getProperty("pkc.proof.seconds", "60")) * 1e9), (long) (Double.parseDouble(System.getProperty("pkc.learn.seconds", "30")) * 1e9), known, routes);
        if (out != null) for (ExactLand.Move m : out) System.out.println("ROW " + m.keys + " " + m.yaw);
    }
}
