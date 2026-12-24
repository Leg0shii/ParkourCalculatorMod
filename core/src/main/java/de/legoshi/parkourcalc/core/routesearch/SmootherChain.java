package de.legoshi.parkourcalc.core.routesearch;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.Supplier;

public final class SmootherChain implements RouteSmoother {

    private static final List<Step> SHORT = steps(System.getProperty("pkc.route.chainShort", "RouteShapes:0.6,WholeCalmSmoother:0.2,ConvexSmoother:0.2"));
    private static final List<Step> LONG = steps(System.getProperty("pkc.route.chainLong", "WholeCalmSmoother:0.5,ConvexSmoother:0.25,RouteShapes:0.25"));
    private static final double GAIN = 1.0e-9;
    private static final double LEAST_SHARE = 0.02;

    private static final class Step {
        final Supplier<RouteSmoother> smoother;
        final double share;
        final boolean raw;

        Step(Supplier<RouteSmoother> smoother, double share, boolean raw) {
            this.smoother = smoother;
            this.share = share;
            this.raw = raw;
        }
    }

    private static final class Best {
        int[] keys;
        float[] yaws;
        double worth;
    }

    private static List<Step> steps(String text) {
        List<Step> out = new ArrayList<Step>();
        for (String part : text.split(",")) {
            String[] own = part.trim().split(":");
            boolean raw = own[0].startsWith("*");
            out.add(new Step(RouteParts.named(raw ? own[0].substring(1) : own[0], RouteSmoother.class), Double.parseDouble(own[1]), raw));
        }
        return out;
    }

    @Override
    public void smooth(Task task, Better better) {
        List<Step> steps = RouteChainCalm.covers(task.ticks()) ? LONG : SHORT;
        final Best best = new Best();
        best.keys = task.keys();
        best.yaws = task.yaws();
        best.worth = rank(task, best.keys, best.yaws);
        double left = 0.0;
        for (Step step : steps) left += step.share;
        for (Step step : steps) {
            long rest = task.coreNanos - task.spentNanos();
            if (task.over() || rest < LEAST_SHARE * task.coreNanos) return;
            Task own;
            synchronized (best) {
                own = task.part(step.raw ? task.keys() : best.keys, step.raw ? task.yaws() : best.yaws, (long) (rest * step.share / left));
            }
            left -= step.share;
            try {
                step.smoother.get().smooth(own, (keys, yaws) -> {
                    if (keys == null || yaws == null || keys.length != task.ticks() || yaws.length != keys.length || !task.lands(keys, yaws)) return;
                    double worth = rank(task, keys, yaws);
                    synchronized (best) {
                        if (!(worth < best.worth - GAIN)) return;
                        best.keys = keys.clone();
                        best.yaws = yaws.clone();
                        best.worth = worth;
                    }
                    better.take(keys, yaws);
                });
            } catch (CancellationException e) {
                throw e;
            } catch (RuntimeException e) {
                if (task.over()) return;
            }
        }
    }

    private static double rank(Task task, int[] keys, float[] yaws) {
        return task.worth(keys, yaws) + RouteStill.extra(task.origin().yaw, yaws);
    }
}
