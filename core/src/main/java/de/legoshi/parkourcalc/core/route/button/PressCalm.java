package de.legoshi.parkourcalc.core.route.button;

import de.legoshi.parkourcalc.core.route.model.FacingTurn;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.GoalReach;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;
import de.legoshi.parkourcalc.core.route.smooth.RouteCalm;
import de.legoshi.parkourcalc.core.route.smooth.RouteSmoother;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.function.Consumer;

final class PressCalm {

    private static final int ROUNDS = 3;
    private static final double NANOS_PER_TICK = 5.0e7;
    private static final double EDGE = 0.2;
    private static final double SCAN = 1.0;

    private PressCalm() {
    }

    static void calm(RouteEngine.Task task, FastWorld[] plain, PressWay found, Consumer<PressWay> calmer) {
        FastPlayer origin = task.origin();
        AABB r = task.goal.region();
        PressWay[] best = {found};
        for (int round = 0; round < ROUNDS && !task.over(); round++) {
            PressWay from = best[0];
            FastWorld[] worlds = from.over(plain, 0);
            RouteSmoother.Task way = new RouteSmoother.Task(worlds[0], worlds, origin, GoalReach.of(task.goal), new double[]{r.min.x, r.max.x, r.min.z, r.max.z}, 0, null,
                    from.keys, from.yaws, 1, (long) (NANOS_PER_TICK * from.keys.length), task::over);
            new RouteCalm().smooth(way.looking(looks(origin, worlds, from), (states, yaws) -> from.sees(states, yaws)), (keys, yaws) -> {
                PressWay next = from.turned(PressLook.play(worlds, origin, keys, yaws), keys, yaws);
                if (next != null) {
                    best[0] = next;
                    calmer.accept(next);
                }
            });
        }
    }

    private static double[][] looks(FastPlayer origin, FastWorld[] worlds, PressWay way) {
        FastPlayer[] states = PressLook.play(worlds, origin, way.keys, way.yaws);
        double[][] out = new double[way.keys.length][];
        for (PressWay.Press p : way.done) {
            double[] seen = PressLook.seen(p.seen, states[p.click], p.blocks.button);
            for (int t = Math.max(0, p.click - 1); t <= p.click; t++) {
                double low = way.yaws[t];
                double high = low;
                for (double to : seen) {
                    double by = FacingTurn.least(to - way.yaws[t]);
                    low = by < 0.0 && joined(seen, to, way.yaws[t]) ? Math.min(low, way.yaws[t] + by + EDGE) : low;
                    high = by > 0.0 && joined(seen, to, way.yaws[t]) ? Math.max(high, way.yaws[t] + by - EDGE) : high;
                }
                out[t] = new double[]{low, high};
            }
        }
        return out;
    }

    private static boolean joined(double[] seen, double to, double yaw) {
        int between = 0;
        for (double other : seen) {
            double by = FacingTurn.least(other - yaw);
            double all = FacingTurn.least(to - yaw);
            between += by * all >= 0.0 && Math.abs(by) <= Math.abs(all) ? 1 : 0;
        }
        return between + 1 >= Math.abs(FacingTurn.least(to - yaw)) / SCAN;
    }
}
