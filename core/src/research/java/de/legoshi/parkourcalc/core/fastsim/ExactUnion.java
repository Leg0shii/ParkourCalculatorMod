package de.legoshi.parkourcalc.core.fastsim;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;

public final class ExactUnion {

    private static final int EARLY = Integer.getInteger("pkc.union.early", 2);
    private static final double FALL = Double.parseDouble(System.getProperty("pkc.union.fall", "1.0e-3"));
    private static final double TALL = Double.parseDouble(System.getProperty("pkc.union.tall", "0.6"));

    private ExactUnion() {
    }

    private static final class Along implements ExactLookAhead {

        private final List<List<double[]>> spots = new ArrayList<List<double[]>>();
        private final int horizon;
        private final double wide;

        Along(List<List<FastPlayer>> routes, int horizon, double wide) {
            this.horizon = horizon;
            this.wide = wide;
            for (int t = 0; t <= horizon; t++) {
                List<double[]> here = new ArrayList<double[]>();
                for (List<FastPlayer> route : routes) {
                    int last = route.size() - 1;
                    for (int i = Math.max(0, t - EARLY); i <= Math.min(last, t + Math.max(0, last - horizon) + EARLY); i++) {
                        FastPlayer q = route.get(i);
                        here.add(new double[] {q.posX, q.posZ, q.posY, q.motionY, q.onGround ? 1.0 : 0.0});
                    }
                }
                spots.add(here);
            }
        }

        @Override
        public boolean always() {
            return true;
        }

        @Override
        public boolean dead(ProofNode node, int ticksLeft) {
            double x0 = -node.set.support(-1, 0, 0) - wide;
            double x1 = node.set.support(1, 0, 0) + wide;
            double z0 = -node.set.support(0, -1, 0) - wide;
            double z1 = node.set.support(0, 1, 0) + wide;
            for (double[] q : spots.get(horizon - ticksLeft)) {
                if (q[0] < x0 || q[0] > x1 || q[1] < z0 || q[1] > z1 || q[2] < node.low - TALL || q[2] > node.high + TALL) continue;
                if (Math.abs(q[3] - node.vy) <= FALL && node.ground == q[4] > 0.0) return false;
            }
            return true;
        }
    }

    public static void main(String[] args) throws Exception {
        RouteBenchSuite.Problem p = ProofMain.load();
        List<List<FastPlayer>> routes = new ArrayList<List<FastPlayer>>();
        for (String file : args[0].split(",")) routes.add(ProofMain.route(p, file));
        int best = Integer.MAX_VALUE;
        for (List<FastPlayer> route : routes) best = Math.min(best, route.size() - 1);
        List<FastPlayer> first = null;
        for (List<FastPlayer> route : routes) if (first == null && route.size() - 1 == best) first = route;
        ProofSearch.Goal goal = ProofMain.problem(p, 1).goal;
        for (String size : args[1].split(",")) {
            double wide = Double.parseDouble(size);
            double seconds = Double.parseDouble(args[2]);
            long since = System.nanoTime();
            BooleanSupplier stop = new ExactLane.Halt(() -> System.nanoTime() - since > seconds * 1e9);
            FastWorld world = p.timeline == null ? p.world : p.timeline[0];
            ExactRail rail = new ExactRail(p.timeline, world, first, 0, best, 1, stop);
            ExactCase c = rail.whole(p.timeline, world, goal);
            ExactDuel decide = new ExactDuel(c, stop, (long) (seconds * 1e9), ExactDuel.WALK);
            decide.walk.anew = ExactLandPieces.ANEW;
            decide.walk.orders = lap -> ExactLandPieces.turned(ExactLandNear.along(routes, c.horizon), lap);
            decide.walk.say = System.out::println;
            ExactRun run = new ExactRun(c);
            run.threads = 1;
            run.stopped = stop;
            run.decide = decide;
            run.say = System.out::println;
            run.ahead.add(new Along(routes, c.horizon, wide));
            ExactReport r = run.run((long) (seconds * 1e9));
            boolean found = !decide.found().isEmpty();
            String said = found ? "FOUND" : r.refused >= c.horizon ? "no" : stop.getAsBoolean() ? "cut" : "open";
            System.out.println(String.format(Locale.ROOT, "UNION %d routes %.2f in %d: %s %.1fs", routes.size(), wide, c.horizon, said, (System.nanoTime() - since) / 1e9));
            if (!found) continue;
            List<String> rows = new ArrayList<String>();
            for (ExactLand.Move m : decide.found()) rows.add(m.keys + " " + m.yaw);
            Files.write(Paths.get(args[3]), rows, StandardCharsets.UTF_8);
            return;
        }
    }
}
