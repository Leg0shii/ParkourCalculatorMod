package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.route.RouteAsk.Progress;
import de.legoshi.parkourcalc.core.route.RouteAsk.Route;
import de.legoshi.parkourcalc.core.route.RouteRows.Played;
import de.legoshi.parkourcalc.core.route.button.PressSearch;
import de.legoshi.parkourcalc.core.route.far.RouteSteps;
import de.legoshi.parkourcalc.core.route.far.StepShorten;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.hop.RouteHops;
import de.legoshi.parkourcalc.core.route.model.FacingTurn;
import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.HeapFloor;
import de.legoshi.parkourcalc.core.route.model.RouteCalmer.Path;
import de.legoshi.parkourcalc.core.route.model.RouteEngine;
import de.legoshi.parkourcalc.core.route.model.RoutePresser;
import de.legoshi.parkourcalc.core.route.model.RouteSight;
import de.legoshi.parkourcalc.core.route.smooth.RouteCalmed;
import de.legoshi.parkourcalc.core.sim.BlockOverride;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.UnaryOperator;
import java.util.stream.IntStream;

final class RouteJob {

    static final String FULL = "Route search failed: Ran out of memory";
    private static final int FAR_TICKS = 90;
    private static final int WHOLE_TICKS = 60;
    private static final long ALONE_NANOS = Runtime.getRuntime().availableProcessors() < 8 ? 2_000_000_000L : 500_000_000L;
    private static final long BUDGET_NANOS = 120_000_000_000L;
    private static final int SMOOTH_SHARE = 4;
    private static final long LATE_CALM_NANOS = 2_000_000_000L;
    private static final long FIRST_VIEW_MILLIS = 300L;
    private static final long VIEW_MILLIS = 500L;
    private static final long SHORTEN_NANOS = 15_000_000_000L;
    private static final long SHORTEN_ROW_NANOS = 1_000_000_000L;
    private static final long SHORTEN_QUIET_NANOS = 5_000_000_000L;
    private static final long SHORTEN_MOST_QUIET_NANOS = 8_000_000_000L;
    private static final long SHORTEN_ENDS_NANOS = 20_000_000_000L;
    private static final long LONG_QUIET_NANOS = 10_000_000_000L;
    private static final long LONG_MOST_QUIET_NANOS = 40_000_000_000L;
    private static final long QUIET_NANOS = 6_000_000_000L;
    private static final long GAINS_COME_NANOS = 300_000_000L;
    private static final long CALM_ENDS_NANOS = 25_000_000_000L;
    private static final long LONG_CALM_ENDS_NANOS = 45_000_000_000L;
    private static final long STOP_MILLIS = 1000L;
    private static final long LOOK_MILLIS = 10L;
    private static final int PRESS_SHARE = 2;
    private static final int CALMERS = 3;
    private static final long CUT_NANOS = 200_000_000L;
    private static final long JOINT_NANOS = 6_000_000_000L;
    private static final int JOINT_TICKS = 120;
    private static final int ROUGH_TICKS = 3;
    private static final double ROUGH = 30.0;
    private static final double WORTH_IT = 0.8;
    private static final double ROUGH_ROUTE = 1.0;

    interface Told {
        void route(Route route);

        void progress(Progress progress);

        void sight(RouteSight sight);
    }

    static final class Worlds {
        RouteWorld search;
        RouteWorld now;
        RouteWorld later;
    }

    private final RouteAsk ask;
    private final PressSearch presser;
    private final Told told;
    private final RunGroup group = new RunGroup("pkc-route-run");
    private final ConstraintGoal goal;
    private final FastWorld[] worlds;
    private final FastWorld[] later;
    private final FastPlayer origin;
    private final float turnBefore;
    private final RouteCalmed calmer = new RouteCalmed();
    private final RowsBack back;
    private final RowsCut cut;
    private final long began = System.nanoTime();
    private final RouteViewer viewer;
    private final Progress progress = new Progress();
    private Path path;
    private Path raw;
    private volatile int ticks;
    private volatile int hands;
    private volatile int stepped = Integer.MAX_VALUE;
    private int quickFor;
    private volatile long gainedAt;
    private long searchedUntil;
    private RowsBack.Fit fit;
    private volatile boolean pressed;
    private volatile boolean pressEnds;
    private volatile int stops;
    private volatile boolean hurries;
    private boolean cutting;

