package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.route.button.PressSearch;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;
import de.legoshi.parkourcalc.core.route.model.RoutePresser;
import de.legoshi.parkourcalc.core.route.smooth.WaveRoute;
import de.legoshi.parkourcalc.core.sim.BlockOverride;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import java.util.function.IntSupplier;

final class RoutePress {

    static final class Found {
        final List<InputRow> rows;
        final List<BlockOverride> blocks = new ArrayList<BlockOverride>();
        final int[] clicks;
        private final FastWorld[] worlds;
        private final RoutePresser.Pressed route;

        private Found(List<InputRow> rows, FastWorld[] worlds, RoutePresser.Pressed route, int firstRow) {
            this.rows = rows;
            this.clicks = route.clicks;
            this.worlds = worlds;
            this.route = route;
            for (BlockOverride b : route.blocks) {
                blocks.add(b.withTicks(b.startTick + firstRow, b.endTick == BlockOverride.NO_END ? b.endTick : b.endTick + firstRow));
            }
        }

        RowsBack after(RowsBack back, FastRoute origin) {
            return back.pressed(origin, worlds, later -> route.worlds.on(later, rows.size()));
        }
    }

    private final FastWorld[] plain;
    private final FastPlayer start;
    private final ConstraintGoal goal;
    private final Function<FastWorld[], WaveRoute> builder;
    private final int firstRow;
    private final float startPitch;
    private final int threads;
    private final IntSupplier shortest;
    private volatile boolean cancelled;
    private volatile Found ready;
    private volatile boolean nothing;
    private volatile String problem = "";
    private Thread thread;

    RoutePress(FastWorld world, FastWorld[] timeline, FastPlayer start, ConstraintGoal goal, Function<FastWorld[], WaveRoute> builder,
               int firstRow, float startPitch, int threads, int maxTicks, IntSupplier shortest) {
        this.plain = new FastWorld[maxTicks + 1];
        for (int i = 0; i < plain.length; i++) {
            plain[i] = timeline == null || timeline.length == 0 ? world : timeline[Math.min(i, timeline.length - 1)];
        }
        this.start = start;
        this.goal = goal;
        this.builder = builder;
        this.firstRow = firstRow;
        this.startPitch = startPitch;
        this.threads = threads;
        this.shortest = shortest;
    }

    void start(RouteCrew crew) {
        RouteEngine.Task task = new RouteEngine.Task(plain[0], plain, start, goal, threads, shortest, () -> cancelled, r -> crew.thread("pkc-route-press", r));
        thread = crew.thread("pkc-route-press", () -> {
            try {
                nothing = !new PressSearch().search(task, startPitch, this::landed);
            } catch (RuntimeException e) {
                problem = "failed: " + e;
            }
        });
        thread.start();
    }

    void cancel() {
        cancelled = true;
    }

    boolean running() {
        return thread != null && thread.isAlive();
    }

    Found take() {
        Found out = ready;
        ready = out == null ? ready : null;
        return out;
    }

    boolean nothingToPress() {
        return nothing;
    }

    boolean waiting() {
        return ready != null;
    }

    String note() {
        return problem;
    }

    private boolean landed(RoutePresser.Pressed route) {
        FastWorld[] worlds = route.worlds.on(plain, 0);
        WaveRoute build = builder.apply(worlds);
        List<InputRow> rows = build.rows(route.keys, route.yaws);
        if (rows == null) {
            problem = "a route of " + route.keys.length + " did not hold as rows";
            return false;
        }
        List<InputRow> out = new ArrayList<InputRow>(rows.size());
        for (InputRow row : rows) {
            out.add(row.copy());
        }
        for (int t = 0; t < route.pitches.length; t++) {
            if (route.pitches[t] != null) {
                out.get(t).setPitchLocked(true);
                out.get(t).setPitch(route.pitches[t]);
            }
        }
        Arrays.stream(route.clicks).forEach(click -> out.get(click).setKeyActive(InputRow.Key.RIGHT_CLICK, true));
        ready = new Found(out, worlds, route, firstRow);
        return true;
    }
}
