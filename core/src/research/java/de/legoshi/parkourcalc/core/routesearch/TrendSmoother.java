package de.legoshi.parkourcalc.core.routesearch;

final class TrendSmoother implements RouteSmoother {

    @Override
    public void smooth(Task task, Better better) {
        RouteTrend trend = new RouteTrend(task.world, task.worlds, task.origin(), task.goal, task.rect, task::over);
        trend.via(task.viaTick, task.via);
        trend.start(task.keys(), task.yaws());
        RouteTrend.Result out = trend.smooth(task.coreNanos, task.threads);
        if (out != null) better.take(out.keys, out.yaws);
    }
}