    RouteJob(RouteAsk ask, Worlds seen, Told told) {
        this.ask = ask;
        this.told = told;
        goal = ask.goal();
        presser = new PressSearch(ask.threads - 1, ask.hints);
        worlds = seen.search.timeline();
        origin = ask.start.player(worlds[0], ask.template).following();
        viewer = new RouteViewer(goal.region(), origin, worlds[0]);
        if (!views()) viewer.ends();
        InputRow last = ask.before.isEmpty() ? null : ask.before.get(ask.before.size() - 1);
        turnBefore = last == null || last.isYawLocked() || last.getYaw() == null ? 0.0F : last.getYaw();
        later = seen.later == null ? null : seen.later.timeline();
        back = later == null ? null : new RowsBack(ask, goal, origin, seen.now.timeline());
        cut = !ask.shortens ? null : new RowsCut(ask.old, back == null ? Collections.<InputRow>emptyList() : back.behind(), origin, worlds, back == null ? worlds : later);
    }

    private long mostNanos() {
        return ask.shortens ? Math.min(ask.budget, patience()) : ask.budget;
    }

    private long patience() {
        long rows = Math.max(SHORTEN_NANOS, ask.old.size() * SHORTEN_ROW_NANOS);
        return ask.budget <= BUDGET_NANOS ? rows : (long) (rows * ((double) ask.budget / BUDGET_NANOS));
    }

    private boolean spent() {
        long now = System.nanoTime() - began;
        return now > (ticks == 0 ? mostNanos() : ask.budget - Math.min(ask.budget / SMOOTH_SHARE, calmNanos(ticks)));
    }

    private boolean calmed(int size) {
        long now = System.nanoTime();
        if (ask.smooths) return now - began > ask.budget;
        return searchedUntil != 0L && now - searchedUntil > Math.min(calmNanos(size), Math.max(LATE_CALM_NANOS, began + ask.budget - searchedUntil));
    }

    private static long calmNanos(int ticks) {
        return ticks > FAR_TICKS ? LONG_CALM_ENDS_NANOS : CALM_ENDS_NANOS;
    }

    void hurry() {
        hurries = true;
    }

