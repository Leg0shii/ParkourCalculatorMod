package de.legoshi.parkourcalc.core.route.smooth;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.ModelReplay;
import de.legoshi.parkourcalc.core.route.model.RouteCalmer;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public final class RouteCalmed implements RouteCalmer {

    private static final double TICKS = 50.0;
    private static final long QUICK_NANOS = 1_600_000_000L;
    private static final long LAST_NANOS = 13_000_000_000L;

    private final List<Path> raws = new ArrayList<Path>();

    @Override
    public void calm(RouteEngine.Task task, Path path, boolean quick, RouteEngine.Found calmer) {
        if (quick) {
            keep(0, path);
            new RouteCalm().smooth(on(task, path, QUICK_NANOS), calmer::take);
            return;
        }
        List<Path> starts = starts(task, path);
        double[] best = {worth(task, path)};
        RouteSmoother.Better better = (keys, yaws) -> {
            synchronized (best) {
                double worth = worth(task, path.with(keys, yaws));
                if (worth >= best[0] || !calmer.take(keys, yaws)) return false;
                best[0] = worth;
                return true;
            }
        };
        AtomicInteger next = new AtomicInteger();
        Runnable lane = () -> {
            for (int at = next.getAndIncrement(); at < Math.max(starts.size(), task.threads); at = next.getAndIncrement()) {
                Path start = starts.get(at % starts.size());
                new RouteCalm(at).smooth(on(task, start, LAST_NANOS), start == path ? null : path, better);
            }
        };
        List<Thread> beside = new ArrayList<Thread>();
        while (beside.size() + 1 < task.threads) beside.add(task.beside(lane));
        lane.run();
        try {
            for (Thread thread : beside) thread.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public void also(Path path) {
        keep(raws.size(), path);
    }

    private synchronized void keep(int at, Path path) {
        raws.removeIf(way -> way.keys.length != path.keys.length);
        raws.add(Math.min(at, raws.size()), path);
    }

    private synchronized List<Path> starts(RouteEngine.Task task, Path path) {
        List<Path> out = new ArrayList<Path>();
        for (Path way : raws) {
            if (way.keys.length == path.keys.length && on(task, way, 0L).lands(way.keys, way.yaws)) out.add(way);
        }
        return out.isEmpty() ? Collections.singletonList(path) : out;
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
