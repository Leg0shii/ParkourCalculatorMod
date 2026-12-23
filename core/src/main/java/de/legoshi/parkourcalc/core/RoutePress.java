package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.ButtonAim;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.PressedBlocks;
import de.legoshi.parkourcalc.core.routesearch.ButtonRoutes;
import de.legoshi.parkourcalc.core.routesearch.ConstraintGoal;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.sim.BlockOverride;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.IntSupplier;

final class RoutePress {

    static final class Found {
        final List<InputRow> rows;
        final List<BlockOverride> blocks;
        final int click;
        private final FastWorld[] worlds;
        private final PressedBlocks press;

        private Found(List<InputRow> rows, List<BlockOverride> blocks, int click, FastWorld[] worlds, PressedBlocks press) {
            this.rows = rows;
            this.blocks = blocks;
            this.click = click;
            this.worlds = worlds;
            this.press = press;
        }

        RowsBack after(RowsBack back, FastRoute origin) {
            return back.pressed(origin, worlds, press, click + press.ticks - rows.size());
        }
    }

    private static final long MOST_NANOS = 60_000_000_000L;
    private static final long LEAST_MORE_NANOS = 3_000_000_000L;
    private static final int RAMP = 4;
    private static final int RAMP_BACK = 12;

    private final FastWorld world;
    private final ConstraintGoal goal;
    private final FastPlayer start;
    private final Function<FastWorld[], WaveRoute> builder;
    private final int firstRow;
    private final float startPitch;
    private final int threads;
    private final ButtonRoutes routes;
    private final long began = System.nanoTime();
    private volatile long firstAt;
    private volatile boolean cancelled;
    private volatile boolean searched;
    private volatile Found ready;
    private volatile String problem = "";
    private Thread thread;

    RoutePress(FastWorld world, FastWorld[] timeline, FastPlayer start, ConstraintGoal goal, Function<FastWorld[], WaveRoute> builder,
               int firstRow, float startPitch, int threads, int maxTicks, IntSupplier shortest) {
        this.world = world;
        this.goal = goal;
        this.start = start;
        this.builder = builder;
        this.firstRow = firstRow;
        this.startPitch = startPitch;
        this.threads = threads;
        ButtonRoutes.Config config = new ButtonRoutes.Config();
        config.threads = threads;
        config.maxTicks = maxTicks;
        config.shortest = shortest;
        config.cancelled = this::over;
        config.onRoute = this::landed;
        this.routes = new ButtonRoutes(world, timeline, start, goal, config);
    }

    void start() {
        thread = new Thread(this::work, "pkc-route-press");
        thread.setDaemon(true);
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
        if (out != null) {
            ready = null;
        }
        return out;
    }

    boolean waiting() {
        return ready != null;
    }

    String note() {
        return routes.note() + problem;
    }

    private boolean over() {
        if (cancelled || searched) {
            return cancelled;
        }
        long now = System.nanoTime();
        long first = firstAt;
        return now - began > MOST_NANOS || first != 0L && now - first > Math.max(LEAST_MORE_NANOS, first - began);
    }

    private void work() {
        try {
            List<PressedBlocks> buttons = ButtonRoutes.buttons(world, start, goal);
            ButtonAim.Pressed best = buttons.isEmpty() ? null : routes.run(buttons);
            searched = true;
            if (best != null && !cancelled) {
                routes.smooth(best, threads, this::landed);
            }
        } catch (RuntimeException e) {
            problem = ", failed: " + e;
        }
    }

    private void landed(ButtonAim.Pressed route) {
        Found found = found(route);
        if (found == null) {
            problem = ", a route of " + route.keys.length + " did not hold as rows";
            return;
        }
        if (firstAt == 0L) {
            firstAt = System.nanoTime();
        }
        ready = found;
    }

    private Found found(ButtonAim.Pressed route) {
        FastWorld[] worlds = routes.timeline(route);
        WaveRoute build = builder.apply(worlds);
        List<InputRow> rows = build.rows(route.keys, route.yaws);
        if (rows == null) {
            return null;
        }
        int[] keys = new int[rows.size()];
        float[] yaws = new float[rows.size()];
        build.played(rows, keys, yaws);
        if (!routes.holds(route.as(keys, yaws))) {
            return null;
        }
        List<InputRow> out = new ArrayList<InputRow>(rows.size());
        for (InputRow row : rows) {
            out.add(row.copy());
        }
        look(out, route.click, (float) route.pitch);
        out.get(route.click).setKeyActive(InputRow.Key.RIGHT_CLICK, true);
        return new Found(out, blocks(route), route.click, worlds, route.press);
    }

    private void look(List<InputRow> rows, int click, float pitch) {
        int from = Math.max(0, click - RAMP + 1);
        for (int i = from; i <= click; i++) {
            float share = (i - from + 1) / (float) (click - from + 1);
            rows.get(i).setPitchLocked(true);
            rows.get(i).setPitch(i == click ? pitch : startPitch + (pitch - startPitch) * share);
        }
        int back = Math.min(rows.size() - 1 - click, RAMP_BACK);
        for (int i = 1; i <= back; i++) {
            float share = i / (float) back;
            rows.get(click + i).setPitchLocked(true);
            rows.get(click + i).setPitch(i == back ? startPitch : pitch + (startPitch - pitch) * share * share * (3f - 2f * share));
        }
    }

    private List<BlockOverride> blocks(ButtonAim.Pressed route) {
        List<BlockOverride> out = new ArrayList<BlockOverride>();
        PressedBlocks press = route.press;
        int click = firstRow + route.click + 1;
        int first = click + press.after;
        int last = press.stays() ? BlockOverride.NO_END : click + press.ticks - 1;
        for (int[] at : press.hatches) {
            BlockKind k = world.at(at[0], at[1], at[2]);
            out.add(new BlockOverride(first, last, at[0], at[1], at[2], PressedBlocks.spec(k, press.opens()), PressedBlocks.spec(k, !press.opens())).withPlayer(press.byHand()));
        }
        for (int[] at : press.closedLater()) {
            BlockKind k = world.at(at[0], at[1], at[2]);
            out.add(new BlockOverride(last + 1, BlockOverride.NO_END, at[0], at[1], at[2], PressedBlocks.spec(k, false), PressedBlocks.spec(k, true)));
        }
        int[] at = press.button;
        BlockKind k = world.at(at[0], at[1], at[2]);
        if (PressedBlocks.isLever(k)) {
            out.add(new BlockOverride(first, last, at[0], at[1], at[2], PressedBlocks.leverSpec(k, press.opens()), PressedBlocks.leverSpec(k, !press.opens())).withPlayer(true));
        }
        return out;
    }
}
