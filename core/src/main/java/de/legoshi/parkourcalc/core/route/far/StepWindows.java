package de.legoshi.parkourcalc.core.route.far;

import de.legoshi.parkourcalc.core.route.goal.RouteGoal;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.Movement189;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

final class StepWindows {

    private static final double[] SECONDS = {0.3, 1.0, 4.0, 12.0};
    private static final double FOLLOWS = 1.2;
    private static final double TOGETHER = 1.5;
    private static final int LONGEST = 64;
    private static final int CHOICES = 3;
    private static final int SHIFTS = 3;
    private static final double[] BENDS = {0.0, -1.0, 1.0, -3.0, 3.0, -8.0, 8.0, -20.0, 20.0};
    private static final double HALVES = 20.0;

    static final class Window {
        private final StepArrival from;
        private final RouteChainMap.Node to;
        private int level;
        private int possible;
        private int most = Integer.MAX_VALUE;
        private boolean busy;
        private List<StepArrival> way;
        private int end;

        private Window(StepArrival from, RouteChainMap.Node to) {
            this.from = from;
            this.to = to;
        }

        private int span() {
            return Math.min(most, way.get(end).tick - from.tick);
        }
    }

    private final StepBoard board;
    private final Map<List<Object>, Window> windows = new HashMap<List<Object>, Window>();
    private StepArrival drawn;
    private List<StepArrival> way = Collections.emptyList();

    StepWindows(StepBoard board) {
        this.board = board;
    }

    Window pick(StepArrival last) {
        if (last != drawn) {
            drawn = last;
            way = way(last);
        }
        Window out = null;
        double most = 0.0;
        for (int start = 0; start + 1 < way.size(); start++) {
            StepArrival from = way.get(start);
            double least = 0.0;
            for (int end = start + 1; end < way.size() && way.get(end).tick - from.tick <= LONGEST; end++) {
                StepArrival to = way.get(end);
                StepMap.Step step = step(way, end);
                least += step == null ? 1.0 : step.ticks;
                if (step == null || step.swims) {
                    continue;
                }
                Window window = windows.computeIfAbsent(Arrays.<Object>asList(from, board.slot(step)), k -> new Window(from, to.node));
                int span = to.tick - from.tick;
                double gains = span - Math.max(least, window.possible);
                if (window.busy || window.level >= SECONDS.length || Math.min(span, window.most) <= window.possible || span < 2) {
                    continue;
                }
                double worth = Math.max(1.0, gains) * Math.pow(0.5, span / HALVES) / SECONDS[window.level];
                if (worth > most) {
                    most = worth;
                    out = window;
                    window.way = way;
                    window.end = end;
                }
            }
        }
        if (out != null) {
            out.busy = true;
        }
        return out;
    }

    void search(StepSearch steps, Window window) {
        List<StepArrival> way = window.way;
        StepArrival before = way.get(window.end - 1);
        int than = way.get(window.end).tick;
        List<StepArrival> won = Collections.emptyList();
        StepTrial trial = null;
        StepMap.Step step;
        synchronized (board) {
            step = step(way, window.end);
        }
        try {
            if (window.level == 0 && window.from == before && board.quick(before, step)) {
                won = soonest(steps.exactly(before, step, 0).arrivals, than);
            }
            if (won.isEmpty()) {
                trial = tries(steps, window.from, step, window.span(), window.span(), window.level, SECONDS[window.level]);
                won = soonest(trial.landings, than);
            }
        } finally {
            synchronized (board) {
                window.busy = false;
                window.most = won.isEmpty() ? window.most : Math.min(window.most, won.get(0).tick - window.from.tick);
                window.level += won.isEmpty() ? 1 : 0;
                window.possible = trial == null ? window.possible : Math.max(window.possible, trial.possible());
            }
        }
        follows(steps, won, way, window.end);
    }

    private void follows(StepSearch steps, List<StepArrival> won, List<StepArrival> way, int at) {
        List<StepArrival> now = won;
        for (int next = at + 1; !now.isEmpty(); next++) {
            now.forEach(this::takes);
            if (next == way.size() || board.task.over()) {
                return;
            }
            StepMap.Step step;
            synchronized (board) {
                step = step(way, next);
            }
            now = step == null ? Collections.<StepArrival>emptyList() : onward(steps, now, step, way.get(next));
        }
    }

