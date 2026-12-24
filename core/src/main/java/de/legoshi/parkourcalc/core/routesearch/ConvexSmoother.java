package de.legoshi.parkourcalc.core.routesearch;

public final class ConvexSmoother implements RouteSmoother {

    private static final boolean WINDOWS = Boolean.parseBoolean(System.getProperty("pkc.convex.windows", "true"));

    @Override
    public void smooth(Task task, Better better) {
        if (WINDOWS || RouteChainCalm.covers(task.ticks())) {
            ConvexWindow.calm(task, better);
            return;
        }
        ConvexCalm.calm(task.world, task.worlds, task.origin(), task.goal, task.rect, task.viaTick, task.via, task.keys(), task.yaws(),
            task.coreNanos, task::spentNanos, task::over, better);
    }
}
