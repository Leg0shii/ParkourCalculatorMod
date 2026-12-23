package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.fastsim.BlockKind;
import de.legoshi.parkourcalc.core.fastsim.ButtonAim;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.PressedBlocks;
import de.legoshi.parkourcalc.core.routesearch.ButtonChain;
import de.legoshi.parkourcalc.core.routesearch.ButtonRoutes;
import de.legoshi.parkourcalc.core.routesearch.ConstraintGoal;
import de.legoshi.parkourcalc.core.routesearch.PressRoute;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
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
        final List<BlockOverride> blocks;
        final int[] clicks;
        private final FastWorld[] worlds;
        private final PressRoute route;

        private Found(List<InputRow> rows, List<BlockOverride> blocks, FastWorld[] worlds, PressRoute route) {
            this.rows = rows;
            this.blocks = blocks;
            this.clicks = route.legs.stream().mapToInt(PressRoute.Leg::click).toArray();
            this.worlds = worlds;
            this.route = route;
        }

        RowsBack after(RowsBack back, FastRoute origin) {
            return back.pressed(origin, worlds, later -> {
                FastWorld[] out = later;
                for (PressRoute.Leg leg : route.legs) {
                    out = leg.route.press.timeline(out, leg.click() - rows.size());
                }
                return out;
            });
        }
    }

    private static final long MOST_NANOS = 60_000_000_000L;
    private static final long LEAST_MORE_NANOS = 3_000_000_000L;
    private static final long ALONE_NANOS = 10_000_000_000L;
    private static final int RAMP = 4;
    private static final int RAMP_BACK = 12;

    private final FastWorld world;
    private final ConstraintGoal goal;
    private final FastPlayer start;
    private final Function<FastWorld[], WaveRoute> builder;
    private final int firstRow;
    private final float startPitch;
    private final int threads;
    private final int maxTicks;
    private final ButtonRoutes routes;
    private final ButtonChain chain;
    private final IntSupplier shortest;
    private volatile int shown;
    private volatile long aloneUntil = Long.MAX_VALUE;
    private final long began = System.nanoTime();
    private volatile long firstAt;
    private volatile boolean cancelled;
    private volatile boolean searched;
    private volatile Found ready;
    private volatile boolean nothing;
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
        this.maxTicks = maxTicks;
        ButtonRoutes.Config config = new ButtonRoutes.Config();
        int beside = threads / 2;
        this.shortest = shortest;
        config.threads = threads - beside;
        config.maxTicks = maxTicks;
        config.shortest = this::least;
        config.cancelled = () -> over() || System.nanoTime() > aloneUntil;
        this.routes = new ButtonRoutes(world, timeline, start, goal, config);
        config.onRoute = r -> landed(routes.alone(r));
        ButtonChain.Config several = new ButtonChain.Config();
        several.threads = Math.max(1, beside);
        several.maxTicks = maxTicks;
        several.shortest = this::least;
        several.cancelled = this::over;
        several.onRoute = this::landed;
        this.chain = new ButtonChain(world, timeline, start, goal, several);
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

    boolean nothingToPress() {
        return nothing;
    }

    boolean waiting() {
        return ready != null;
    }

    String note() {
        return routes.note() + ", several presses: " + chain.note() + problem;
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
            if (buttons.isEmpty()) {
                nothing = true;
                return;
            }
            ButtonAim.Pressed one;
            PressRoute several = null;
            if (threads < 2) {
                aloneUntil = began + ALONE_NANOS;
                one = routes.run(buttons);
                aloneUntil = Long.MAX_VALUE;
                several = one == null ? chain.run() : null;
            } else {
                PressRoute[] found = new PressRoute[1];
                Thread other = new Thread(() -> found[0] = severalPresses(), "pkc-route-presses");
                other.setDaemon(true);
                other.start();
                one = routes.run(buttons);
                other.join();
                several = found[0];
            }
            searched = true;
            if (cancelled) {
                return;
            }
            if (several != null && (one == null || several.keys.length < one.keys.length)) {
                chain.smooth(several, threads, this::landed);
            } else if (one != null) {
                routes.smooth(one, threads, r -> landed(routes.alone(r)));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            problem = ", failed: " + e;
        }
    }

    private PressRoute severalPresses() {
        try {
            return chain.run();
        } catch (RuntimeException e) {
            problem = ", several presses failed: " + e;
            return null;
        }
    }

    private int least() {
        int most = shown;
        int other = shortest.getAsInt();
        return most == 0 ? other : other > 0 ? Math.min(most, other) : most;
    }

    private synchronized void landed(PressRoute route) {
        if (shown > 0 && route.keys.length > shown) {
            return;
        }
        Found found = found(route);
        if (found == null) {
            problem = ", a route of " + route.keys.length + " did not hold as rows";
            return;
        }
        if (firstAt == 0L) {
            firstAt = System.nanoTime();
        }
        shown = route.keys.length;
        ready = found;
    }

    private Found found(PressRoute route) {
        FastWorld[] worlds = Arrays.copyOf(route.timeline(), maxTicks + 1);
        WaveRoute build = builder.apply(worlds);
        List<InputRow> rows = build.rows(route.keys, route.yaws);
        if (rows == null) {
            return null;
        }
        int[] keys = new int[rows.size()];
        float[] yaws = new float[rows.size()];
        build.played(rows, keys, yaws);
        if (!route.holds(keys, yaws)) {
            return null;
        }
        List<InputRow> out = new ArrayList<InputRow>(rows.size());
        for (InputRow row : rows) {
            out.add(row.copy());
        }
        int free = 0;
        List<BlockOverride> blocks = new ArrayList<BlockOverride>();
        for (PressRoute.Leg leg : route.legs) {
            look(out, free, leg.click(), (float) leg.route.pitch);
            out.get(leg.click()).setKeyActive(InputRow.Key.RIGHT_CLICK, true);
            free = leg.click() + 1;
            blocks.addAll(blocks(leg));
        }
        return new Found(out, blocks, worlds, route);
    }

    private void look(List<InputRow> rows, int free, int click, float pitch) {
        int from = Math.max(free, click - RAMP + 1);
        float before = from > 0 && rows.get(from - 1).isPitchLocked() ? rows.get(from - 1).getPitch() : startPitch;
        for (int i = from; i <= click; i++) {
            float share = (i - from + 1) / (float) (click - from + 1);
            rows.get(i).setPitchLocked(true);
            rows.get(i).setPitch(i == click ? pitch : before + (pitch - before) * share);
        }
        int back = Math.min(rows.size() - 1 - click, RAMP_BACK);
        for (int i = 1; i <= back; i++) {
            float share = i / (float) back;
            rows.get(click + i).setPitchLocked(true);
            rows.get(click + i).setPitch(i == back ? startPitch : pitch + (startPitch - pitch) * share * share * (3f - 2f * share));
        }
    }

    private List<BlockOverride> blocks(PressRoute.Leg leg) {
        List<BlockOverride> out = new ArrayList<BlockOverride>();
        PressedBlocks press = leg.route.press;
        FastWorld seen = leg.seen();
        int click = firstRow + leg.click() + 1;
        int first = click + press.after;
        int last = press.stays() ? BlockOverride.NO_END : click + press.ticks - 1;
        for (int[] at : press.hatches) {
            BlockKind k = seen.at(at[0], at[1], at[2]);
            out.add(new BlockOverride(first, last, at[0], at[1], at[2], PressedBlocks.spec(k, press.opens()), PressedBlocks.spec(k, !press.opens())).withPlayer(press.byHand()));
        }
        for (int[] at : press.closedLater()) {
            BlockKind k = seen.at(at[0], at[1], at[2]);
            out.add(new BlockOverride(last + 1, BlockOverride.NO_END, at[0], at[1], at[2], PressedBlocks.spec(k, false), PressedBlocks.spec(k, true)));
        }
        int[] at = press.button;
        BlockKind k = seen.at(at[0], at[1], at[2]);
        if (PressedBlocks.isLever(k)) {
            out.add(new BlockOverride(first, last, at[0], at[1], at[2], PressedBlocks.leverSpec(k, press.opens()), PressedBlocks.leverSpec(k, !press.opens())).withPlayer(true));
        }
        return out;
    }
}
