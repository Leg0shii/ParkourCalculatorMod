package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.hop.HopGoal;
import de.legoshi.parkourcalc.core.route.hop.HopSearch;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.near.PlanLadder;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.List;

final class StepTrial {

    static final double[][] SPOTS = {{0.5, 0.5}, {0.25, 0.5}, {0.5, 0.25}, {0.75, 0.5}, {0.5, 0.75}};
    private static final long AFTER_NANOS = 30_000_000L;

    final StepArrival from;
    final StepMap.Step step;
    final List<StepArrival> landings = new ArrayList<StepArrival>();
    private final StepBoard board;
    private final HopSearch search;
    private int ticks;
    private long until;
    private long began;
    private long used;
    private long landedAt;
    private boolean over;

    StepTrial(StepBoard board, StepArrival from, StepMap.Step step, HopGoal goal) {
        this.board = board;
        this.from = from;
        this.step = step;
        this.search = new HopSearch(board.worlds.from(from.tick), from.player.copy(), goal, this::stops, this::lands);
    }

    static HopGoal on(RouteGoal goal) {
        AABB pad = goal.region();
        return HopGoal.stand(pad.min.x, pad.max.x, pad.min.z, pad.max.z, pad.min.y);
    }

    static HopGoal holding(PlanLadder ladder, double height) {
        return HopGoal.ladder(ladder.x, (int) Math.floor(height), ladder.z);
    }

    boolean lands() {
        return ticks > 0;
    }

    int ticks() {
        return ticks;
    }

    int possible() {
        return search.firstPossibleTick();
    }

    long worked() {
        return Math.max(1L, landedAt);
    }

    boolean paused() {
        return !over && !lands();
    }

    void run(long budget) {
        began = StepClock.nanos() - used;
        until = StepClock.nanos() + budget;
        int latest = board.latest(step.to);
        search.shorterThan(Math.min(board.best(), latest == Integer.MAX_VALUE ? latest : latest + 1) - from.tick);
        over = search.run(this::stops);
        used = StepClock.nanos() - began;
    }

    private boolean stops() {
        return StepClock.nanos() > until || board.task.over();
    }

    private boolean lands(int[] keys, float[] yaws, FastPlayer end) {
        if (step.to.stands() && !board.bouncesEnough(step, end)) {
            return false;
        }
        until = Math.min(until, StepClock.nanos() + AFTER_NANOS);
        ticks = keys.length;
        landedAt = StepClock.nanos() - began;
        landings.add(new StepArrival(from, step.to, end.copy(), keys.clone(), yaws.clone()));
        return true;
    }
}
