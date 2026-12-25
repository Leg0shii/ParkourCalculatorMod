package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.model.FastMovement;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.near.PlanLadder;
import de.legoshi.parkourcalc.core.route.near.PlanSearch;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;

final class StepTrial {

    static final double[][] SPOTS = {{0.5, 0.5}, {0.25, 0.5}, {0.5, 0.25}, {0.75, 0.5}, {0.5, 0.75}};
    private static final long PREPARES_NANOS = 2_000_000_000L;
    private static final int QUICK_LEVELS = 2;
    private static final long LOOK_NANOS = 2_000_000L;
    private static final long AFTER_NANOS = 100_000_000L;
    private static final long REST_NANOS = 400_000_000L;
    private static final int HOPELESS = 8;
    private static final long DIVE_NANOS = 3_000_000_000L;
    private static final long DIVE_AFTER_NANOS = 200_000_000L;
    private static final int DIVE_LATER = 3;
    private static final int UNSNEAKS = 2;

    final StepArrival from;
    final StepMap.Step step;
    final List<StepArrival> landings = new ArrayList<StepArrival>();
    private final StepBoard board;
    private final RouteGoal goal;
    private final boolean resumes;
    private final int latest;
    private PlanSearch search;
    private int guess;
    private int level;
    private int ticks;
    private int most;
    private int possible = -1;
    private long budget;
    private long until;
    private long began;
    private long used;
    private long ready;
    private long landedAt;
    private long lookedAt;
    private volatile boolean over;
    private volatile boolean dropped;
    private volatile long spent;

    StepTrial(StepBoard board, StepArrival from, StepMap.Step step, RouteGoal goal, boolean resumes) {
        this.board = board;
        this.from = from;
        this.step = step;
        this.goal = goal;
        this.resumes = resumes;
        this.latest = board.latest(step.to);
    }

    boolean lands() {
        return ticks > 0;
    }

    int ticks() {
        return ticks;
    }

    int possible() {
        return possible;
    }

    long worked() {
        return Math.max(1L, landedAt - ready);
    }

    boolean paused() {
        return resumes && search != null && !lands() && !over && most == 0 && !search.idle();
    }

    long spent() {
        return spent;
    }

    void drops() {
        dropped = true;
    }

    void lighten() {
        search.lighten();
    }

    void walks(int guess, int level, long budget, int most) {
        starts(guess, level, budget);
        this.most = most;
        if (search == null) {
            PlanSearch.Config config = config();
            config.pauses = resumes;
            config.onRoute = this::lands;
            if (!board.ends(step) && board.map.map.surfaces[step.to.surface].bouncy) {
                config.accepts = (keys, yaws) -> bounces(board.worlds.lands(from, keys, yaws, goal));
            }
            search = new PlanSearch(board.worlds.at(from.tick), board.worlds.later(from.tick), from.player.copy(), goal, config);
        }
        if (most > 0) {
            search.shorterThan(most);
        }
        if (latest < Integer.MAX_VALUE) {
            search.shorterThan(Math.max(1, latest - from.tick + 1));
        }
        if (resumes) {
            search.slice(Long.MAX_VALUE / 4);
        } else {
            search.run();
        }
        board.room.leaves();
        possible = search.firstPossibleTick();
        used = StepClock.nanos() - began;
    }

    void shorterThan(int most) {
        this.most = most;
    }

    void grabs(int guess, int level, long budget, double[] spot) {
        starts(guess, level, budget);
        PlanLadder ladder = board.map.map.ladders[step.to.ladder];
        double floor = from.player.onGround ? from.player.posY : Double.NaN;
        RouteChainGrab whole = new RouteChainGrab(board.worlds.from(from.tick), ladder.x, (int) Math.floor(step.to.height), ladder.z, floor, spot);
        Deque<RouteChainGrab> plates = new ArrayDeque<RouteChainGrab>();
        plates.add(whole);
        if (spot == null && from.player.onGround && whole.lower() != null) {
            plates.add(whole.lower());
        }
        while (!plates.isEmpty() && !lands() && !board.task.over()) {
            starts(guess, level, budget / plates.size());
            RouteChainGrab plate = plates.poll();
            search = null;
            search = plate.search(from.player.copy(), guess, false, this::stops, new RouteChainGrab.Caught() {
                @Override
                public void at(FastPlayer player, int[] keys, float[] yaws) {
                }

                @Override
                public void held(FastPlayer player, int[] keys, float[] yaws) {
                    if (from.tick + keys.length <= latest && (most == 0 || keys.length < most) && (!lands() || keys.length < ticks)) {
                        gains(player, keys, yaws);
                        search.shorterThan(keys.length);
                    }
                }
            });
            if (latest < Integer.MAX_VALUE) {
                search.shorterThan(Math.max(1, latest - from.tick + 1));
            }
            if (most > 0) {
                search.shorterThan(most);
            }
            search.run();
            int first = search.firstPossibleTick();
            possible = possible < 0 ? first : Math.min(possible, first);
            RouteChainGrab narrower = over ? null : plate.narrower();
            if (narrower != null) {
                plates.addFirst(narrower);
            }
        }
        board.room.leaves();
    }

