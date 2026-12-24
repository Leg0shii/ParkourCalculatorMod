package de.legoshi.parkourcalc.core.routesearch;

import java.util.function.LongSupplier;

public final class RouteShapes implements RouteSmoother {

    private static final int ROUNDS = 2;
    private static final int[] WINDOW = {40};
    private static final double WINDOWS = 0.5;
    private static final double WHOLE = 0.48;
    private static final double SHORT_TREND = Double.parseDouble(System.getProperty("pkc.shapes.trendShort", "0.19"));
    private static final long SEEDS_APART = 77L;

    private Task task;
    private Better better;
    private LongSupplier clock;
    private int[] keys;
    private float[] yaws;
    private double worth;
    private long seeds;

    @Override
    public void smooth(Task task, Better better) {
        this.task = task;
        this.better = better;
        clock = task::spentNanos;
        keys = task.keys();
        yaws = task.yaws();
        worth = task.worth(keys, yaws);
        if (RouteChainCalm.covers(task.ticks())) {
            for (int round = 0; round < ROUNDS && !task.over(); round++) {
                windows(share(WINDOWS / ROUNDS));
                trend(share(WHOLE / ROUNDS));
            }
        } else {
            trend(share(SHORT_TREND));
        }
        while (!task.over()) {
            double before = worth;
            if (RouteChainCalm.covers(task.ticks())) {
                trend(left());
            } else {
                plan(left());
            }
            if (worth >= before) {
                return;
            }
        }
    }

    private long share(double part) {
        return (long) (part * task.coreNanos);
    }

    private long left() {
        return Math.max(1L, task.coreNanos - task.spentNanos());
    }

    private void windows(long nanos) {
        RouteChainCalm.Config config = new RouteChainCalm.Config();
        config.clock = clock;
        config.nanos = nanos;
        config.quietNanos = nanos;
        config.sizes = WINDOW;
        config.seed = SEEDS_APART * seeds++;
        config.cancelled = task::over;
        PlanCalm.Result out = new RouteChainCalm(task, config).calm(keys, yaws);
        if (out.found) {
            take(out.keys, out.yaws);
        }
    }

    private void trend(long nanos) {
        RouteTrend trend = new RouteTrend(task.world, task.worlds, task.origin(), task.goal, task.rect, task::over);
        trend.clock = clock;
        trend.via(task.viaTick, task.via);
        trend.start(keys, yaws);
        RouteTrend.Result out = trend.smooth(nanos, 1);
        if (out != null) {
            take(out.keys, out.yaws);
        }
    }

    private void plan(long nanos) {
        PlanCalm.Config config = new PlanCalm.Config();
        config.clock = clock;
        config.nanos = nanos;
        config.judged = RouteStyle.ON;
        config.seed = SEEDS_APART * seeds++;
        config.viaTick = task.viaTick;
        config.via = task.via;
        config.cancelled = task::over;
        PlanCalm.Result out = PlanCalm.solve(task.world, task.worlds, task.origin(), keys, yaws, task.goal, task.rect, config);
        if (out.found) {
            take(out.keys, out.yaws);
        }
    }

    private void take(int[] nextKeys, float[] nextYaws) {
        double next = task.worth(nextKeys, nextYaws);
        if (!(next < worth) || !task.lands(nextKeys, nextYaws)) {
            return;
        }
        worth = next;
        keys = nextKeys;
        yaws = nextYaws;
        better.take(nextKeys, nextYaws);
    }
}
