package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.hop.HopGoal;
import de.legoshi.parkourcalc.core.route.hop.HopSearch;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.sim.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

final class StepTrial {

    private static final long AFTER_NANOS = 30_000_000L;
    private static final int NO_JUMP = 10;
    private static final long LOOK_NANOS = 500_000L;

    final StepArrival from;
    final StepMap.Step step;
    final List<StepArrival> landings = new ArrayList<StepArrival>();
    private final StepBoard board;
    private final HopSearch[] searches;
    private int ticks;
    private long until;
    private long began;
    private long used;
    private long landedAt;
    private long looks;
    private boolean ended = true;
    private boolean over;
    private double weak;
    private boolean best;
    private int asks;
    private final int kinds;
    private volatile boolean dropped;
    private volatile long spent;

    StepTrial(StepBoard board, StepArrival from, StepMap.Step step, HopGoal... goals) {
        this.board = board;
        this.from = from;
        this.step = step;
        this.kinds = goals.length;
        List<HopSearch> searches = new ArrayList<HopSearch>();
        double least = board.leastBounce(step);
        for (boolean aims : least > goals[0].rises ? new boolean[]{true, false} : new boolean[]{false}) {
            for (int waits = from.springs() ? 1 : 0; waits >= 0; waits--) {
                for (HopGoal goal : goals) {
                    FastPlayer start = from.player.copy();
                    start.jumpTicks = waits > 0 ? NO_JUMP : start.jumpTicks;
                    searches.add(new HopSearch(board.scenes, false, board.worlds.from(from.tick), start, aims ? goal.rising(least) : goal, this::stops, this::lands));
                }
            }
        }
        this.searches = searches.toArray(new HopSearch[0]);
        if (board.task.tries.least() > 0.0) {
            searches.forEach(search -> search.tells(board.task.tries, from.allKeys(), from.allYaws()));
        }
    }

    static HopGoal on(RouteGoal goal, StepLand.Node node) {
        AABB pad = goal.region();
        return HopGoal.stand(side(pad.min.x, node.region[0]), side(pad.max.x, node.region[1]), side(pad.min.z, node.region[2]), side(pad.max.z, node.region[3]), node.height);
    }

    private static double side(double wanted, double there) {
        return Double.isInfinite(wanted) ? there : wanted;
    }

    static HopGoal boost(StepLand.Node pool) {
        return HopGoal.boost((int) Math.floor(pool.x), (int) pool.height, (int) Math.floor(pool.z));
    }

    static HopGoal dip(RouteGoal goal, StepLand.Node pool) {
        AABB pad = goal.region();
        return HopGoal.dip(pad.min.x, pad.max.x, pad.min.z, pad.max.z, (int) pool.height - pool.deep, (int) pool.height);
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
        return Arrays.stream(searches).mapToInt(HopSearch::firstPossibleTick).min().getAsInt();
    }

    int proven() {
        return Arrays.stream(searches).mapToInt(HopSearch::provenTicks).min().getAsInt();
    }

    long worked() {
        return Math.max(1L, landedAt);
    }

    boolean landsBest() {
        return best;
    }

    boolean paused() {
        return !over && !dropped && !best;
    }

    long spent() {
        return spent;
    }

    void drops() {
        dropped = true;
    }

    void run(long budget, int most) {
        began = StepClock.nanos() - used;
        int latest = board.latest(step.to);
        int shorter = Math.min(most, Math.min(board.best() - (int) board.steps.sure(step.to), latest == Integer.MAX_VALUE ? latest : latest + 1) - from.tick);
        dropped = false;
        spent = used;
        board.room.enters(this);
        over = true;
        for (int i = 0; i < searches.length && !best; i++) {
            if (i % kinds > 0 && lands()) {
                continue;
            }
            asks = i;
            until = StepClock.nanos() + (began + used + budget - StepClock.nanos()) * (lands() ? kinds : 1) / (searches.length - i);
            looks = System.nanoTime();
            ended = false;
            searches[i].shorterThan(shorter);
            over &= searches[i].run(this::stops);
        }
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
        boolean enough = board.ends(step) || end.motionY >= board.leastBounce(step);
        enough &= !step.to.hangs() || board.worlds.holds(end, from.tick + keys.length);
        if (!enough && end.motionY < weak + StepMap.STRONGER) {
            return false;
        }
        landings.add(new StepArrival(from, step.to, end.copy(), keys.clone(), yaws.clone()));
        if (!enough) {
            weak = end.motionY;
            return false;
        }
        until = Math.min(until, StepClock.nanos() + AFTER_NANOS);
        ticks = ticks == 0 ? keys.length : Math.min(ticks, keys.length);
        best |= asks % kinds == 0;
        landedAt = StepClock.nanos() - began;
        return true;
    }
}
