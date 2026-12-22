package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;

import java.util.Locale;

public final class LooseProbe {

    private LooseProbe() {
    }

    public static String run(FastWorld world, FastWorld[] timeline, FastPlayer start, RouteGoal goal, int[] targets, long nanosEach) {
        StringBuilder out = new StringBuilder();
        for (int target : targets) {
            final long t0 = System.nanoTime();
            PlanSearch.Config c = new PlanSearch.Config();
            c.leastTicks = target;
            c.maxTicks = target;
            c.extraTicks = 60;
            c.eager = Boolean.getBoolean("pkc.loose.eager");
            c.mostPlans = Integer.getInteger("pkc.loose.plans", c.mostPlans);
            c.listWork = Long.getLong("pkc.loose.listWork", c.listWork);
            final double[] first = {Double.NaN};
            final int[] ticks = {0};
            c.cancelled = () -> ticks[0] > 0 || System.nanoTime() - t0 > nanosEach;
            c.onRoute = (k, y) -> {
                first[0] = (System.nanoTime() - t0) / 1e9;
                ticks[0] = k.length;
            };
            PlanSearch.Result hit = new PlanSearch(world, timeline, start, goal, c).run();
            out.append(String.format(Locale.ROOT, "%n   target %d: %s at %.1f s of %.1f, %s", target, hit.found ? "ROUTE " + hit.ticks : "-", first[0], (System.nanoTime() - t0) / 1e9, hit.note));
        }
        return out.toString();
    }
}
