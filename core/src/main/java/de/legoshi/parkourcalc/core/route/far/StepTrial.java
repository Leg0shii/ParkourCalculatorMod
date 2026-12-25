package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.hop.HopGoal;
import de.legoshi.parkourcalc.core.route.hop.HopSearch;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.List;

final class StepTrial {

    private static final long AFTER_NANOS = 30_000_000L;
    private static final long LOOK_NANOS = 500_000L;

    final StepArrival from;
    final StepMap.Step step;
    final List<StepArrival> landings = new ArrayList<StepArrival>();
    private final StepBoard board;
    private final HopSearch search;
    double springs = Double.NEGATIVE_INFINITY;
    private int ticks;
    private long until;
    private long began;
    private long used;
    private long landedAt;
    private long looks;
    private boolean ended = true;
    private boolean over;
    private volatile boolean dropped;
    private volatile long spent;

    StepTrial(StepBoard board, StepArrival from, StepMap.Step step, HopGoal goal) {
        this.board = board;
        this.from = from;
        this.step = step;
        this.search = new HopSearch(board.scenes, board.worlds.from(from.tick), from.player.copy(), goal, this::stops, this::lands);
    }

    static HopGoal on(RouteGoal goal, StepLand.Node node) {
        AABB pad = goal.region();
        return HopGoal.stand(side(pad.min.x, node.region[0]), side(pad.max.x, node.region[1]), side(pad.min.z, node.region[2]), side(pad.max.z, node.region[3]), node.height);
    }

    private static double side(double wanted, double there) {
        return Double.isInfinite(wanted) ? there : wanted;
    }

    static HopGoal holding(StepLand.Node rung) {
        return HopGoal.ladder((int) Math.floor(rung.x), (int) rung.height, (int) Math.floor(rung.z));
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
        return !over && !dropped && !lands();
    }

    long spent() {
        return spent;
    }

    void drops() {
        dropped = true;
    }

    void run(long budget, int most) {
        began = StepClock.nanos() - used;
        until = StepClock.nanos() + budget;
        looks = System.nanoTime();
        ended = false;
        int latest = board.latest(step.to);
        search.shorterThan(Math.min(most, Math.min(board.best(), latest == Integer.MAX_VALUE ? latest : latest + 1) - from.tick));
        dropped = false;
        spent = used;
        board.room.enters(this);
        over = search.run(this::stops);
        board.room.leaves();
        used = StepClock.nanos() - began;
    }

    private boolean stops() {
        if (!ended && System.nanoTime() - looks >= 0L) {
            long now = StepClock.nanos();
            spent = now - began;
            ended = now > until;
            looks = System.nanoTime() + LOOK_NANOS;
            board.room.looks();
        }
        return ended || dropped || board.task.over();
    }

    private boolean lands(int[] keys, float[] yaws, FastPlayer end) {
        if (!board.ends(step) && (end.motionY < springs || !board.bouncesEnough(step, end))) {
            return false;
        }
        until = Math.min(until, StepClock.nanos() + AFTER_NANOS);
        ticks = keys.length;
        landedAt = StepClock.nanos() - began;
        landings.add(new StepArrival(from, step.to, end.copy(), keys.clone(), yaws.clone()));
        return true;
    }
}
