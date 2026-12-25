package de.legoshi.parkourcalc.core.route.smooth;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.ModelReplay;
import de.legoshi.parkourcalc.core.route.model.RouteCalmer;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;

import java.util.function.BooleanSupplier;

public final class RouteCalmed implements RouteCalmer {

    private static final double TICKS = 50.0;
    private static final long QUICK_NANOS = 1_600_000_000L;
    private static final long LAST_NANOS = 13_000_000_000L;
    private static final long LONGER_NANOS = 3_000_000_000L;
    private static final double SAME = 1.0e-3;
    private static final double WORTH_A_TICK = 0.75;

    @Override
    public void calm(RouteEngine.Task task, Path path, boolean quick, RouteEngine.Found calmer) {
        new RouteCalm().smooth(on(task, path, quick ? QUICK_NANOS : LAST_NANOS), calmer::take);
    }

    @Override
    public Path longer(RouteEngine.Task task, Path path) {
        Path[] out = {null};
        new RouteCalm().longer(on(task, path, LONGER_NANOS), WORTH_A_TICK, (keys, yaws) -> {
            out[0] = path.with(keys, yaws);
            return true;
        });
        return out[0];
    }

    public static void even(FastWorld[] worlds, FastPlayer from, int[] keys, float[] yaws, long nanos, BooleanSupplier stopped, RouteEngine.Found calmer) {
        double[] rect = new double[4];
        ModelReplay.replay(worlds[0], worlds, from, keys, yaws, end -> {
            rect[0] = end.posX - SAME;
            rect[1] = end.posX + SAME;
            rect[2] = end.posZ - SAME;
            rect[3] = end.posZ + SAME;
            return true;
        });
        new RouteCalm().smooth(new RouteSmoother.Task(worlds[0], worlds, from, p -> RouteSmoother.Task.within(p, rect), rect, 0, null, keys, yaws, 1, nanos, stopped), calmer::take);
    }

    public static double worth(RouteEngine.Task task, Path path) {
        return on(task, path, 0L).worth(path.keys, path.yaws);
    }

    private static RouteSmoother.Task on(RouteEngine.Task task, Path path, long nanos) {
        int[] keys = path.keys.clone();
        FastPlayer origin = task.origin();
        origin.turnRate = path.turnBefore;
        FastWorld[] worlds = task.worlds;
        ModelReplay.dropIdleJumps(task.world, worlds, origin, keys, path.yaws);
        double[] via = path.middle == null ? null : RouteSmoother.Task.rect(path.middle, origin);
        return new RouteSmoother.Task(task.world, worlds, origin, task.goal, path.middleTick, via, keys, path.yaws,
                (long) (nanos * Math.max(1.0, keys.length / TICKS)), task::over);
    }
}
