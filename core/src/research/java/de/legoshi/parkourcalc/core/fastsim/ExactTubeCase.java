package de.legoshi.parkourcalc.core.fastsim;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class ExactTubeCase {

    static final class Tube implements ExactLookAhead {
        final double[][] places;
        final List<List<double[]>> boxes = new ArrayList<List<double[]>>();
        final double[][] heights;
        final int horizon;

        Tube(List<List<FastPlayer>> paths, int horizon, int slack, double wide, double tall, String extra) {
            this.horizon = horizon;
            places = new double[horizon + 1][];
            heights = new double[horizon + 1][];
            int[] slacks = new int[horizon + 1];
            double[] wides = new double[horizon + 1];
            double[] talls = new double[horizon + 1];
            for (int t = 0; t <= horizon; t++) {
                slacks[t] = slack;
                wides[t] = wide;
                talls[t] = tall;
            }
            if (extra != null) for (String part : extra.split(",")) {
                String[] f = part.split(":");
                String[] span = f[0].split("-");
                for (int t = Integer.parseInt(span[0]); t <= Math.min(horizon, Integer.parseInt(span[1])); t++) {
                    slacks[t] = Integer.parseInt(f[1]);
                    wides[t] = Double.parseDouble(f[2]);
                    talls[t] = Double.parseDouble(f[3]);
                }
            }
            for (int t = 0; t <= horizon; t++) {
                List<double[]> here = new ArrayList<double[]>();
                double[] hull = {Double.MAX_VALUE, -Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE};
                for (List<FastPlayer> path : paths) {
                    int less = Math.max(0, path.size() - 1 - horizon);
                    double[] b = {Double.MAX_VALUE, -Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE};
                    for (int i = Math.max(0, t - slacks[t]); i <= Math.min(path.size() - 1, t + less + slacks[t]); i++) {
                        FastPlayer q = path.get(i);
                        double[] at = {q.posX, q.posZ, q.posY};
                        double[] room = {wides[t], wides[t], talls[t]};
                        for (int k = 0; k < 3; k++) {
                            b[2 * k] = Math.min(b[2 * k], at[k] - room[k]);
                            b[2 * k + 1] = Math.max(b[2 * k + 1], at[k] + room[k]);
                        }
                    }
                    if (b[0] > b[1]) continue;
                    here.add(b);
                    for (int k = 0; k < 6; k += 2) {
                        hull[k] = Math.min(hull[k], b[k]);
                        hull[k + 1] = Math.max(hull[k + 1], b[k + 1]);
                    }
                }
                boxes.add(here);
                places[t] = new double[] {hull[0], hull[1], hull[2], hull[3]};
                heights[t] = new double[] {hull[4], hull[5]};
            }
        }

        @Override
        public boolean dead(ProofNode node, int ticksLeft) {
            List<double[]> here = boxes.get(horizon - ticksLeft);
            if (here.size() == 1) return node.high < here.get(0)[4] || node.low > here.get(0)[5];
            double x0 = -node.set.support(-1, 0, 0);
            double x1 = node.set.support(1, 0, 0);
            double z0 = -node.set.support(0, -1, 0);
            double z1 = node.set.support(0, 1, 0);
            for (double[] b : here) if (x1 >= b[0] && x0 <= b[1] && z1 >= b[2] && z0 <= b[3] && node.high >= b[4] && node.low <= b[5]) return false;
            return true;
        }

        double[] frame(int from) {
            double[] f = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
            for (int t = from; t <= horizon; t++) {
                f[0] = Math.min(f[0], places[t][0]);
                f[1] = Math.min(f[1], heights[t][0]);
                f[2] = Math.min(f[2], places[t][2]);
                f[3] = Math.max(f[3], places[t][1]);
                f[4] = Math.max(f[4], heights[t][1]);
                f[5] = Math.max(f[5], places[t][3]);
            }
            f[1] = Math.floor(f[1]) - 3.0;
            f[4] = Math.ceil(f[4]) + 4.0;
            return f;
        }
    }

    private ExactTubeCase() {
    }

    static ExactLearn.Order along(List<FastPlayer> path, int horizon, int kind) {
        int less = Math.max(0, path.size() - 1 - horizon);
        return (from, edge) -> {
            double best = Double.MAX_VALUE;
            int t = edge.to.tick;
            int middle = kind <= 0 ? t : kind == 1 ? t + less : t + (t * less + horizon / 2) / horizon;
            for (int i = Math.max(0, middle - 3); i <= Math.min(path.size() - 1, middle + 3); i++) {
                FastPlayer q = path.get(i);
                double cost = (kind < 0 ? i < t ? 0.3 * (t - i) : i <= t + less ? 0.01 * (i - t) : 0.3 * (i - t - less) : 0.3 * Math.abs(i - middle)) + Math.abs(q.posY - edge.to.y) + 3.0 * Math.abs(q.motionY - edge.to.vy) + (q.onGround == edge.to.ground ? 0.0 : 0.5);
                FastPlayer p = path.get(Math.max(0, i - 1));
                cost += 2.0 * Math.max(0.0, edge.all.off(p.posX, p.posZ, q.posX, q.posZ)) - 0.01 * edge.all.step.push;
                best = Math.min(best, cost);
            }
            return best;
        };
    }

    private static ExactLearn.Order varied(ExactLearn.Order order, int turn) {
        if (turn == 0) return order;
        ExactLearn.Order other = ExactLandDecide.shuffled(turn);
        return (from, edge) -> order.cost(from, edge) + 0.05 * other.cost(from, edge);
    }

    public static void main(String[] args) throws Exception {
        int less = Integer.parseInt(args[1]);
        int slack = Integer.parseInt(args[2]);
        double wide = Double.parseDouble(args[3]);
        double tall = Double.parseDouble(args[4]);
        double seconds = Double.parseDouble(args[5]);
        int from = Integer.getInteger("pkc.tube.from", 0);
        RouteBenchSuite.Problem p = ProofMain.load();
        String[] files = args[0].split(",");
        List<FastPlayer> all = ProofMain.route(p, files[0]);
        int to = Integer.getInteger("pkc.tube.to", all.size() - 1);
        List<FastPlayer> path = all.subList(from, to + 1);
        int horizon = to - from - less;
        ProofSearch.Goal goal = to == all.size() - 1 ? ProofMain.problem(p, 1).goal : ExactWindowTable.goal(p, all, to);
        List<List<FastPlayer>> paths = new ArrayList<List<FastPlayer>>();
        paths.add(path);
        for (int i = 1; i < files.length; i++) paths.add(ProofMain.route(p, files[i]));
        Tube tube = new Tube(paths, horizon, slack, wide, tall, System.getProperty("pkc.tube.extra"));
        ExactCase c = new ExactCase(ExactWindowTable.times(p, from), ExactWindowTable.worldAt(p, from), path.get(0), goal, horizon, tube.frame(0));
        ExactRun run = new ExactRun(c);
        run.cuts = tube.places;
        run.ahead.add(tube);
        run.say = line -> System.out.println(line.length() > 700 && !line.startsWith("HUNT visits") ? line.substring(0, 700) : line);
        ExactWindowTable.Kept kept = new ExactWindowTable.Kept(path);
        if (less == 0) run.watch = kept;
        ExactLandDecide decide = new ExactLandDecide(c, () -> false, (long) (Double.parseDouble(System.getProperty("pkc.learn.seconds", "60")) * 1e9));
        decide.say = run.say;
        decide.orders = worker -> Boolean.getBoolean("pkc.tube.near") ? varied(along(paths.get(worker % paths.size()), horizon, -1), worker / paths.size()) : worker % 4 == 3 ? ExactLandDecide.shuffled(worker) : along(paths.get(worker / 4 % paths.size()), horizon, worker % 4);
        if (!Boolean.getBoolean("pkc.tube.sets")) run.decide = decide;
        ExactReport r = run.run((long) (seconds * 1e9));
        System.out.println(String.format(Locale.ROOT, "TUBE %d to %d in %d, slack %d wide %.2f tall %.2f: refused %d open %s stopped %s unsupported %s left %s passes %d nodes %d seconds %.1f setup %.1f%s", from, to, horizon, slack, wide, tall,
                r.refused, r.open != null, r.stopped, r.unsupported, r.leftRegion, r.passes, r.nodes, r.seconds, c.seconds, less > 0 ? "" : " route lost at " + kept.lost + " seen " + kept.seen));
        if (decide.found.isEmpty()) return;
        List<String> rows = new ArrayList<String>(Files.readAllLines(Paths.get(files[0]), StandardCharsets.UTF_8).subList(0, from));
        for (ExactLand.Move m : decide.found) rows.add(m.keys + " " + m.yaw);
        String out = args[6];
        Files.write(Paths.get(out), rows, StandardCharsets.UTF_8);
        List<FastPlayer> again = ProofMain.route(p, out);
        System.out.println("LANDED " + rows.size() + " ticks, there " + ExactWindowTable.there(goal, again.get(again.size() - 1)));
    }
}
