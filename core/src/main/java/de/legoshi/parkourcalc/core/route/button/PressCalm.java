package de.legoshi.parkourcalc.core.route.button;

import de.legoshi.parkourcalc.core.route.model.FacingTurn;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;
import de.legoshi.parkourcalc.core.route.smooth.RouteCalm;
import de.legoshi.parkourcalc.core.route.smooth.RouteSmoother;

import java.util.function.Predicate;

final class PressCalm {

    private static final double EDGE = 0.2;
    private static final double GAP = 1.5;
    private static final double STEP = 0.02;
    private static final int REACH = 60;

    private PressCalm() {
    }

    static void calm(RouteEngine.Task task, FastWorld[] plain, PressWay found, long nanos, Predicate<PressWay> calmer) {
        FastPlayer origin = task.origin();
        FastWorld[] worlds = found.over(plain, 0);
        double[][] looks = new double[found.keys.length][];
        FastPlayer[] states = PressLook.play(worlds, origin, found.keys, found.yaws);
        aim(looks, found, states, found.yaws);
        PressWay.Press tight = null;
        double[] via = null;
        for (PressWay.Press p : found.done) {
            double[] spot = spot(p, states[p.click]);
            if (via == null || size(spot) < size(via)) {
                tight = p;
                via = spot;
            }
        }
        RouteSmoother.Task way = new RouteSmoother.Task(worlds[0], worlds, origin, task.goal, tight.click, via,
                found.keys, found.yaws, nanos * found.keys.length, task::over);
        new RouteCalm().smooth(way.looking(looks, (played, yaws) -> found.sees(played, yaws) || aim(looks, found, played, yaws)),
                (keys, yaws) -> {
                    FastPlayer[] played = PressLook.play(worlds, origin, keys, yaws);
                    return PressWay.isClear(worlds, played, found.done) && calmer.test(found.turned(played, keys, yaws));
                });
    }

    static double worth(RouteEngine.Task task, FastWorld[] plain, PressWay way) {
        FastWorld[] worlds = way.over(plain, 0);
        return new RouteSmoother.Task(worlds[0], worlds, task.origin(), task.goal, 0, null, way.keys, way.yaws, 0L, task::over).worth(way.keys, way.yaws);
    }

    private static boolean aim(double[][] looks, PressWay way, FastPlayer[] states, float[] yaws) {
        for (PressWay.Press p : way.done) {
            double[] seen = PressLook.seen(p.seen, states[p.click], p.blocks.button);
            for (int t = Math.max(0, p.click - 1); t <= p.click && seen.length > 0; t++) {
                looks[t] = around(seen, yaws[t]);
            }
        }
        return false;
    }

    private static double[] spot(PressWay.Press p, FastPlayer from) {
        double[] out = {from.posX, from.posX, from.posZ, from.posZ};
        Movement189 movement = Movement189.on(p.seen);
        FastPlayer at = from.copy();
        for (int side = 0; side < 4; side++) {
            for (int i = 1; i <= REACH; i++) {
                double off = (side % 2 == 0 ? -i : i) * STEP;
                movement.setPosition(at, from.posX + (side < 2 ? off : 0.0), from.posY, from.posZ + (side < 2 ? 0.0 : off));
                if (PressLook.seen(p.seen, at, p.blocks.button).length == 0) {
                    break;
                }
                out[side] = side < 2 ? at.posX : at.posZ;
            }
        }
        return out;
    }

    private static double size(double[] box) {
        return Math.min(box[1] - box[0], box[3] - box[2]);
    }

    private static double[] around(double[] seen, double yaw) {
        int low = 0;
        for (int i = 1; i < seen.length; i++) {
            low = Math.abs(FacingTurn.least(seen[i] - yaw)) < Math.abs(FacingTurn.least(seen[low] - yaw)) ? i : low;
        }
        int high = low;
        while (low > 0 && seen[low] - seen[low - 1] < GAP) {
            low--;
        }
        while (high + 1 < seen.length && seen[high + 1] - seen[high] < GAP) {
            high++;
        }
        double edge = high > low ? EDGE : 0.0;
        return new double[]{seen[low] + edge, seen[high] - edge};
    }
}
