package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.near.PlanLadder;

import java.lang.ref.SoftReference;
import java.util.Arrays;
import java.util.Collections;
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

    private static final Level[] LEVELS = {new Level(0, 0.3), new Level(0, 0.7), new Level(1, 1.5), new Level(0, 3.0), new Level(2, 4.0), new Level(0, 8.0), new Level(1, 8.0),
            new Level(0, 30.0), new Level(2, 60.0)};
    private static final Level[] AFTER_EXACT = {new Level(1, 1.5), new Level(0, 0.7), new Level(2, 4.0), new Level(0, 3.0), new Level(1, 8.0), new Level(0, 8.0), new Level(2, 16.0),
            new Level(0, 30.0), new Level(2, 60.0)};
    static final int QUICK = 2;
    private static final int EXACT_AGAIN = 3;
    static final int MOST_LEVELS = QUICK + LEVELS.length;
    private static final int LONGEST = 90;
    private static final int CLOSE = 3;

    private final StepBoard board;
    private final StepJoint joint;
    private final StepClings clings;
    private final StepHangs hangs;
    private final Map<List<Object>, SoftReference<StepTrial>> rests = new LinkedHashMap<List<Object>, SoftReference<StepTrial>>();
    private final Map<Long, Long> took = new HashMap<Long, Long>();
    private final Set<List<Object>> before = new HashSet<List<Object>>();
    private final Map<StepArrival, Set<List<Integer>>> dived = new IdentityHashMap<StepArrival, Set<List<Integer>>>();

    StepSearch(StepBoard board) {
        this.board = board;
        this.joint = new StepJoint(board);
        this.clings = new StepClings(board);
        this.hangs = new StepHangs(board);
    }

    void search(StepArrival via, StepMap.Step step) {
        long began = StepClock.nanos();
        int slot = board.slot(step);
        int level;
        synchronized (board) {
            level = via.levels.getOrDefault(slot, 0);
        }
        boolean quick = level < QUICK && board.quick(via, step);
        level = level < QUICK && !quick ? QUICK : level;
        if (level >= QUICK && level < MOST_LEVELS) {
            synchronized (board) {
                level = step.deeper(level);
            }
        }
        int next = level + 1;
        try {
            next = quick ? quickly(via, step, level) : level >= StepBoard.FIRST_PART ? part(via, step, level) : step.to.stands() ? walks(via, step, level - QUICK) : climbs(via, step, level - QUICK);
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

    private int quickly(StepArrival via, StepMap.Step step, int round) {
        int slot = board.slot(step);
        StepJoint.Landings all = exactly(via, step, round);
        if (lands(via, step, all) > 0) {
            if (!step.to.stands()) {
                all.arrivals.forEach(clings::search);
                return StepBoard.FIRST_PART;
            }
            return QUICK;
        }
        if (all.nearly()) {
            via.nearly.add(slot);
        }
        if (all.nearly() || board.latest(step.to) < Integer.MAX_VALUE) {
            board.wantsParts(via, step);
        }
        return all.nearly() ? round + 1 : QUICK;
    }

    private int lands(StepArrival via, StepMap.Step step, StepJoint.Landings all) {
        if (all.arrivals.isEmpty()) {
            return 0;
        }
        int soonest = Integer.MAX_VALUE;
        for (StepArrival arrival : all.arrivals) {
            soonest = Math.min(soonest, arrival.tick);
            takes(via, step, arrival);
        }
        int ticks = Math.max(1, soonest - via.tick);
        via.known.put(board.slot(step), ticks);
        synchronized (board) {
            step.lands(ticks);
        }
        return ticks;
    }

    StepJoint.Landings exactly(StepArrival via, StepMap.Step step, int round) {
        if (board.holding(via) != null) {
            return StepJoint.Landings.of(hangs.search(via, step, goal(step)));
        }
        return step.to.stands() ? joint.search(via, step, goal(step), round) : joint.catches(via, step, round);
    }

    RouteGoal goal(StepMap.Step step) {
        return !step.to.stands() ? null : board.ends(step) ? board.task.goal : board.ground.goal(step.to);
    }

    private int part(StepArrival via, StepMap.Step step, int level) {
        int part = level - StepBoard.FIRST_PART;
        StepTrial trial;
        if (step.to.stands()) {
            RouteGoal half = StepGoals.half(board.ground.goal(step.to), part);
            boolean lands = false;
            for (StepArrival arrival : joint.part(via, step, half).arrivals) {
                lands |= takes(via, step, arrival);
            }
            if (lands) {
                return level + 1;
            }
            trial = new StepTrial(board, via, step, half, false);
            trial.walks(step.ticks, 0, budget(via, step, 0), 0);
        } else {
            trial = new StepTrial(board, via, step, null, false);
            trial.grabs(step.ticks, 0, budget(via, step, 0), StepTrial.SPOTS[part]);
        }
        learns(trial);
        takes(via, trial);
        if (!step.to.stands()) {
            holds(trial);
        }
        return level + 1;
    }

    private int climbs(StepArrival via, StepMap.Step step, int level) {
        RouteChainDive dive = dive(via, step);
        if (dive != null) {
            StepTrial trial = new StepTrial(board, via, step, null, false);
            trial.dives(dive);
            told(via, step, trial, 0, 0);
            takes(via, trial);
            return trial.lands() ? after(step, trial, 0, level) : QUICK + level;
        }
        StepArrival from = back(via, step, level);
        if (from == null) {
            return QUICK + level + 1;
        }
        int lead = via.tick - from.tick;
        StepTrial trial = new StepTrial(board, from, step, null, false);
        trial.grabs(lead + step.ticks, level, budget(via, step, level), null);
        told(via, step, trial, lead, level);
        learns(trial);
        takes(via, trial);
        holds(trial);
        return after(step, trial, lead, level);
    }

    private int walks(StepArrival via, StepMap.Step step, int level) {
        StepArrival from = back(via, step, level);
        if (from == null) {
            return QUICK + level + 1;
        }
        boolean aim = board.ends(step);
        RouteGoal goal = goal(step);
        int slot = board.slot(step);
        int lead = via.tick - from.tick;
        int known = from == via ? via.known.getOrDefault(slot, 0) : 0;
        if (known == 0 && from == via && level == EXACT_AGAIN && via.nearly.contains(slot)) {
            known = lands(via, step, joint.search(via, step, goal, QUICK));
        }
        List<Object> place = Arrays.<Object>asList(System.identityHashCode(from), board.slot(step));
        StepTrial trial;
        synchronized (board) {
            SoftReference<StepTrial> rested = rests.remove(place);
            trial = rested == null ? null : rested.get();
        }
        if (trial == null || known > 0) {
            trial = new StepTrial(board, from, step, goal, true);
        }
        trial.walks(lead + step.ticks, level, budget(via, step, level), known);
        if (trial.paused()) {
            trial.lighten();
            rests(place, trial);
        }
        if (known > 0 && !trial.lands()) {
            return aim ? StepBoard.DONE : StepBoard.FIRST_PART;
        }
        told(via, step, trial, lead, level);
        learns(trial);
        takes(via, trial);
        return after(step, trial, lead, level);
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

    private int after(StepMap.Step step, StepTrial trial, int lead, int level) {
        boolean close = trial.lands() && trial.ticks() - lead <= Math.max(step.ticks + CLOSE, trial.possible() - lead + 1);
        if (!close && !(trial.lands() && level > 0)) {
            return QUICK + level + 1;
        }
        return board.ends(step) ? StepBoard.DONE : StepBoard.FIRST_PART;
    }

    private StepArrival back(StepArrival via, StepMap.Step step, int level) {
        int back = level(via, step, level).back;
        if (back == 0) {
            return via;
        }
        synchronized (board) {
            StepArrival from = via.before;
            for (int i = 1; i < back && from != null && from.before != null && via.tick - from.before.tick + step.cost() <= LONGEST; i++) {
                from = from.before;
            }
            boolean fits = from != null && (from.node != board.map.start || from.before == null) && via.tick - from.tick + step.cost() <= LONGEST && from.node != step.to;
            return fits && before.add(Arrays.<Object>asList(System.identityHashCode(from), board.slot(step), level, board.renewed())) ? from : null;
        }
    }

    private RouteChainDive dive(StepArrival via, StepMap.Step step) {
        PlanLadder ladder = board.map.map.ladders[step.to.ladder];
        RouteChainDive dive = new RouteChainDive(board.worlds.from(via.tick), via.player.copy(), ladder.x, (int) Math.floor(step.to.height), ladder.z);
        synchronized (board) {
            Set<List<Integer>> known = dived.computeIfAbsent(via, k -> new HashSet<List<Integer>>());
            return dive.possible() && known.add(Arrays.asList(ladder.x, dive.lowest(), ladder.z)) ? dive : null;
        }
    }

    private Level level(StepArrival via, StepMap.Step step, int level) {
        return (board.quick(via, step) ? AFTER_EXACT : LEVELS)[level];
    }

    private long budget(StepArrival via, StepMap.Step step, int level) {
        synchronized (board) {
            return Math.max(level(via, step, level).nanos << board.renewed(), took.getOrDefault(StepMap.place(step.to), 0L) * 3L / 2L);
        }
    }

    private void told(StepArrival via, StepMap.Step step, StepTrial trial, int lead, int level) {
        synchronized (board) {
            if (trial.lands()) {
                step.lands(trial.ticks() - lead);
            } else {
                step.misses(trial.possible() - lead, level, via.player.motionY);
            }
        }
    }

    private void learns(StepTrial trial) {
        if (trial.lands()) {
            synchronized (board) {
                took.merge(StepMap.place(trial.step.to), trial.worked(), Math::min);
            }
        }
    }

    private void takes(StepArrival via, StepTrial trial) {
        for (StepArrival arrival : trial.lands() ? trial.landings : Collections.<StepArrival>emptyList()) {
            if (arrival.keys.length <= trial.ticks() + 2) {
                takes(via, trial.step, arrival);
            }
        }
    }

    private boolean takes(StepArrival via, StepMap.Step step, StepArrival arrival) {
        arrival.askedFrom = via;
        arrival.asked = step;
        return board.takes(arrival);
    }

    private void holds(StepTrial trial) {
        for (StepArrival arrival : trial.landings) {
            clings.search(arrival);
        }
    }
}
