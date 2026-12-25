package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastSimulator;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.RouteCalmer;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;
import de.legoshi.parkourcalc.core.route.smooth.CalmerLength;
import de.legoshi.parkourcalc.core.route.smooth.WaveRoute;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.List;
import java.util.concurrent.locks.LockSupport;

final class RouteWave implements RouteCalmer {

    private static final long LAST_NANOS = 200_000_000L;
    private static final long LOOK_NANOS = 5_000_000L;

    private final InputRow template;
    private WaveRoute quickly;
    private int ticks;
    private CalmerLength.Result longer;

    RouteWave(InputRow template) {
        this.template = template;
    }

    WaveRoute on(FastPlayer from, FastWorld[] worlds, RouteGoal goal) {
        return new WaveRoute(worlds[0], new FastSimulator.State(from), goal, null, template).timeline(worlds);
    }

    private WaveRoute on(RouteEngine.Task task, Path path) {
        FastWorld[] worlds = task.worlds == null ? new FastWorld[]{task.world} : task.worlds;
        WaveRoute wave = on(task.origin(), worlds, task.goal).threads(1).came(path.turnBefore);
        return path.middle == null ? wave : wave.via(path.middleTick, path.middle);
    }

    List<InputRow> rows(RouteEngine.Task task, Path path) {
        return on(task, path).rows(path.keys, path.yaws);
    }

    double worth(RouteEngine.Task task, List<InputRow> rows) {
        return on(task, new Path(null, null, 0F, 0, null)).worth(rows);
    }

    @Override
    public void calm(RouteEngine.Task task, Path path, boolean quick, RouteEngine.Found calmer) {
        WaveRoute wave = on(task, path);
        List<InputRow> rows = wave.rows(path.keys, path.yaws);
        if (rows == null) return;
        double[] least = {wave.rank(rows)};
        Runnable offer = () -> {
            for (List<InputRow> choice : wave.calmChoices) {
                if (choice.size() != rows.size() || !(wave.rank(choice) < least[0])) continue;
                int[] keys = new int[choice.size()];
                float[] yaws = new float[choice.size()];
                wave.played(choice, keys, yaws);
                if (calmer.take(keys, yaws)) least[0] = wave.rank(choice);
            }
        };
        wave.onCalmed = offer;
        wave.seeksCalmerLength = path.middle == null;
        if (!quick && quickly != null && ticks == path.keys.length) wave.continues(quickly);
        Thread watch = new Thread(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                if (task.over()) {
                    wave.wrapUp(LAST_NANOS);
                    return;
                }
                LockSupport.parkNanos(LOOK_NANOS);
            }
        }, "pkc-route-calm-watch");
        watch.setDaemon(true);
        watch.start();
        try {
            if (task.over()) wave.lastNanos = LAST_NANOS;
            wave.calm(rows, quick);
            offer.run();
        } finally {
            watch.interrupt();
        }
        if (ticks != path.keys.length && path.middle == null) longer = null;
        ticks = path.keys.length;
        quickly = quick ? wave : null;
        if (wave.calmerLength != null) longer = wave.calmerLength;
    }

    @Override
    public Path longer(RouteEngine.Task task, Path path) {
        if (longer == null || longer.rows.size() <= path.keys.length) return null;
        WaveRoute wave = on(task, path);
        if (!CalmerLength.worthATick(longer.turns, wave.turns(wave.rows(path.keys, path.yaws)))) return null;
        int[] keys = new int[longer.rows.size()];
        float[] yaws = new float[longer.rows.size()];
        wave.played(longer.rows, keys, yaws);
        return path.with(keys, yaws);
    }
}
