package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;

import java.lang.ref.SoftReference;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class StepSearch {

    private static final class Level {
        private final int back;
        private final long nanos;

        private Level(int back, double seconds) {
            this.back = back;
            this.nanos = (long) (seconds * 1.0e9);
        }
    }

    private static final Level[] LEVELS = {new Level(0, 0.06), new Level(0, 0.25), new Level(1, 0.4), new Level(0, 1.0), new Level(2, 1.5), new Level(1, 2.0), new Level(0, 4.0),
            new Level(2, 6.0), new Level(0, 12.0), new Level(1, 20.0), new Level(0, 30.0), new Level(2, 60.0)};
    static final int QUICK = 2;
    static final int MOST_LEVELS = LEVELS.length;
    private static final int LONGEST = 90;
    private static final long SWIMS = 4L;

    private final StepBoard board;
    private final StepClings clings;
    private final Map<List<Object>, SoftReference<StepTrial>> rests = new LinkedHashMap<List<Object>, SoftReference<StepTrial>>();
    private final Map<Integer, Long> took = new HashMap<Integer, Long>();
    private final Set<List<Object>> before = new HashSet<List<Object>>();
    private final Map<StepArrival, Set<List<Integer>>> dived = new IdentityHashMap<StepArrival, Set<List<Integer>>>();

    StepSearch(StepBoard board) {
        this.board = board;
        this.clings = new StepClings(board);
    }

    void search(StepArrival via, StepMap.Step step) {
        long began = StepClock.nanos();
        int slot = board.slot(step.to);
        int level;
        synchronized (board) {
            level = via.levels.getOrDefault(slot, 0);
        }
        int next = level + 1;
        try {
            next = level >= StepBoard.FIRST_PART ? part(via, step, level) : board.quick(via, step) ? hops(via, step, level) : swims(via, step, level);
        } finally {
            synchronized (board) {
                via.busy.remove(slot);
                via.levels.put(slot, next);
                step.spends(StepClock.nanos() - began);
                board.steps.respread();
                board.notifyAll();
            }
        }
    }

    private int hops(StepArrival via, StepMap.Step step, int level) {
        StepArrival from = back(via, step, level);
        if (from == null) {
            return level + 1;
        }
        int lead = via.tick - from.tick;
        List<Object> place = Arrays.<Object>asList(System.identityHashCode(from), board.slot(step.to));
        StepTrial trial;
        synchronized (board) {
            SoftReference<StepTrial> rested = rests.remove(place);
            trial = rested == null ? null : rested.get();
        }
        trial = trial == null ? hops(from, step) : trial;
        trial.run(budget(step, level), Integer.MAX_VALUE);
        if (trial.paused()) {
            rests(place, trial);
        }
        told(via, step, trial.lands() ? trial.ticks() - lead : 0, trial.possible() - lead, level == 0);
        takes(via, trial);
        if (trial.lands()) {
            return board.map.aims.contains(step.to) ? StepBoard.DONE : StepBoard.FIRST_PART;
        }
        if (level == QUICK - 1 && board.latest(step.to) < Integer.MAX_VALUE) {
            board.wantsParts(via, step);
            if (board.soonest(step.to) == Integer.MAX_VALUE) {
                board.owes(via, step);
            }
        }
        return level + 1;
    }

    private StepTrial hops(StepArrival from, StepMap.Step step) {
        return new StepTrial(board, from, step, step.to.stands() ? StepTrial.on(goal(step)) : StepTrial.holding(step.to));
    }

    int tries(StepArrival from, StepMap.Step step, int guess, int most, int level, long nanos, List<StepArrival> landings) {
        if (board.quick(from, step)) {
            StepTrial trial = hops(from, step);
            trial.run(nanos, most);
            landings.addAll(trial.landings);
            return trial.possible();
        }
        StepSwim trial = new StepSwim(board, from, step, goal(step), false);
        if (step.to.stands()) {
            trial.walks(guess, level, nanos, most);
        } else {
            trial.shorterThan(most);
            trial.grabs(guess, level, nanos, null);
        }
        landings.addAll(trial.landings);
        return trial.possible();
    }

    private void takes(StepArrival via, StepTrial trial) {
        if (trial.lands()) {
            synchronized (board) {
                took.merge(trial.step.to.group, trial.worked(), Math::min);
            }
        }
        for (StepArrival arrival : trial.landings) {
            takes(via, trial.step, arrival);
            if (!trial.step.to.stands()) {
                clings.search(arrival);
            }
        }
    }

    RouteGoal goal(StepMap.Step step) {
        return !step.to.stands() ? null : board.map.aims.contains(step.to) ? board.task.goal : board.ground.goal(step.to);
    }

    private int part(StepArrival via, StepMap.Step step, int level) {
        int part = level - StepBoard.FIRST_PART;
        if (!board.quick(via, step)) {
            return StepBoard.DONE;
        }
        StepTrial trial = new StepTrial(board, via, step, step.to.stands() ? StepTrial.on(StepGoals.half(board.ground.goal(step.to), part))
                : StepTrial.holding(step.to));
        trial.run(budget(step, 1), Integer.MAX_VALUE);
        takes(via, trial);
        return step.to.stands() ? level + 1 : StepBoard.DONE;
    }

    private int swims(StepArrival via, StepMap.Step step, int level) {
        RouteChainDive dive = step.to.stands() ? null : dive(via, step);
        StepArrival from = dive != null ? via : back(via, step, level);
        if (from == null) {
            return level + 1;
        }
        int lead = via.tick - from.tick;
        StepSwim trial = new StepSwim(board, from, step, goal(step), false);
        if (dive != null) {
            trial.dives(dive);
        } else if (step.to.stands()) {
            trial.walks(lead + step.ticks, level, SWIMS * budget(step, level), 0);
        } else {
            trial.grabs(lead + step.ticks, level, SWIMS * budget(step, level), null);
        }
        told(via, step, trial.lands() ? trial.ticks() - lead : 0, trial.possible() - lead, level == 0);
        for (StepArrival arrival : trial.landings) {
            takes(via, step, arrival);
        }
        return trial.lands() ? StepBoard.DONE : dive != null ? level : level + 1;
    }

    private void rests(List<Object> place, StepTrial trial) {
        int most = board.room.rests();
        synchronized (board) {
            rests.put(place, new SoftReference<StepTrial>(trial));
            for (Iterator<SoftReference<StepTrial>> oldest = rests.values().iterator(); rests.size() > most; ) {
                oldest.next();
                oldest.remove();
            }
        }
    }

    private StepArrival back(StepArrival via, StepMap.Step step, int level) {
        int back = LEVELS[level].back;
        if (back == 0) {
            return via;
        }
        synchronized (board) {
            StepArrival from = via.before;
            for (int i = 1; i < back && from != null && from.before != null && via.tick - from.before.tick + step.cost() <= LONGEST; i++) {
                from = from.before;
            }
            boolean fits = from != null && (from.node != board.map.start || from.before == null) && via.tick - from.tick + step.cost() <= LONGEST && from.node != step.to;
            return fits && before.add(Arrays.<Object>asList(System.identityHashCode(from), step.to.id, level, board.renewed())) ? from : null;
        }
    }

    private RouteChainDive dive(StepArrival via, StepMap.Step step) {
        int x = (int) Math.floor(step.to.x);
        int z = (int) Math.floor(step.to.z);
        RouteChainDive dive = new RouteChainDive(board.worlds.from(via.tick), via.player.copy(), x, (int) Math.floor(step.to.height), z);
        synchronized (board) {
            Set<List<Integer>> known = dived.computeIfAbsent(via, k -> new HashSet<List<Integer>>());
            return dive.possible() && known.add(Arrays.asList(x, dive.lowest(), z)) ? dive : null;
        }
    }

    private long budget(StepMap.Step step, int level) {
        synchronized (board) {
            return Math.max(LEVELS[level].nanos << board.renewed(), took.getOrDefault(step.to.group, 0L) * 3L / 2L);
        }
    }

    private void told(StepArrival via, StepMap.Step step, int ticks, int possible, boolean first) {
        synchronized (board) {
            if (ticks > 0) {
                step.lands(ticks);
            } else {
                step.misses(possible, first, via.player.motionY);
            }
        }
    }

    private boolean takes(StepArrival via, StepMap.Step step, StepArrival arrival) {
        arrival.askedFrom = via;
        arrival.asked = step;
        return board.takes(arrival);
    }
}