    private List<StepArrival> onward(StepSearch steps, List<StepArrival> now, StepMap.Step step, StepArrival old) {
        int ticks = old.tick - old.before.tick;
        for (StepArrival from : now) {
            List<StepArrival> out = replays(from, old, steps.goal(step));
            out = out.isEmpty() && board.quick(from, step) ? soonest(steps.exactly(from, step, 0).arrivals, old.tick) : out;
            out = out.isEmpty() ? soonest(tries(steps, from, step, ticks, old.tick - from.tick, 0, FOLLOWS).landings, old.tick) : out;
            if (!out.isEmpty()) {
                return out;
            }
        }
        StepArrival before = now.get(0).before;
        int both = old.tick - before.tick;
        return both > LONGEST ? Collections.<StepArrival>emptyList() : soonest(tries(steps, before, step, both, both, 1, TOGETHER).landings, old.tick);
    }

    private List<StepArrival> replays(StepArrival now, StepArrival old, RouteGoal goal) {
        StepArrival out = null;
        int most = old.tick - now.tick;
        for (int shift = -SHIFTS; shift <= SHIFTS; shift++) {
            for (double bend : BENDS) {
                int[] keys = new int[most];
                float[] yaws = new float[most];
                for (int i = 0; i < most; i++) {
                    int at = Math.max(0, Math.min(old.keys.length - 1, i + shift));
                    keys[i] = old.keys[at];
                    yaws[i] = (float) (old.yaws[at] + bend);
                }
                int ticks = lands(now, old.node, keys, yaws, goal);
                if (ticks > 0 && ticks < most) {
                    most = ticks;
                    keys = Arrays.copyOf(keys, ticks);
                    yaws = Arrays.copyOf(yaws, ticks);
                    out = new StepArrival(now, old.node, board.worlds.plays(now, keys, yaws), keys, yaws);
                }
            }
        }
        return out == null ? Collections.<StepArrival>emptyList() : Collections.singletonList(out);
    }

    private int lands(StepArrival now, RouteChainMap.Node node, int[] keys, float[] yaws, RouteGoal goal) {
        FastPlayer p = now.player.copy();
        Movement189 movement = new Movement189(board.worlds.at(now.tick));
        boolean aim = goal == board.task.goal;
        for (int i = 0; i < keys.length; i++) {
            boolean stood = p.onGround;
            board.worlds.tick(movement, p, now.tick + i, keys[i], yaws[i]);
            boolean there = aim ? p.onGround && board.worlds.lands(now, Arrays.copyOf(keys, i + 1), Arrays.copyOf(yaws, i + 1), goal) != null
                    : !(stood && p.onGround) && board.ground.under(p, board.worlds.at(now.tick + i)) == node;
            if (there) {
                return i + 1;
            }
        }
        return 0;
    }

    private void takes(StepArrival arrival) {
        synchronized (board) {
            if (board.takes(arrival)) {
                arrival.crowd = 0;
            }
        }
    }

    private StepTrial tries(StepSearch steps, StepArrival from, StepMap.Step step, int guess, int most, int level, double seconds) {
        StepTrial trial = new StepTrial(board, from, step, steps.goal(step), false);
        long nanos = (long) (seconds * 1.0e9);
        if (step.to.stands()) {
            trial.walks(guess, level, nanos, most);
        } else {
            trial.shorterThan(most);
            trial.grabs(guess, level, nanos, null);
        }
        return trial;
    }

    private static List<StepArrival> soonest(List<StepArrival> all, int than) {
        return all.stream().filter(one -> one.tick < than).sorted(Comparator.comparingInt((StepArrival one) -> one.tick)).limit(CHOICES).collect(Collectors.toList());
    }

    private StepMap.Step step(List<StepArrival> way, int end) {
        return board.steps.into(way.get(end - 1).node, way.get(end).node, end + 1 < way.size());
    }

    private static List<StepArrival> way(StepArrival last) {
        List<StepArrival> out = new ArrayList<StepArrival>();
        for (StepArrival at = last; at != null; at = at.before) {
            out.add(0, at);
        }
        return out;
    }
}
