package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.model.RouteEngine;
import de.legoshi.parkourcalc.core.route.near.PlanMedium;

public final class RouteLong implements RouteEngine {

    private static final long QUIET_NANOS = 10_000_000_000L;
    private static final long QUIET_MOST_NANOS = 40_000_000_000L;

    private final long began = System.nanoTime();
    private volatile long gainedAt;
    private volatile int known;

    @Override
    public boolean search(Task task, Found found) {
        if (!PlanMedium.holds(task.origin())) {
            return clear(task, found);
        }
        PlanMedium.Way way = PlanMedium.nearest(task.world, task.worlds, task.origin(), task.goal);
        return way != null && clear(task.after(way.player, way.ticks), (keys, yaws) -> found.take(way.keys(keys), way.yaws(yaws)));
    }

    private boolean clear(Task task, Found found) {
        known = task.bestTicks();
        new RouteSteps().search(task.until(() -> quiet(task.bestTicks())), found);
        return gainedAt != 0L && !task.over();
    }

    private boolean quiet(int best) {
        if (best != known) {
            known = best;
            gainedAt = System.nanoTime();
        }
        long at = gainedAt;
        return at != 0L && System.nanoTime() - at > Math.min(QUIET_MOST_NANOS, QUIET_NANOS + at - began);
    }
}