    void dives(RouteChainDive dive) {
        starts(0, 0, DIVE_NANOS);
        dive.search(() -> {
            long now = StepClock.nanos() - began;
            return board.task.over() || (lands() ? now - landedAt > DIVE_AFTER_NANOS : now > DIVE_NANOS);
        }, new RouteChainGrab.Caught() {
            @Override
            public void at(FastPlayer player, int[] keys, float[] yaws) {
            }

            @Override
            public void held(FastPlayer player, int[] keys, float[] yaws) {
                RouteChainMap.Node node = board.ground.under(player, board.worlds.at(from.tick + keys.length));
                if (node != null && from.tick + keys.length <= latest && (!lands() || keys.length < ticks + DIVE_LATER)) {
                    int before = ticks;
                    gains(node, player, keys, yaws);
                    ticks = before == 0 ? ticks : Math.min(before, ticks);
                }
            }
        });
        board.room.leaves();
    }

    private void starts(int guess, int level, long budget) {
        this.guess = guess;
        this.level = level;
        this.budget = budget;
        this.until = used > 0L ? used + budget : 0L;
        this.began = StepClock.nanos() - used;
        this.lookedAt = 0L;
        this.over = false;
        this.dropped = false;
        this.spent = used;
        board.room.enters(this);
        this.ready = used > 0L ? ready : 0L;
    }

    private PlanSearch.Config config() {
        PlanSearch.Config out = new PlanSearch.Config();
        out.solo = true;
        out.cancelled = this::stops;
        return out;
    }

    private boolean stops() {
        if (over || search == null) {
            return over;
        }
        long wall = System.nanoTime();
        if (wall - lookedAt < LOOK_NANOS) {
            return false;
        }
        lookedAt = wall;
        long now = StepClock.nanos() - began;
        int first = search.firstPossibleTick();
        if (first == -1 && !lands()) {
            ready = Math.min(level < QUICK_LEVELS ? PREPARES_NANOS / 4 : PREPARES_NANOS, now);
        }
        spent = now;
        board.room.looks();
        if (board.task.over() || dropped) {
            over = true;
        } else if (lands()) {
            over = now - landedAt > AFTER_NANOS + landedAt / 2;
        } else {
            long ends = until > 0L ? until : ready + budget;
            if (first > guess + HOPELESS * (1 + level) || now > ends) {
                over = !resumes || now > ends + Math.max(REST_NANOS, budget / 2);
                if (!over) {
                    search.rest();
                }
            }
        }
        return over;
    }

    private void lands(int[] keys, float[] yaws) {
        if (lands() && keys.length >= ticks || most > 0 && keys.length >= most || from.tick + keys.length > latest) {
            return;
        }
        FastPlayer end = board.worlds.lands(from, keys, yaws, goal);
        if (!bounces(end)) {
            return;
        }
        gains(end, keys, yaws);
        unsneaks(keys, yaws);
        search.shorterThan(keys.length);
    }

    private boolean bounces(FastPlayer end) {
        return end != null && board.bouncesEnough(step, end);
    }

    private void unsneaks(int[] keys, float[] yaws) {
        int[] free = keys.clone();
        for (int i = Math.max(0, free.length - UNSNEAKS); i < free.length; i++) {
            free[i] &= ~FastMovement.SNEAK;
        }
        if (!Arrays.equals(free, keys) && !board.ends(step)) {
            FastPlayer end = board.worlds.lands(from, free, yaws, goal);
            if (end != null) {
                landings.add(new StepArrival(from, step.to, end, free, yaws.clone()));
            }
        }
    }

    private void gains(FastPlayer end, int[] keys, float[] yaws) {
        gains(step.to, end, keys, yaws);
    }

    private void gains(RouteChainMap.Node node, FastPlayer end, int[] keys, float[] yaws) {
        ticks = keys.length;
        landedAt = StepClock.nanos() - began;
        landings.add(new StepArrival(from, node, end.copy(), keys.clone(), yaws.clone()));
    }
}
