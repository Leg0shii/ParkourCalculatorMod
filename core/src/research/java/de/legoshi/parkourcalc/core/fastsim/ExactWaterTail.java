package de.legoshi.parkourcalc.core.fastsim;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public final class ExactWaterTail {

    private ExactWaterTail() {
    }

    public static void main(String[] args) throws Exception {
        RouteBenchSuite.Problem p = ProofMain.load();
        List<FastPlayer> path = ProofMain.route(p, args[0]);
        int first = Integer.parseInt(args[1]);
        int last = Integer.parseInt(args[2]);
        int step = Integer.parseInt(args[3]);
        double each = Double.parseDouble(args[4]);
        int cut = args.length > 5 ? Integer.parseInt(args[5]) : 1;
        de.legoshi.parkourcalc.core.sim.AABB box = p.goal.region();
        ProofSearch.Goal goal = new ProofSearch.Goal(box.min.x, box.max.x, box.min.z, box.max.z, box.min.y, ExactCase.GOAL_TOLERANCE);
        int ticks = path.size() - 1;
        System.out.println("ROUTE ticks " + ticks + " lands " + (path.get(ticks).onGround && ProofMain.goalHolds(box, path.get(ticks))));
        for (int left = first; left <= last && left <= ticks; left += step) {
            int from = ticks - left;
            FastWorld[] times = p.timeline == null ? null : Arrays.copyOfRange(p.timeline, Math.min(from, p.timeline.length - 1), p.timeline.length);
            FastPlayer start = path.get(from);
            ExactCase c = new ExactCase(times, times == null ? p.world : times[0], start, goal, left - cut, true);
            ExactRun run = new ExactRun(c);
            if (Boolean.getBoolean("pkc.tail.say")) run.say = System.out::println;
            ExactReport r = run.run((long) (each * 1e9));
            System.out.println(String.format(Locale.ROOT, "TAIL left %d from %d y %.4f wet %s: %s passes %d nodes %d widest %d seconds %.2f setup %.2f%s", left, from, start.posY, start.inWater,
                    r.refused >= 0 ? "REFUSED " + r.refused : r.stopped ? "TIME in layer " + run.last.reachedLayers : r.open != null ? "OPEN at " + r.open.ticks() : "nothing",
                    r.passes, r.nodes, run.last.perLayer.stream().mapToInt(v -> v).max().orElse(0), r.seconds, c.seconds, (r.unsupported ? " unsupported" : "") + (r.stopped ? " layers " + run.last.perLayer : "")));
        }
    }
}
