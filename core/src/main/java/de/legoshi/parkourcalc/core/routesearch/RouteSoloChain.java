package de.legoshi.parkourcalc.core.routesearch;

import de.legoshi.parkourcalc.core.fastsim.FacingTurn;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;

public final class RouteSoloChain implements RouteEngine {

    private static final long QUIET_NANOS = Long.getLong("pkc.route.soloChainQuietMs", 15000L) * 1_000_000L;
    private static final long MOST_NANOS = Long.getLong("pkc.route.soloChainMostMs", 90000L) * 1_000_000L;

    private volatile int shortest = Integer.MAX_VALUE;
    private volatile long gainedAt;

    @Override
    public boolean search(Task task, Found found) {
        long began = System.nanoTime();
        FastPlayer origin = task.origin();
        origin.follows = true;
        origin.facing = origin.yaw;
        RouteChain[] chain = new RouteChain[1];
        RouteChain.Config c = new RouteChain.Config();
        c.threads = task.threads;
        c.climbs = true;
        c.rushes = true;
        c.exactEnough = true;
        c.exactRefuses = true;
        c.drySwims = true;
        c.cancelled = () -> {
            int best = task.bestTicks();
            if (best > 0 && chain[0] != null) {
                chain[0].shorterThan(best);
            }
            long now = System.nanoTime();
            return task.over() || now - began > MOST_NANOS || gainedAt != 0L && now - gainedAt > QUIET_NANOS;
        };
        c.onRoute = (keys, yaws) -> {
            synchronized (this) {
                if (keys.length < shortest && found.take(keys, FacingTurn.followed(origin.yaw, yaws))) {
                    shortest = keys.length;
                    gainedAt = System.nanoTime();
                }
            }
        };
        chain[0] = new RouteChain(task.world, task.worlds, origin, task.goal, c);
        chain[0].run();
        return shortest < Integer.MAX_VALUE && !task.over();
    }
}
