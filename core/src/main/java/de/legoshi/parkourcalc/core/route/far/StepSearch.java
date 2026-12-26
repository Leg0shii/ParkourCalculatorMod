package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.hop.HopGoal;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.MovementRules;

import java.lang.ref.SoftReference;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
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

    private static final Level[] LEVELS = {new Level(0, 0.06), new Level(0, 0.5), new Level(1, 0.8), new Level(0, 1.0), new Level(2, 1.5), new Level(1, 2.0), new Level(0, 4.0),
            new Level(2, 6.0), new Level(0, 12.0), new Level(1, 20.0), new Level(0, 30.0), new Level(2, 60.0)};
    static final int QUICK = 2;
    static final int MOST_LEVELS = LEVELS.length;
    private static final int LONGEST = 90;
    private static final int RUN_UPS = 3;
    private static final double PACE = 0.05;
    private static final double DEEPER = 0.15;

    private final StepBoard board;
    private final StepClings clings;
    private final Map<List<Object>, SoftReference<StepTrial>> rests = new LinkedHashMap<List<Object>, SoftReference<StepTrial>>();
    private final Map<Integer, Long> took = new HashMap<Integer, Long>();
    private final Set<List<Object>> before = new HashSet<List<Object>>();

    StepSearch(StepBoard board) {
        this.board = board;
        this.clings = new StepClings(board);
    }

    void search(StepArrival via, StepMap.Step step) {
        long began = StepClock.nanos();
        int slot = board.slot(step);
        int level;
        synchronized (board) {
            level = via.levels.getOrDefault(slot, 0);
        }
        if (level >= QUICK && level < MOST_LEVELS) {
            synchronized (board) {
                level = step.deeper(level);
            }
        }
        int next = level + 1;
        try {
            next = level >= StepBoard.FIRST_PART ? part(via, step, level) : hops(via, step, level);
        } finally {
            synchronized (board) {
                via.busy.remove(slot);
                via.levels.put(slot, next);
                step.spends(StepClock.nanos() - began);
                board.notifyAll();
            }
            board.steps.respread();
        }
    }

    private int hops(StepArrival via, StepMap.Step step, int level) {
        StepArrival from = back(via, step, level);
        if (from == null) {
            return level + 1;
        }
        int lead = via.tick - from.tick;
        List<Object> place = Arrays.<Object>asList(System.identityHashCode(from), board.slot(step));
        StepTrial trial;
        synchronized (board) {
            SoftReference<StepTrial> rested = rests.remove(place);
            trial = rested == null ? null : rested.get();
        }
        trial = trial == null ? hops(from, step) : trial;
        via.possible.putIfAbsent(board.slot(step), trial.possible() - lead);
        trial.run(budget(step, level), Integer.MAX_VALUE);
        if (trial.paused()) {
            rests(place, trial);
        }
        via.expected.merge(board.slot(step), trial.possible() - lead, (known, now) -> via.node.swims() || via.node.dips() ? Math.max(known, now) : now);
        told(via, step, trial.lands() ? trial.ticks() - lead : 0, trial.possible() - lead, level);
        takes(via, trial);
        trial.landings.clear();
        if (trial.paused() && board.task.over()) {
            return level;
        }
        if (trial.landsBest()) {
            return board.ends(step) ? StepBoard.DONE : StepBoard.FIRST_PART;
        }
        if (level == QUICK - 1) {
            board.wantsParts(via, step);
            if (board.latest(step.to) < Integer.MAX_VALUE && board.soonest(step) == Integer.MAX_VALUE) {
                board.owes(via, step);
            }
        }
        return level + 1;
    }

    private StepTrial hops(StepArrival from, StepMap.Step step) {
        return hops(from, step, goal(step), Double.NEGATIVE_INFINITY);
    }

    private StepTrial hops(StepArrival from, StepMap.Step step, RouteGoal goal, double rising) {
        if (step.to.dips()) {
            HopGoal dip = StepTrial.dip(goal, step.to);
            return new StepTrial(board, from, step, dip.inside(DEEPER), dip);
        }
        return step.to.swims() ? boost(from, step, onward(step, from.tick)) : new StepTrial(board, from, step, step.to.stands() ? StepTrial.on(goal, step.to).rising(rising) : StepTrial.holding(step.to));
    }

    private StepTrial boost(StepArrival from, StepMap.Step step, int side) {
        HopGoal goal = StepTrial.boost(step.to);
        double least = StepFlight.kicks(step.to, board.after(step.to, from.tick + step.ticks));
        HopGoal out = goal.leaving(side);
        return least > step.to.height + 1.0 - MovementRules.HEIGHT ? new StepTrial(board, from, step, out.above(least, PACE), out.above(least, 0.0)) : new StepTrial(board, from, step, out, goal);
    }

    private int onward(StepMap.Step step, int tick) {
        StepLand.Node next = board.after(step.to, tick + step.ticks);
        double[] way = next == null ? new double[2] : new double[]{next.x - step.to.x, next.z - step.to.z};
        return Arrays.stream(step.to.sides).boxed().max(Comparator.comparingDouble(side -> way[side / 2] * (side % 2 == 0 ? -1.0 : 1.0))).get();
    }

    int tries(StepArrival from, StepMap.Step step, RouteGoal goal, int most, long nanos, double springs, List<StepArrival> landings) {
        StepTrial trial = hops(from, step, goal, board.ends(step) ? Double.NEGATIVE_INFINITY : springs);
        trial.run(nanos, most);
        trial.landings.forEach(arrival -> arrival.asks(from, step));
        landings.addAll(trial.landings);
        return trial.proven();
    }

    private void takes(StepArrival via, StepTrial trial) {
        if (trial.lands()) {
            synchronized (board) {
                took.merge(trial.step.to.group, trial.worked(), Math::min);
            }
        }
        for (StepArrival arrival : trial.landings) {
            takes(via, trial.step, arrival);
            if (trial.step.to.hangs()) {
                clings.search(arrival);
            }
        }
    }

    RouteGoal goal(StepMap.Step step) {
        return !step.to.stands() && !step.to.dips() ? null : board.ends(step) ? board.task.goal : board.ground.goal(step.to);
    }

    private int part(StepArrival via, StepMap.Step step, int level) {
        int part = level - StepBoard.FIRST_PART - (step.bounce > 0.0 ? 1 : 0);
        List<FastPlayer> landed = board.landed(via, step);
        RouteGoal goal = part < 0 ? goal(step) : step.to.stands() || step.to.dips() ? StepGoals.further(step.to, board.after(step.to, via.tick + step.ticks), landed, part) : null;
        double strongest = part < 0 ? step.bounce : step.to.slime ? landed.stream().mapToDouble(p -> p.motionY).max().orElse(Double.NEGATIVE_INFINITY) : Double.NEGATIVE_INFINITY;
        StepTrial trial = step.to.swims() ? boost(via, step, step.to.sides[part]) : hops(via, step, goal, strongest - StepWindows.SOFTER);
        further(via, trial, budget(step, part < 0 ? QUICK : 1), false);
        RouteGoal back = part >= 0 && part < RUN_UPS && step.to.stands() ? StepGoals.runUp(step.to, board.after(step.to, via.tick + step.ticks), board.landed(via, step)) : null;
        if (back != null) {
            further(via, hops(via, step, back, strongest - StepWindows.SOFTER), budget(step, 1), true);
        }
        return step.to.hangs() ? StepBoard.DONE : level + 1;
    }

    private void further(StepArrival via, StepTrial trial, long nanos, boolean runsUp) {
        trial.run(nanos, Integer.MAX_VALUE);
        trial.landings.forEach(landing -> {
            landing.further = true;
            landing.runsUp = runsUp;
        });
        takes(via, trial);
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
            StepArrival from = placeBefore(via);
            for (int i = 1; i < back && from != null; i++) {
                StepArrival earlier = placeBefore(from);
                from = earlier != null && via.tick - earlier.tick + step.cost() <= LONGEST ? earlier : from;
            }
            boolean fits = from != null && (from.node != board.map.start || from.before == null) && via.tick - from.tick + step.cost() <= LONGEST && from.node != step.to;
            return fits && before.add(Arrays.<Object>asList(System.identityHashCode(from), board.slot(step), level, board.renewed())) ? from : null;
        }
    }

    private static StepArrival placeBefore(StepArrival at) {
        StepArrival out = at.before;
        while (out != null && out.before != null && out.node.part == at.node.part) {
            out = out.before;
        }
        return out;
    }

    private long budget(StepMap.Step step, int level) {
        synchronized (board) {
            return Math.max(LEVELS[level].nanos << board.renewed(), took.getOrDefault(step.to.group, 0L) * 3L / 2L);
        }
    }

    private void told(StepArrival via, StepMap.Step step, int ticks, int possible, int level) {
        synchronized (board) {
            if (ticks > 0) {
                step.lands(ticks);
            } else {
                step.misses(possible, level, via.player.motionY);
            }
        }
    }

    private boolean takes(StepArrival via, StepMap.Step step, StepArrival arrival) {
        arrival.asks(via, step);
        return board.takes(arrival);
    }
}
