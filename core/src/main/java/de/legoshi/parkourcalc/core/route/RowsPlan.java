package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.route.model.RouteEngine;
import de.legoshi.parkourcalc.core.route.model.RouteShortener;
import de.legoshi.parkourcalc.core.route.near.PlanSearch;

final class RowsPlan implements RouteShortener {

    private static final int MOST_TICKS = 110;
    private static final int OUT_OF_REACH = 8;
    private static final long MOST_WORK = 60_000_000L;

    @Override
    public boolean shorten(RouteEngine.Task task, int[] keys, float[] yaws, RouteEngine.Found found) {
        if (keys.length > MOST_TICKS + OUT_OF_REACH) return false;
        PlanSearch.Config c = new PlanSearch.Config();
        c.threads = task.threads;
        c.maxWork = MOST_WORK;
        c.maxTicks = Math.min(keys.length - 1, MOST_TICKS);
        c.extraTicks = Math.max(c.extraTicks, c.maxTicks);
        c.rareMoves = true;
        c.ownOrders = true;
        c.siftsGuided = false;
        c.given.add(new PlanSearch.Given(keys, yaws));
        PlanSearch[] search = new PlanSearch[1];
        boolean[] any = new boolean[1];
        int[] least = {keys.length};
        c.cancelled = () -> {
            int now = task.bestTicks();
            if (now > 0 && now < least[0]) {
                least[0] = now;
                search[0].shorterThan(now);
            }
            return task.over();
        };
        c.onRoute = (k, y) -> any[0] |= found.take(k, y);
        search[0] = new PlanSearch(task.world, task.worlds, task.origin(), task.goal, c);
        search[0].run();
        return any[0];
    }
}
