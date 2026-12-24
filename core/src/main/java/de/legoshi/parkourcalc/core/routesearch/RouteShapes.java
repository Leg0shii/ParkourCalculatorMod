package de.legoshi.parkourcalc.core.routesearch;

import java.util.function.LongSupplier;

public final class RouteShapes implements RouteSmoother {

    private static final int[] WINDOW = {40};
    private static final double WINDOWS = Double.parseDouble(System.getProperty("pkc.shapes.windows", "0.12"));
    private static final double WHOLE = Double.parseDouble(System.getProperty("pkc.shapes.whole", "0.08"));
    private static final double WINDOWS_GAIN = Double.parseDouble(System.getProperty("pkc.shapes.windowsGain", "0.85"));
    private static final double WHOLE_GAIN = Double.parseDouble(System.getProperty("pkc.shapes.wholeGain", "0.97"));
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
            inTurn();
        } else {
            trend(share(SHORT_TREND));
            double before;
            do {
                before = worth;
                plan(left());
            } while (worth < before && !task.over());
        }
    }

    private void inTurn() {
        boolean pieces = true;
        int still = 0;
        while (still < 4 && !task.over()) {
            double before = worth;
            if (pieces) {
                windows(share(WINDOWS));
            } else {
                trend(share(WHOLE));
            }
            still = worth < before ? 0 : still + 1;
            if (worth > before * (pieces ? WINDOWS_GAIN : WHOLE_GAIN)) {
                pieces = !pieces;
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