    void stop() {
        if (++stops > 1) {
            group.halt();
            return;
        }
        Thread ends = new Thread(() -> {
            try {
                Thread.sleep(STOP_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            group.halt();
        }, "pkc-route-stop");
        ends.setDaemon(true);
        ends.start();
    }

    void forget() {
        stops = 2;
        group.halt();
    }

    void run() {
        tell(false);
        Thread smoother = group.thread("pkc-route-calm", this::smooth);
        smoother.start();
        group.thread("pkc-route-memory", this::watch).start();
        if (views()) group.thread("pkc-route-view", this::view).start();
        try {
            if (ask.smooths) given();
            else search();
        } catch (InterruptedException | CancellationException stopped) {
            stops = Math.max(1, stops);
        } catch (Throwable t) {
            t.printStackTrace();
            progress.failure = "Route search failed: " + t;
        }
        synchronized (this) {
            searchedUntil = System.nanoTime();
            progress.searched = stops == 0 && progress.failure == null;
            told.progress(progress);
            notifyAll();
        }
        try {
            smoother.join();
            boolean calms = smoothsFully() && ticks > 0 && !pressed && stops < 2 && !group.halted();
            Path joint = calms && System.nanoTime() - began < ask.budget ? beside(() -> joint(path)) : null;
            if (joint != null) offer(joint);
            progress.rough = ticks > 0 && !pressed && fit == null && path == raw && RouteCalmed.worth(task(path), path) > ROUGH_ROUTE * ticks;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            e.printStackTrace();
        } finally {
            if (views()) sees();
            progress.over = true;
            tell(false);
            group.halt();
        }
    }

    private void watch() {
        HeapFloor heap = new HeapFloor();
        while (!heap.isFull()) {
            try {
                Thread.sleep(LOOK_MILLIS);
            } catch (InterruptedException e) {
                return;
            }
        }
        progress.failure = FULL;
        stops = Math.max(1, stops);
        group.halt();
    }

    private boolean views() {
        return !ask.shortens && !ask.smooths;
    }

    private void view() {
        try {
            Thread.sleep(FIRST_VIEW_MILLIS);
            while (ticks == 0) {
                sees();
                Thread.sleep(VIEW_MILLIS);
            }
        } catch (InterruptedException over) {
            Thread.currentThread().interrupt();
        }
    }

    private void sees() {
        synchronized (viewer) {
            try {
                if (ticks == 0) told.sight(viewer.looks(presser.trying()));
            } catch (RuntimeException e) {
                e.printStackTrace();
            }
        }
    }

    private interface Work<T> {
        T get();
    }

    private <T> T beside(Work<T> work) throws InterruptedException {
        List<T> out = Collections.synchronizedList(new ArrayList<T>());
        Thread t = group.thread("pkc-route-calm", () -> out.add(work.get()));
        t.start();
        t.join();
        return out.isEmpty() ? null : out.get(0);
    }

    private synchronized void tell(boolean smoothing) {
        progress.smoothing = smoothing;
        told.progress(progress);
    }

    private boolean stopped() {
        return stops > 0;
    }

    private boolean over() {
        return stops > 0 || pressEnds || hurries && ticks > 0 || spent();
    }

    private int bound() {
        int most = ask.most < RouteAsk.MOST_TICKS ? ask.most + 1 : 0;
        return ticks > 0 ? ticks : most;
    }

    private RouteEngine.Task task(int threads, BooleanSupplier over) {
        return new RouteEngine.Task(worlds[0], worlds.length == 1 ? null : worlds, origin, goal, threads, this::bound, over,
                work -> group.thread("pkc-route-hunt", work)).tells(viewer);
    }

    private synchronized void given() {
        Played old = RouteRows.play(ask.old, origin, worlds);
        Path way = new Path(old.keys, FacingTurn.followed(origin.yaw, old.yaws), turnBefore, 0, null);
        List<InputRow> rows = rows(task(way), way);
        if (rows == null || route(rows, worlds, UnaryOperator.identity()) == null) return;
        path = raw = way;
        gains(way.keys.length);
    }

    private void search() throws InterruptedException {
        Thread press = ask.presses ? task(1, this::over).beside(this::press) : null;
        if (ask.known != null) {
            Played known = RouteRows.play(ask.known, origin, worlds);
            if (goal.reached(known.probe(known.keys.length, worlds[0]))) lands(known.keys, known.yaws);
        }
        Thread given = ask.shortens ? task(1, this::over).beside(this::shorten) : null;
        BooleanSupplier ends = () -> over() || settled();
        hands = ask.threads;
        RouteEngine hops = new RouteHops(this::hands);
        Thread first = task(1, ends).beside(() -> hops.search(task(ask.threads, ends).until(() -> ticks == 0 && hops.firstPossibleTick() >= FAR_TICKS), this::lands));
        while (first.isAlive() && ticks == 0 && System.nanoTime() - began < ALONE_NANOS) first.join(LOOK_MILLIS);
        hands = 1;
        if (given != null) given.join();
        if (ticks == 0 && !over()) new RouteSteps().search(task(ask.threads, ends).with(() -> presser.needsAll() ? 1 : ask.threads).until(() -> ticks > 0 && (ticks <= FAR_TICKS || ticks < stepped)), this::steps);
        hands = ticks <= WHOLE_TICKS ? Math.max(1, ask.threads / 2) : 1;
        for (int known = 0; given == null && !pressed && ticks != known && !ends.getAsBoolean(); ) {
            Path from = best();
            known = from.keys.length;
            new StepShorten().shorten(task(Math.max(1, ask.threads - hands), ends), seeds -> seeds.take(from.keys, from.yaws), this::lands);
        }
        first.join();
        if (press != null) press.join();
    }

    private int hands() {
        return presser.needsAll() ? 1 : hands;
    }

    private void shorten() {
        Played old = RouteRows.play(ask.old, origin, worlds);
        BooleanSupplier over = () -> over() || cut.settled() && quiet(SHORTEN_QUIET_NANOS, 2L, SHORTEN_MOST_QUIET_NANOS) || quiet(SHORTEN_ENDS_NANOS, 0L, SHORTEN_ENDS_NANOS);
        for (Played way = old; way != null && cuts(way, over); way = played(path)) {
        }
        int half = Math.max(1, ask.threads / 2);
        cut.spans(() -> ticks > 0 ? played(raw) : old, task(ask.threads, over), RouteHops::new, this::lands, ask.threads - half, () -> new StepShorten().shorten(task(half, over), seeds -> {
            Played now = ticks > 0 ? played(raw) : null;
            Played way = now == null ? old : now;
            return seeds.take(way.keys, way.yaws);
        }, this::lands));
    }

    private boolean cuts(Played way, BooleanSupplier over) {
        return cut.cut(way, ticks > 0 ? ticks : ask.old.size(), over, this::lands);
    }

    private synchronized Played played(Path way) {
        return pressed ? null : RouteRows.play(rows(task(way), way), origin, worlds);
    }

    private void press() {
        FastWorld[] plain = RouteWorld.stretched(worlds, RouteAsk.MOST_TICKS);
        RouteEngine.Task task = new RouteEngine.Task(plain[0], plain, origin, goal, (ask.threads + 1) / PRESS_SHARE, this::bound, () -> over() || !pressed && settled(),
                work -> group.thread("pkc-route-press", work));
        progress.nothingToPress = !presser.search(task, ask.pitch, back != null, ask.most < ask.old.size() ? known() : null, found -> found.clicks.length == 0 ? lands(found.keys, found.yaws) : lands(found, plain));
        pressEnds = pressed;
    }

    private RoutePresser.Known known() {
        Played old = RouteRows.play(ask.old, origin, worlds);
        double[] pitches = new double[ask.old.size()];
        Arrays.setAll(pitches, i -> RouteRows.pitchAfter(ask.pitch, ask.old.subList(0, i + 1)));
        int[] clicks = IntStream.range(0, pitches.length).filter(i -> ask.old.get(i).isKeyActive(InputRow.Key.RIGHT_CLICK)).toArray();
        return new RoutePresser.Known(old.keys, old.yaws, pitches, clicks);
    }

    private synchronized boolean lands(RoutePresser.Pressed found, FastWorld[] plain) {
        int size = found.keys.length;
        if (size > ask.most || ticks > 0 && (pressed ? size > ticks : size >= ticks)) return false;
        FastWorld[] seen = found.worlds.on(plain, 0);
        RouteEngine.Task task = new RouteEngine.Task(seen[0], seen, origin, goal, 1, () -> 0, this::stopped, Thread::new);
        List<InputRow> rows = rows(task, new Path(found.keys, found.yaws, turnBefore, 0, null));
        if (rows == null) return false;
        for (int i = 0; i < found.pitches.length; i++) {
            if (found.pitches[i] == null) continue;
            rows.get(i).setPitchLocked(true);
            rows.get(i).setPitch(found.pitches[i]);
        }
        for (int click : found.clicks) rows.get(click).setKeyActive(InputRow.Key.RIGHT_CLICK, true);
        Route route = route(rows, seen, after -> found.worlds.on(after, size));
        if (route == null) return false;
        route.clicks = found.clicks;
        for (BlockOverride b : found.blocks) {
            route.blocks.add(b.withTicks(b.startTick + ask.first, b.endTick == BlockOverride.NO_END ? b.endTick : b.endTick + ask.first));
        }
        pressed = true;
        gains(size);
        told.route(route);
        return true;
    }

    private boolean steps(int[] keys, float[] yaws) {
        stepped = keys.length;
        return lands(keys, yaws);
    }

    private synchronized boolean lands(int[] keys, float[] yaws) {
        if (keys.length > ask.most || ticks > 0 && keys.length > ticks) return false;
        Path fresh = new Path(keys, FacingTurn.followed(origin.yaw, yaws), turnBefore, 0, null);
        if (keys.length == ticks) {
            calmer.also(fresh);
            return false;
        }
        if (!offer(fresh)) {
            if (cut != null && !cutting) joins(fresh);
            return false;
        }
        path = raw = fresh;
        pressed = false;
        gains(keys.length);
        return true;
    }

    private void joins(Path refused) {
        List<InputRow> rows = rows(task(refused), refused);
        if (rows == null) return;
        long until = System.nanoTime() + CUT_NANOS;
        cutting = true;
        try {
            cuts(RouteRows.play(rows, origin, worlds), () -> over() || System.nanoTime() > until);
        } finally {
            cutting = false;
        }
    }

    private synchronized Path best() {
        return path;
    }

    private void gains(int size) {
        viewer.ends();
        gainedAt = System.nanoTime();
        ticks = size;
        notifyAll();
    }

    private long quietNanos() {
        return System.nanoTime() - gainedAt;
    }

    private boolean settled() {
        return quiet(LONG_QUIET_NANOS, 1L, LONG_MOST_QUIET_NANOS);
    }

    private boolean quiet(long least, long share, long most) {
        return ticks > 0 && quietNanos() > Math.min(most, least + share * (gainedAt - began));
    }

    private boolean offer(Path way) {
        int lead = way.middleTick;
        RouteEngine.Task task = task(way);
        List<InputRow> rows = rows(task, way);
        if (rows == null) return false;
        Route route = lead > 0 ? new Route() : route(rows, worlds, UnaryOperator.identity());
        if (route == null) return false;
        if (lead > 0) route.rows = rows;
        route.lead = lead;
        told.route(route);
        return true;
    }

    private RouteEngine.Task task(Path way) {
        return way.middleTick > 0 ? jointTask() : task(1, this::stopped);
    }

    private List<InputRow> rows(RouteEngine.Task task, Path way) {
        FastWorld[] seen = task.worlds == null ? worlds : task.worlds;
        List<InputRow> rows = new ArrayList<InputRow>(way.keys.length);
        float facing = task.origin().yaw;
        for (int i = 0; i < way.keys.length; i++) {
            float turn = RouteRows.turn(facing, FacingTurn.follow(facing, way.yaws[i]));
            facing += turn;
            InputRow row = RouteRows.blankLike(ask.template);
            RouteRows.press(row, way.keys[i]);
            if (turn != 0.0F) row.setYaw(turn);
            rows.add(row);
        }
        return goal.reached(RouteRows.play(rows, task.origin(), seen).probe(rows.size(), seen[0])) ? rows : null;
    }

    private Route route(List<InputRow> plain, FastWorld[] before, UnaryOperator<FastWorld[]> changes) {
        Route route = new Route();
        route.rows = plain;
        if (back == null) return route;
        Played played = RouteRows.play(plain, origin, before);
        boolean shorter = plain.size() < ticks;
        boolean improves = ask.most < ask.old.size();
        RowsBack.Fit now = back.fit(plain, played, before, changes.apply(later), improves || ask.smooths || fit != null && shorter, this::stopped);
        if (fit != null && ticks > 0 && now == null) return null;
        if ((improves || ask.smooths) && now == null && !back.lands(played, changes.apply(later))) {
            progress.missed = progress.missed == 0 ? plain.size() : Math.min(progress.missed, plain.size());
            return null;
        }
        fit = now;
        if (now == null) route.after = back.turned(played);
        return fitted(route, now);
    }

    private Route fitted(Route route, RowsBack.Fit fit) {
        if (fit != null) {
            route.rows = fit.route;
            route.after = fit.after;
            route.back = fit.ticks();
        }
        InputRow next = route.after.get(0);
        double pitch = RouteRows.pitchAfter(ask.pitch, ask.old) - RouteRows.pitchAfter(ask.pitch, route.rows);
        if (pitch != 0.0 && !next.isPitchLocked()) next.setPitch((float) ((next.getPitch() == null ? 0.0 : next.getPitch()) + pitch));
        return route;
    }

    private boolean smoothsFully() {
        return !ask.alone || hurries;
    }

    private void smooth() {
        int fullFor = 0;
        while (true) {
            Path now;
            boolean quick;
            synchronized (this) {
                while (true) {
                    quick = quickFor != ticks;
                    boolean closing = searchedUntil != 0L || stops > 0;
                    if (ticks > 0 && !pressed && (quick || smoothsFully() && fullFor != ticks && stops == 0)) {
                        long wait = quick ? quickFor > 0 && ticks > FAR_TICKS ? GAINS_COME_NANOS : 0L : QUIET_NANOS;
                        if (closing || quietNanos() >= wait) break;
                    } else if (closing) {
                        return;
                    }
                    try {
                        wait(LOOK_MILLIS);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                now = path;
                quickFor = ticks;
                if (!quick) fullFor = ticks;
            }
            calm(now, quick);
        }
    }

    private void calm(Path from, boolean quick) {
        int size = from.keys.length;
        tell(true);
        BooleanSupplier over = () -> stops > 0 || ticks != size || calmed(size);
        try {
            RowsBack.Fit joined = fit;
            if (joined == null) calmer.calm(task(quick ? 1 : Math.min(CALMERS, ask.threads), over), from, quick, (keys, yaws) -> calms(size, from.with(keys, yaws)));
            else back.calm(joined, task(1, over), turnBefore, later, (task, way, found) -> calmer.calm(task, way, quick, found), next -> calms(size, next));
        } catch (CancellationException stopped) {
            throw stopped;
        } catch (RuntimeException e) {
            e.printStackTrace();
        } finally {
            tell(false);
        }
    }

    private synchronized boolean calms(int size, Path calm) {
        boolean worse = ask.smooths && RouteCalmed.worth(task(path), calm) >= RouteCalmed.worth(task(path), path);
        if (ticks != size || pressed || worse || !offer(calm)) return false;
        path = calm;
        return true;
    }

    private synchronized boolean calms(int size, RowsBack.Fit next) {
        if (ticks != size || pressed) return false;
        fit = next;
        told.route(fitted(new Route(), next));
        return true;
    }

    private RouteEngine.Task jointTask() {
        FastWorld[] all = new FastWorld[ask.lead + worlds.length];
        for (int i = 0; i < all.length; i++) all[i] = worlds[Math.max(0, i - ask.lead)];
        long until = System.nanoTime() + JOINT_NANOS;
        return new RouteEngine.Task(worlds[0], worlds.length == 1 ? null : all, ask.leadStart.player(worlds[0], ask.template).following(), goal, 1, () -> 0,
                () -> stopped() || System.nanoTime() > until, work -> group.thread("pkc-route-calm", work));
    }

    private Path joint(Path way) {
        if (ask.lead == 0 || ask.lead + way.keys.length > JOINT_TICKS) return null;
        boolean rough = false;
        for (int i = 0; i < Math.min(ROUGH_TICKS, way.yaws.length); i++) {
            rough |= Math.abs(way.yaws[i] - (i == 0 ? origin.yaw : way.yaws[i - 1])) > ROUGH;
        }
        if (!rough) return null;
        List<InputRow> rows = RouteRows.copies(ask.before.subList(ask.before.size() - ask.lead, ask.before.size()));
        List<InputRow> own = rows(task(way), way);
        if (own == null) return null;
        rows.addAll(own);
        RouteEngine.Task task = jointTask();
        ConstraintGoal between = new ConstraintGoal(ask.between);
        FastWorld[] seen = task.worlds == null ? worlds : task.worlds;
        Played old = RouteRows.play(rows, task.origin(), seen);
        Path from = new Path(old.keys, old.yaws, 0.0F, ask.lead, between.region());
        Path[] best = {null};
        calmer.calm(task, from, false, (keys, yaws) -> {
            Path tried = from.with(keys, yaws);
            List<InputRow> made = rows(task, tried);
            if (made == null || !between.reached(RouteRows.play(made, task.origin(), seen).probe(ask.lead, worlds[0]))) return false;
            best[0] = tried;
            return true;
        });
        return best[0] != null && RouteCalmed.worth(task, best[0]) <= WORTH_IT * RouteCalmed.worth(task, from) ? best[0] : null;
    }
}
