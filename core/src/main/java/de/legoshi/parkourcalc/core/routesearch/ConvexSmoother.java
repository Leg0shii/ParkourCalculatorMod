package de.legoshi.parkourcalc.core.routesearch;

public final class ConvexSmoother implements RouteSmoother {

    @Override
    public void smooth(Task task, Better better) {
        ConvexCalm.calm(task.world, task.worlds, task.origin(), task.goal, task.rect, task.viaTick, task.via, task.keys(), task.yaws(),
            task.coreNanos, task::spentNanos, task::over, better);
    }
}
