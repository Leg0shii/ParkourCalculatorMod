package de.legoshi.parkourcalc.core.route.smooth;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.Supplier;

public final class SmootherChain implements RouteSmoother {

    private static final List<Step> SHORT = Arrays.asList(new Step(ThrustLadder::new, 0.35), new Step(RouteShapes::new, 0.45), new Step(WholeCalmSmoother::new, 0.2));
    private static final List<Step> LONG = Arrays.asList(new Step(ConvexSmoother::new, 0.3), new Step(WholeCalmSmoother::new, 0.4), new Step(RouteShapes::new, 0.3));
    private static final double GAIN = 1.0e-9;
    private static final double LEAST_SHARE = 0.02;

    private static final class Step {
        final Supplier<RouteSmoother> smoother;
        final double share;

        Step(Supplier<RouteSmoother> smoother, double share) {
            this.smoother = smoother;
            this.share = share;
        }
    }

    private static final class Best {
        int[] keys;
        float[] yaws;
        double worth;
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
                own = task.part(best.keys, best.yaws, (long) (rest * step.share / left));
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
