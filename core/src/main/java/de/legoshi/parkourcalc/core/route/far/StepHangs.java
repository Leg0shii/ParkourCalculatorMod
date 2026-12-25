package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.near.PlanLadder;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

final class StepHangs {

    private static final long MOST_NANOS = 400_000_000L;
    private static final long MOST_WORK = 400_000L;
    private static final int LATER = 28;
    private static final int LANDINGS = 2;

    private final StepBoard board;

    StepHangs(StepBoard board) {
        this.board = board;
    }

    List<StepArrival> search(StepArrival via, StepMap.Step step, RouteGoal goal) {
        List<StepArrival> out = new ArrayList<StepArrival>();
        int most = Math.min(board.best(), via.tick + step.ticks + LATER) - 1 - via.tick;
        if (most < 1) {
            return out;
        }
        PlanLadder held = board.holding(via);
        for (PlanLadder own : board.map.map.ladders) {
            if (own.x == held.x && own.z == held.z && own.low == held.low && own.high == held.high) {
                leaves(via, own, step, goal, most, out);
            }
        }
        return out;
    }

    private void leaves(StepArrival via, PlanLadder own, StepMap.Step step, RouteGoal goal, int most, List<StepArrival> out) {
        StepClock clock = StepClock.after(MOST_NANOS);
        if (step.to.stands()) {
            new RouteTailLeave(tick -> board.worlds.at(via.tick + tick), via.player, own, board.map.place(step.to), MOST_WORK, () -> board.task.over() || clock.over())
                    .until(most).landings(LANDINGS, takes(via, step, goal, out));
        } else {
            new RouteTailCross(tick -> board.worlds.at(via.tick + tick), via.player, own, board.map.map.ladders[step.to.ladder], rungs(board.map, step.to), MOST_WORK,
                    () -> board.task.over() || clock.over()).until(most).landings(LANDINGS, takes(via, step, goal, out));
        }
    }

    static AABB rungs(RouteChainMap map, RouteChainMap.Node node) {
        PlanLadder ladder = map.map.ladders[node.ladder];
        double floor = Math.floor(node.height);
        return new AABB(new Vec3dCore(ladder.x, floor, ladder.z), new Vec3dCore(ladder.x + 1.0, floor + 1.0, ladder.z + 1.0));
    }

    private Consumer<RouteTailSpeed.Arrival> takes(StepArrival via, StepMap.Step step, RouteGoal goal, List<StepArrival> out) {
        return got -> {
            FastPlayer end = step.to.stands() ? board.worlds.lands(via, got.keys, got.yaws, goal) : board.worlds.plays(via, got.keys, got.yaws);
            boolean holds = step.to.stands() ? end != null && board.bouncesEnough(step, end) : !end.onGround && StepWorlds.climbs(end, board.worlds.at(via.tick + got.keys.length));
            if (holds) {
                out.add(new StepArrival(via, step.to, end, got.keys, got.yaws));
            }
        };
    }
}
