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

    private static final double[] SECONDS = {0.3, 1.0, 4.0, 12.0, 36.0, 108.0};
    static final double SOFTER = 0.03;
    private static final double FOLLOWS = 1.2;
    private static final double TOGETHER = 1.5;
    private static final int LONGEST = 64;
    private static final int CHOICES = 3;
    private static final int SHIFTS = 3;
    private static final double[] BENDS = {0.0, -1.0, 1.0, -3.0, 3.0, -8.0, 8.0, -20.0, 20.0};
    private static final double HALVES = 20.0;

    static final class Window {
        private final StepArrival from;
        private int level;
        private int possible;
        private int most = Integer.MAX_VALUE;
        private boolean busy;
        private List<StepArrival> way;
        private int end;

        private Window(StepArrival from) {
            this.from = from;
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
            for (int end = start + 1; end < way.size() && way.get(end).tick - from.tick <= LONGEST && (end == start + 1 || !way.get(end - 1).node.dips()); end++) {
                StepArrival to = way.get(end);
                StepMap.Step step = step(way, end);
                least += step == null ? 1.0 : step.ticks;
                if (step == null) {
                    continue;
                }
                int span = to.tick - from.tick;
                Window window = windows.computeIfAbsent(Arrays.<Object>asList(from, board.slot(step)), k -> new Window(from));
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
        StepArrival old = way.get(window.end);
        List<StepArrival> won = Collections.emptyList();
        List<StepArrival> all = new ArrayList<StepArrival>();
        int possible = window.possible;
        StepMap.Step step;
        synchronized (board) {
            step = step(way, window.end);
        }
        try {
            possible = steps.tries(window.from, step, steps.goal(step), window.span(), (long) (SECONDS[window.level] * 1.0e9), springs(old), all);
            won = soonest(all, old);
        } finally {
            synchronized (board) {
                window.busy = false;
                window.most = won.isEmpty() ? window.most : Math.min(window.most, won.get(0).tick - window.from.tick);
                window.level += won.isEmpty() ? 1 : 0;
                window.possible = Math.max(window.possible, possible);
            }
        }
        if (!won.isEmpty() && !follows(steps, won, way, window.end) && old.node.stands() && window.end + 1 < way.size()) {
            follows(steps, soonest(tries(steps, window.from, step, StepGoals.further(old.node, way.get(window.end + 1).node, Collections.singletonList(old.player), StepGoals.NO_NEARER), old, FOLLOWS), old), way, window.end);
        }
    }

    private boolean follows(StepSearch steps, List<StepArrival> won, List<StepArrival> way, int at) {
        int next = at;
        for (List<StepArrival> now = won; !now.isEmpty(); ) {
            now.forEach(this::takes);
            next++;
            if (next == way.size() || board.task.over()) {
                return true;
            }
            StepMap.Step step;
            synchronized (board) {
                step = step(way, next);
            }
            now = step == null ? Collections.<StepArrival>emptyList() : onward(steps, now, step, way.get(next));
        }
        return next > at + 1;
    }

    private List<StepArrival> onward(StepSearch steps, List<StepArrival> now, StepMap.Step step, StepArrival old) {
        for (StepArrival from : now) {
            List<StepArrival> out = replays(from, old, steps.goal(step));
            out = out.isEmpty() ? soonest(tries(steps, from, step, steps.goal(step), old, FOLLOWS), old) : out;
            if (!out.isEmpty()) {
                return out;
            }
        }
        StepArrival before = now.get(0).before;
        int both = old.tick - before.tick;
        return both > LONGEST ? Collections.<StepArrival>emptyList() : soonest(tries(steps, before, step, steps.goal(step), old, TOGETHER), old);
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

    private int lands(StepArrival now, StepLand.Node node, int[] keys, float[] yaws, RouteGoal goal) {
        FastPlayer p = now.player.copy();
        Movement189 movement = Movement189.on(board.worlds.at(now.tick));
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

    private static List<StepArrival> tries(StepSearch steps, StepArrival from, StepMap.Step step, RouteGoal goal, StepArrival old, double seconds) {
        List<StepArrival> out = new ArrayList<StepArrival>();
        steps.tries(from, step, goal, old.tick - from.tick, (long) (seconds * 1.0e9), springs(old), out);
        return out;
    }

    private static double springs(StepArrival old) {
        return old.node.bounce > 0.0 ? old.player.motionY - SOFTER : Double.NEGATIVE_INFINITY;
    }

    private static List<StepArrival> soonest(List<StepArrival> all, StepArrival old) {
        return all.stream().filter(one -> one.tick < old.tick && one.player.motionY >= springs(old)).sorted(Comparator.comparingInt((StepArrival one) -> one.tick)).limit(CHOICES).collect(Collectors.toList());
    }

    private StepMap.Step step(List<StepArrival> way, int end) {
        return board.steps.into(way.get(end - 1).node, way.get(end).node, end + 1 < way.size());
    }

    private List<StepArrival> way(StepArrival last) {
        List<StepArrival> out = new ArrayList<StepArrival>();
        for (StepArrival at = last; at != null; at = at.before) {
            at.pieces = at.pieces == null ? pieces(at) : at.pieces;
            out.addAll(0, at.pieces);
        }
        return out;
    }

    List<StepArrival> pieces(StepArrival whole) {
        List<StepArrival> out = new ArrayList<StepArrival>();
        StepArrival at = whole.before;
        int since = whole.tick - whole.keys.length;
        FastPlayer p = at == null ? whole.player : at.player.copy();
        Movement189 movement = Movement189.on(board.worlds.at(since));
        for (int tick = since; tick + 1 < whole.tick; tick++) {
            boolean stood = p.onGround;
            boolean hung = StepWorlds.climbs(p, board.worlds.at(tick));
            board.worlds.tick(movement, p, tick, whole.keys[tick - since], whole.yaws[tick - since]);
            boolean lands = p.onGround ? !stood : !hung && StepWorlds.climbs(p, board.worlds.at(tick + 1));
            StepLand.Node node = lands ? board.ground.under(p, board.worlds.at(tick)) : null;
            if (node != null && node != at.node && !node.aim && node != whole.node) {
                at = piece(whole, at, node, p.copy(), tick + 1);
                out.add(at);
            }
        }
        out.add(out.isEmpty() ? whole : piece(whole, at, whole.node, whole.player, whole.tick));
        return out;
    }

    private static StepArrival piece(StepArrival whole, StepArrival before, StepLand.Node node, FastPlayer player, int end) {
        int since = whole.tick - whole.keys.length;
        return new StepArrival(before, node, player, Arrays.copyOfRange(whole.keys, before.tick - since, end - since), Arrays.copyOfRange(whole.yaws, before.tick - since, end - since));
    }
}
