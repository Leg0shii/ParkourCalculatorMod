package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.TickConstraints;
import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.goal.DistanceField;
import de.legoshi.parkourcalc.core.route.goal.RoutePatches;
import de.legoshi.parkourcalc.core.route.goal.RouteProbe;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.SimTrace;
import de.legoshi.parkourcalc.core.route.near.PlanSearch;
import de.legoshi.parkourcalc.core.route.smooth.CalmerLength;
import de.legoshi.parkourcalc.core.route.smooth.WaveRoute;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.BlockOverride;
import de.legoshi.parkourcalc.core.sim.BlockOverrides;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoubleSupplier;
import java.util.function.Function;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.Supplier;

final class RouteSearch extends RouteTas {

    private static final long REFUSED_NANOS = 3_000_000_000L;
    private static final int FIELD_MARGIN = 16;
    private static final int FIELD_BELOW = 24;
    private static final double EARLY_LEAST_SECONDS = 1.5;
    private static final double EARLY_PER_SECOND = 2.0;
    private static final double EARLY_MOST_SECONDS = 8.0;
    private static final long EARLY_QUIET_NANOS = 5000L * 1_000_000L;
    private static final int LONG_CALM_LIMIT = 8;
    private static final int CHECK_STEPS_FROM = 80;
    private static final long HEAP_POLL_NANOS = 500_000_000L;
    private static final double HEAP_SWAP_SHARE = 0.75;
    private static final double HEAP_STOP_SHARE = 0.92;
    private static final String HEAP_FULL = "Stopped: the game is almost out of memory";
    private static final String OWN_HEAP_FULL = "Stopped: the search used up its own memory, the game is fine";
    private static final long TRIM_ROW_NANOS = 200L * 1_000_000L;
    private static final long TRIM_PLAN_NANOS = 15_000L * 1_000_000L;
    private static final long TRIM_SWAP_NANOS = 3_000_000_000L;
    private static final long TRIM_LONG_ROW_NANOS = 400L * 1_000_000L;
    private static final long TRIM_LONG_QUIET_NANOS = 18_000L * 1_000_000L;

    private List<InputRow> laneBest;
    private volatile List<InputRow> firstRaw;
    private volatile FieldJob fieldJob;
    private volatile WaveRoute swapping;
    private long refusedSince;

    private static final String MOVES_DIFFERENTLY = "Route does not know how this game moves the player";
    private volatile boolean hunting;
    private volatile boolean portfolioStopped;
    private DistanceField field;
    private long expanded;
    private long baseElapsed;
    private int depth;
    private volatile FastRoute fast;
    private volatile Thread worker;
    private volatile Throwable workerError;
    private boolean heapStopped;
    private long heapReadAt;
    private DoubleSupplier heapShare = RouteHeap::shareInUse;
    private volatile List<InputRow> liveRows;
    private volatile boolean noWorldRead;
    private RoutePress buttonPress;
    private PressJob pressJob;
    private String pressNote = "";
    private BackJob backJob;
    private CheckJob checkJob;
    private CheckJob checked;
    private boolean checksInSteps;
    private RowsBack.Fit backFit;
    private boolean backHeld;
    private boolean backCalm;
    private boolean keptShown;
    private volatile boolean onlyCalm;
    private volatile float feedCame;
    private volatile List<RetryRow> retryStarts;
    private static final int PRESS_SHARE = 3;
    private static final String STILL_STOPPING = "The last search is still stopping, press again in a moment";
    private static final long LAST_RUN_WAIT_MILLIS = 500L;
    private List<Integer> retries;
    private volatile long findDeadline = Long.MAX_VALUE;
    private long airFirstNanos = 9_000_000_000L;
    private long retryNanos = 8_000_000_000L;
    private long retryTotalNanos = 24_000_000_000L;
    private long retryStarted;

    public RouteSearch(InputData inputData, AngleSolverState solverState, Simulator simulator,
                                 MinecraftAccess mc, IntFunction<Checkpoint> checkpointAt, Runnable ensureSimulated,
                                 IntConsumer onUserChange) {
        super(inputData, solverState, simulator, mc, checkpointAt, ensureSimulated, onUserChange);
    }

    private void noteResult() {
        boolean over = phase == Phase.FOUND || phase == Phase.FAILED;
        if (over && !resultNoted) {
            long rows = inputData.rowSignatureHash();
            resultRows = takenBack ? ~rows : rows;
            failedSignature = tasSignature();
        }
        resultNoted = over;
        takenBack = false;
        if (phase == Phase.RUNNING && liveTicks != gainTicks) {
            gainTicks = liveTicks;
            elapsedSeconds();
        }
    }

    private void startPress() {
        if (!pressesButtons.getAsBoolean() || fast == null || spanFirst < 0) return;
        final FastRoute f = fast;
        final InputRow template = templateAt(searchEnd);
        final ConstraintGoal g = goal;
        final DistanceField at = field;
        FastWorld[] timeline = f.timeline(searchPatches, searchEnd, MAX_TICKS);
        final FastWorld base = timeline != null ? timeline[0] : f.world;
        Float pitch = pitchAt.apply(searchEnd);
        buttonPress = new RoutePress(base, timeline, RouteRows.planStart(f, template), g,
                worlds -> new WaveRoute(worlds[0], f.start, g, at, template).timeline(worlds), searchEnd,
                pitch == null ? 0f : pitch, Math.max(1, leadingWorkers() / PRESS_SHARE), MAX_TICKS, this::pressLimit);
        buttonPress.start(crew);
    }

    private int pressLimit() {
        int shown = feed.ticks();
        if (spanCap == Integer.MAX_VALUE) return shown;
        return shown > 0 ? Math.min(shown, spanCap + 1) : spanCap + 1;
    }

    private void stopPress() {
        RoutePress p = buttonPress;
        if (p != null) p.cancel();
    }

    private boolean pressing(boolean changed) {
        RoutePress p = buttonPress;
        if (p == null) return false;
        boolean running = p.running();
        RoutePress.Found found = pressJob == null && afterJob == null ? p.take() : null;
        RowsBack back = rowsBack;
        if (found != null && back != null) {
            pressJob = new PressJob(back, fast, found, goal, () -> rowsBack != back);
        } else if (found != null && !changed) {
            showPress(found, null);
        }
        PressJob job = pressJob;
        if (job != null && !job.thread.isAlive()) {
            pressJob = null;
            if (!changed) showPress(job.found, job.fit);
        }
        if (running || pressJob != null || p.waiting()) return true;
        pressNote = p.note();
        nothingToPress = p.nothingToPress();
        stage("press [" + pressNote + "]", System.nanoTime(), 0, pressedAt < 0 ? 0 : liveTicks);
        buttonPress = null;
        if (pressedAt >= 0 && feed.ticks() == 0) {
            stopPortfolio();
        }
        return false;
    }

    private final class PressJob {
        final RoutePress.Found found;
        final Thread thread;
        volatile RowsBack.Fit fit;

        PressJob(RowsBack back, FastRoute from, RoutePress.Found found, ConstraintGoal goal, BooleanSupplier stopped) {
            this.found = found;
            thread = crew.urgent("pkc-route-back", () -> fit = found.after(back, from).fit(Collections.singletonList(found.rows), goal::reached, stopped));
            thread.start();
        }
    }

    private void showPress(RoutePress.Found found, RowsBack.Fit fit) {
        if (found.rows.size() > spanCap || backHeld && (fit == null || found.rows.size() == liveTicks && backCalm && !fit.calm())) return;
        if (liveTicks > 0 && (pressedAt >= 0 ? found.rows.size() > liveTicks : found.rows.size() >= liveTicks)) return;
        final BlockOverrides blocks = new BlockOverrides();
        List<BlockOverride> all = new ArrayList<BlockOverride>(searchOverrides);
        all.addAll(found.blocks);
        blocks.replaceAll(all);
        RoutePatches patches = row -> blocks.patchesAtRow(row);
        final FastRoute f = fast;
        final Checkpoint cp = searchStart;
        final int index = searchEnd;
        final ConstraintGoal g = goal;
        String failed = mc.runOnServerThread(() -> f.verify(simulator, cp, found.rows, patches, index, g));
        stage(failed == null ? "press verified" : "press refused: " + failed, System.nanoTime(), 0, found.rows.size());
        if (failed != null) return;
        dropPress();
        place(found.rows, "button");
        backFit = fit;
        steerBack(found.rows, searchEnd);
        pressBlocks = found.blocks;
        pressedAt = found.clicks[0];
        pressClicks = found.clicks;
        List<BlockOverride> live = new ArrayList<BlockOverride>(inputData.getBlockOverrides().all());
        live.addAll(pressBlocks);
        inputData.getBlockOverrides().replaceAll(live);
        onUserChange.accept(searchEnd);
        rowsSignature = tasSignature();
    }

    int[] pressedClicks() {
        return pressedAt < 0 ? new int[0] : pressClicks.clone();
    }

    List<BlockOverride> pressedBlocks() {
        return new ArrayList<BlockOverride>(pressBlocks);
    }

    void joins(int lead) {
        if (phase != Phase.RUNNING) return;
        TickConstraints landing = solverState.tickConstraintsOrNull(endAt);
        joinStart = checkpointAt.apply(endAt - lead);
        if (landing == null || joinStart == null) return;
        joinBetween = new ConstraintGoal(landing.getConstraints());
        joinLead = lead;
    }

    private int mostThreads;
    private long pausedAt;
    private volatile List<InputRow> planHint;

    void setMost(int threads) {
        mostThreads = threads;
    }

    private void limit(RunGroup own, int threads) {
        own.limit(mostThreads > 0 && (threads <= 0 || threads > mostThreads) ? mostThreads : threads);
    }

    void hint(List<InputRow> rows) {
        hint = rows.isEmpty() ? null : rows;
    }

    boolean lookingForCalmer() {
        return longerJob != null;
    }

    public int depth() {
        return depth;
    }

    public long expanded() {
        return expanded;
    }

    void setFastThreads(int threads) {
        fastThreads = Math.max(0, threads);
    }

    @Override
    int allWorkers() {
        if (fastThreads > 0) return fastThreads;
        return workersOn(Runtime.getRuntime().availableProcessors());
    }

    public void shorten(int first, int last) {
        if (!canShorten()) return;
        leaveSpan();
        freesMiddle = false;
        forgetAfter();
        endWarmup();
        mode = Mode.SHORTEN;
        insertedAt = -1;
        joint = null;
        replaced = 0;
        retries = null;
        findDeadline = Long.MAX_VALUE;
        trimFirst = first;
        trimFrom = last - first + 1;
        elapsedNanos = 0;
        expanded = 0;
        depth = 0;
        foundTicks = 0;
        String refused = lastRunOver() ? trimRefusal(first, last) : STILL_STOPPING;
        if (refused != null) {
            fail(refused);
            return;
        }
        ensureSimulated.run();
        Checkpoint cp = checkpointAt.apply(first);
        if (cp == null) {
            fail("The simulation does not reach Start yet");
            return;
        }
        final List<InputRow> human = new ArrayList<InputRow>(trimFrom);
        for (int i = first; i <= last; i++) human.add(inputData.get(i).copy());
        final RoutePatches p = frozenPatches();
        final RouteProbe end = ground.played(human, cp, p, first);
        ConstraintGoal g = trimGoal(last + 1, end);
        if (g == null) {
            fail("Your path is in the air at End. Pick a tick on the ground or put X or Z constraints on it");
            return;
        }
        if (!g.reached(end)) {
            fail("Your rows do not reach the goal at End. Recalculate can search a way there");
            return;
        }
        goal = g;
        trimEndYaw = end.yaw;
        Vec3dCore startPos = ground.startPosition(cp);
        if (!FastRoute.inReach(startPos, goal.region())) {
            fail(TOO_FAR);
            return;
        }
        field = null;
        searchStart = cp;
        searchEnd = first;
        searchPatches = p;
        final AABB region = goal.region();
        final FastRoute.Start from = mc.runOnServerThread(() -> FastRoute.Start.read(simulator, cp));
        fast = null;
        failure = null;
        phase = Phase.RUNNING;
        resultNoted = false;
        gainTicks = 0;
        trimStarted = System.nanoTime();
        searchStartedNanos = trimStarted;
        resetOffers(trimFrom);
        rowsSignature = tasSignature();
        userStopped = false;
        stops = 0;
        runLogPending = true;
        spent = true;
        heapStopped = false;
        RouteHeap.mark();
        firstFoundNanos = 0L;
        synchronized (stages) {
            stages.setLength(0);
        }
        launchTrim(human, startPos, from);
    }

    private void launchTrim(final List<InputRow> human, final Vec3dCore startPos, final FastRoute.Start from) {
        final FastRoute read = fast;
        final int index = searchEnd;
        final RoutePatches patches = searchPatches;
        final ConstraintGoal g = goal;
        final InputRow template = human.get(0);
        feedTemplate = template;
        feedCame = turnBefore(index);
        workerError = null;
        portfolioStopped = false;
        noWorldRead = false;
        worker = crew.thread("pkc-route-shorten", () -> {
            FastRoute f = read != null ? read : worldFor(from, g.region(), patches, index);
            if (f != null) trimWorker(human, f, index, patches, g, template, startPos);
        });
        worker.start();
    }

    private FastRoute worldFor(FastRoute.Start from, AABB region, RoutePatches patches, int row) {
        long t0 = System.nanoTime();
        SimTrace.enter("snapshot");
        try {
            FastRoute f = mc.runOnServerThread(() -> FastRoute.build(mc, from, region, patches, row, MAX_TICKS));
            noWorldRead = f == null;
            fast = f;
            stage("snapshot", t0, 0, 0);
            return f;
        } catch (Throwable t) {
            workerError = failure(t);
            return null;
        } finally {
            SimTrace.enter(null);
        }
    }

    private void pollTrim() {
        boolean changed = tasSignature() != rowsSignature;
        if (changed) {
            stopPortfolio();
        }
        elapsedNanos = System.nanoTime() - trimStarted;
        if (!changed) publishTrim();
        if (worker != null && worker.isAlive()) return;
        if ((!portfolioStopped || userStopped) && tasSignature() == rowsSignature) publishTrim();
        if (changed) {
            backJob = null;
            checkJob = null;
        }
        if (backJob != null || checkJob != null || !changed && (rowsBack != null || afterJob != null || checksInSteps) && feed.waiting()) return;
        if (noWorldRead) {
            fail("Improve does not work on this Minecraft version yet");
            return;
        }
        if (liveTicks > 0) {
            if (!changed) offerCalmerPath(trimFirst);
            takenBack = changed;
            phase = Phase.FOUND;
            failure = null;
            return;
        }
        if (tasSignature() != rowsSignature) {
            fail("Stopped: the TAS changed");
            return;
        }
        if (workerError != null) {
            fail("Shortening failed: " + workerError);
            return;
        }
        fail("No shorter path found");
    }

    private final class LongerJob {
        final int first;
        final List<InputRow> shortest;
        final double[] now;
        final CalmerLength.Result longer;
        final Thread thread;
        volatile RowsBack.Fit fit;

        LongerJob(int first, List<InputRow> shortest, double[] now, CalmerLength.Result longer, RowsBack back, ConstraintGoal goal,
                  BooleanSupplier stopped) {
            this.first = first;
            this.shortest = shortest;
            this.now = now;
            this.longer = longer;
            thread = crew.urgent("pkc-route-back", () -> fit = back.fit(Collections.singletonList(longer.rows), goal::reached, stopped));
            thread.start();
        }
    }

    private LongerJob longerJob;

    private void offerCalmerPath(int first) {
        CalmerLength.Result longer = feed.longer();
        if (longer == null || fast == null || longer.rows.size() <= liveTicks || first + liveTicks > inputData.size()) return;
        List<InputRow> shortest = RouteRows.copies(inputData.getRows().subList(first, first + liveTicks));
        double[] now = waveOn(feedTemplate).turns(shortest);
        if (!CalmerLength.worthATick(longer.turns, now) || verify(longer.rows) != null) return;
        RowsBack back = rowsBack;
        if (back == null) {
            offerPath(first, shortest, now, longer.rows, longer.turns, null);
            return;
        }
        back.start(fast);
        longerJob = new LongerJob(first, shortest, now, longer, back, goal, () -> rowsBack != back);
    }

    private void settleLonger() {
        LongerJob job = longerJob;
        if (job == null || job.thread.isAlive()) return;
        longerJob = null;
        if (phase != Phase.FOUND || tasSignature() != rowsSignature) return;
        if (backHeld && (job.fit == null || backCalm && !job.fit.calm())) return;
        offerPath(job.first, job.shortest, job.now, job.longer.rows, job.longer.turns, job.fit);
    }

    void offerPath(int first, List<InputRow> shortest, double[] now, List<InputRow> longer, double[] turns, RowsBack.Fit fit) {
        boolean later = mode == Mode.SHORTEN || spanFirst >= 0;
        int next = first + shortest.size();
        int kept = later && !isClosing(next) ? Math.min(RowsBack.touched(), inputData.size() - next) : 0;
        List<InputRow> after = RouteRows.copies(inputData.getRows().subList(next, next + kept));
        List<InputRow> moved = RouteRows.copies(longer);
        moved.addAll(RouteRows.copies(after));
        if (kept > 0) turnAfter(moved, longer.size(), first, shortest, longer, fit);
        List<InputRow> joined = RouteRows.copies(moved.subList(0, longer.size()));
        double[] seen = fit == null ? turns : waveOn(feedTemplate).turns(joined);
        if (fit != null && !CalmerLength.worthATick(seen, now)) return;
        List<BlockOverride> overrides = new ArrayList<BlockOverride>(inputData.getBlockOverrides().all());
        PathChoice choice = new PathChoice();
        choice.first = first;
        choice.paths.add(new Path(now, shortest, after, overrides, backTicks));
        choice.paths.add(new Path(seen, joined, RouteRows.copies(moved.subList(longer.size(), moved.size())),
                later ? RouteRows.shifted(overrides, first, next - 1, longer.size()) : overrides, fit == null ? 0 : fit.ticksAfter()));
        pathChoice = choice;
        rowsSignature = tasSignature();
    }

    private boolean smoothsJoint() {
        if (joinLead == 0 || stops > 1 || pressedAt >= 0 || fast == null) return false;
        int next = searchEnd + liveTicks;
        if (next < inputData.size() && !isClosing(next)) return false;
        List<InputRow> all = inputData.getRows();
        List<InputRow> route = all.subList(searchEnd, next);
        if (joinLead + liveTicks > RouteJoint.MOST_TICKS || !RouteJoint.rough(route)) return false;
        int first = searchEnd - joinLead;
        List<InputRow> longer = null;
        CalmerLength.Result calmer = feed.longer();
        if (calmer != null && calmer.rows.size() > liveTicks && verify(calmer.rows) == null) {
            longer = RouteRows.copies(all.subList(first, searchEnd));
            longer.addAll(RouteRows.copies(calmer.rows));
        }
        joining = new RouteJoint(mc, simulator, joinStart, first, joinLead, RouteRows.copies(all.subList(first, next)), longer,
                searchPatches, joinBetween, goal, workerCount(), crew);
        joinLead = 0;
        joinSignature = rowsSignature;
        joining.begin();
        return true;
    }

    @Override
    void turnRows(int first, int lead, List<InputRow> rows) {
        List<InputRow> all = inputData.getRows();
        RouteRows.copies(all.subList(first + lead, first + rows.size()));
        List<InputRow> fresh = RouteRows.copies(rows);
        for (int i = 0; i < fresh.size(); i++) all.set(first + i, fresh.get(i));
        liveRows = rows.subList(lead, rows.size());
        turnedBefore = lead;
    }

    private void turnAfter(List<InputRow> all, int next, int first, List<InputRow> shortest, List<InputRow> longer, RowsBack.Fit fit) {
        RowsBack back = rowsBack;
        if (back != null) back.putOld(all, next);
        double facing = back != null ? back.endYaw : ground.played(shortest, searchStart, searchPatches, first).yaw;
        InputRow after = all.get(next);
        double shift = facing - ground.played(longer, searchStart, searchPatches, first).yaw;
        if (shift != 0.0 && !after.isYawLocked()) after.setYaw((float) ((after.getYaw() == null ? 0.0 : after.getYaw()) + shift));
        if (fit != null) fit.write(all, 0);
    }

    @Override
    public void showPath(int path) {
        PathChoice choice = pathChoice();
        if (choice == null || path == choice.shown || path < 0 || path >= choice.paths.size()) return;
        Path to = choice.paths.get(path);
        List<InputRow> fresh = RouteRows.copies(to.rows);
        int first = choice.first;
        int current = choice.ticks(choice.shown);
        int same = Math.min(current, fresh.size());
        List<InputRow> all = inputData.getRows();
        for (int i = 0; i < same; i++) all.set(first + i, fresh.get(i));
        if (fresh.size() > same) {
            all.addAll(first + same, fresh.subList(same, fresh.size()));
            solverState.onRowsInserted(first + same, fresh.size() - same, inputData.size());
        } else if (current > same) {
            List<Integer> drop = new ArrayList<Integer>(current - same);
            for (int i = first + current - 1; i >= first + same; i--) drop.add(i);
            inputData.removeRows(drop);
            solverState.onRowsRemoved(drop);
        }
        int next = first + fresh.size();
        for (int i = 0; i < to.after.size(); i++) all.set(next + i, to.after.get(i).copy());
        inputData.getBlockOverrides().replaceAll(to.overrides);
        choice.shown = path;
        liveTicks = fresh.size() - choice.lead;
        foundTicks = liveTicks;
        if (mode == Mode.SHORTEN) fresh.size();
        liveRows = to.rows.subList(choice.lead, to.rows.size());
        backTicks = to.ticksBack;
        if (spanFirst >= 0) spanCurrent = liveTicks;
        if (mode == Mode.ROUTE) rememberWritten();
        onUserChange.accept(first);
        rowsSignature = tasSignature();
        resultNoted = false;
    }

    @Override
    void press() {
        endWarmup();
        mode = Mode.ROUTE;
        searchStartedNanos = System.nanoTime();
        String was = SimTrace.enter("setup");
        try {
            begin();
        } finally {
            SimTrace.enter(was);
        }
    }

    double coreSeconds() {
        return crew.coreSeconds();
    }

    void pause() {
        if (pausedAt != 0L || phase != Phase.RUNNING) return;
        pausedAt = System.nanoTime();
        crew.running().pause(true);
    }

    private void wake() {
        if (pausedAt == 0L) return;
        long slept = System.nanoTime() - pausedAt;
        pausedAt = 0L;
        searchStartedNanos += slept;
        if (findDeadline != Long.MAX_VALUE) findDeadline += slept;
        crew.running().pause(false);
    }

    void free(int threads) {
        wake();
        freedAt = System.nanoTime();
        mostThreads = 0;
        setFastThreads(threads);
        if (!limits()) crew.running().limit(0);
    }

    private void endWarmup() {
        warmupCancel.set(true);
        if (warming.alive() > 0) warming.halt();
    }

    private boolean lastRunOver() {
        Thread w = worker;
        if (w == null || !w.isAlive()) return true;
        if (phase != Phase.RUNNING || userStopped) crew.running().halt();
        try {
            w.join(LAST_RUN_WAIT_MILLIS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        return !w.isAlive();
    }

    private void begin() {
        if (!lastRunOver()) {
            fail(STILL_STOPPING);
            return;
        }
        synchronized (stages) {
            stages.setLength(0);
        }
        firstFoundNanos = 0L;
        insertedAt = -1;
        resetOffers(Integer.MAX_VALUE);
        userStopped = false;
        stops = 0;
        runLogPending = true;
        spent = true;
        heapStopped = false;
        RouteHeap.mark();
        joint = null;
        boolean span = spanFirst >= 0;
        oldPress = span ? pressedIn(spanFirst, spanFirst + spanRows - 1) : Collections.<BlockOverride>emptyList();
        String refused = span ? spanRefusal(spanFirst, spanFirst + spanRows - 1) : null;
        if (refused != null) {
            fail(refused);
            return;
        }
        ensureSimulated.run();
        int e = span ? spanFirst : startIndex();
        if (!span && e < endIndex()) joint = solverState.tickConstraints(e).copy().getConstraints();
        Checkpoint cp = checkpointAt.apply(e);
        if (cp == null) {
            fail("The simulation does not reach Start yet");
            return;
        }
        ConstraintGoal plain = span ? spanGoal(cp) : new ConstraintGoal(solverState.tickConstraintsOrNull(endIndex()).getConstraints());
        if (plain == null) {
            fail("End needs X or Z constraints, or rows before it that land there");
            return;
        }
        RouteProbe from = mc.runOnServerThread(() -> {
            simulator.restoreCheckpoint(cp);
            return RouteProbe.read(simulator);
        });
        Vec3dCore startPos = from.position;
        if (!FastRoute.inReach(startPos, plain.region())) {
            fail(TOO_FAR);
            return;
        }
        String unloaded = RouteChunks.refusal(mc, startPos, plain.region());
        if (unloaded != null) {
            fail(unloaded);
            return;
        }
        startsInAir = ground.inAir(from);
        goal = new ConstraintGoal(plain.constraints(), ground.surfaceHint(plain.region(), startPos.y));
        searchPatches = span ? frozenPatches(live -> RouteRows.shifted(beforeOld(live), spanFirst, spanFirst + spanRows - 1, MAX_TICKS)) : frozenPatches();
        List<BlockOverride> live = inputData.getBlockOverrides() == null ? Collections.<BlockOverride>emptyList()
                : new ArrayList<BlockOverride>(inputData.getBlockOverrides().all());
        searchOverrides = span ? RouteRows.shifted(beforeOld(live), spanFirst, spanFirst + spanRows - 1, MAX_TICKS) : live;
        stopPress();
        buttonPress = null;
        pressJob = null;
        pressBlocks = Collections.emptyList();
        pressedAt = -1;
        pressNote = "";
        nothingToPress = false;
        endAt = e;
        searchEnd = e;
        searchStart = cp;
        readJoint(e);
        replaced = 0;
        retries = null;
        firstSource = "";
        rowsSignature = tasSignature();
        failure = null;
        expanded = 0;
        elapsedNanos = 0;
        baseElapsed = 0;
        depth = 0;
        hunting = false;
        fast = null;
        refusedSince = 0L;
        refusalNoted = false;
        phase = Phase.RUNNING;
        resultNoted = false;
        gainTicks = 0;
        planHint = null;
        List<InputRow> first = hint;
        hint = null;
        planHint = fewer || mode != Mode.ROUTE ? null : first;
        final long fieldStart = System.nanoTime();
        final Vec3dCore from0 = startPos;
        final AABB region = goal.region();
        final FieldJob job = new FieldJob(e, cp, fieldStart);
        Thread t = crew.thread("pkc-route-field", () -> {
            SimTrace.enter("field");
            try {
                job.field = mc.runOnServerThread(() -> DistanceField.build(ground.worldGrid(), from0, region, FIELD_MARGIN, FIELD_BELOW,
                        new DistanceField.Costs()));
            } catch (Throwable x) {
                job.error = x;
            } finally {
                SimTrace.enter(null);
            }
        });
        job.thread = t;
        final FastRoute.Start start = mc.runOnServerThread(() -> FastRoute.Start.read(simulator, cp));
        job.look = lookAround(start, region, searchPatches, e, f -> job.fast = f);
        fieldJob = job;
        t.start();
    }

    private String oldRowsStay() {
        int best = feed.ticks();
        return best > 0 && best < Integer.MAX_VALUE
                ? String.format(Locale.ROOT, "The shortest new route has %d ticks, your %d ticks stay", best, spanRows)
                : String.format(Locale.ROOT, "No route of %d ticks or less found, your rows stay", spanRows);
    }

    private final class BackJob {
        final RouteFeed.Candidate candidate;
        final Thread thread;
        volatile RowsBack.Fit fit;

        BackJob(RowsBack back, RouteFeed.Candidate candidate, ConstraintGoal goal, BooleanSupplier stopped,
                BooleanSupplier patient) {
            this.candidate = candidate;
            List<List<InputRow>> choices = new ArrayList<List<InputRow>>(candidate.choices);
            if (!candidate.same) choices.add(candidate.plain);
            thread = crew.urgent("pkc-route-back", () -> fit = back.fit(choices, goal::reached, stopped, patient));
            thread.start();
        }
    }

    private final class CheckJob {
        final RouteFeed.Candidate candidate;
        final FastRoute.Check check;
        final long began = System.nanoTime();

        CheckJob(RouteFeed.Candidate candidate, FastRoute.Check check) {
            this.candidate = candidate;
            this.check = check;
        }

        boolean step() {
            return mc.runOnServerThread(() -> check.step(simulator, CHECK_STEP_NANOS));
        }
    }

    private RouteFeed.Candidate taken() {
        CheckJob job = checkJob;
        if (job == null) {
            RouteFeed.Candidate c = fitted();
            job = c == null ? null : checkFor(c);
            if (job == null) return c;
            checkJob = job;
            checksInSteps = true;
        }
        if (!job.step()) return null;
        checkJob = null;
        checked = job;
        return job.candidate;
    }

    private CheckJob checkFor(RouteFeed.Candidate c) {
        checked = null;
        if (fast == null || c.plain.size() < CHECK_STEPS_FROM) return null;
        if (liveTicks > 0 && (c.same ? c.plain.size() > liveTicks : c.plain.size() >= liveTicks)) return null;
        RowsBack.Fit fit = backFit;
        List<InputRow> rows = fit != null ? fit.rows : c.choices.isEmpty() ? c.plain : c.choices.get(0);
        return new CheckJob(c, fast.new Check(searchStart, rows, searchPatches, searchEnd, goal));
    }

    private RouteFeed.Candidate fitted() {
        if (afterJob != null) return null;
        RowsBack back = rowsBack;
        if (back == null) return feed.take();
        BackJob job = backJob;
        if (job == null) {
            RouteFeed.Candidate c = feed.take();
            if (c != null && (fast == null || liveTicks == 0 && c.plain.size() > spanCap)) return c;
            if (c != null) back.start(fast);
            if (c == null) return null;
            final boolean keeps = backHeld && c.plain.size() < liveTicks;
            backJob = new BackJob(back, c, goal, () -> rowsBack != back, () -> keeps && !portfolioStopped && !feed.waiting());
            return null;
        }
        if (job.thread.isAlive()) return null;
        backJob = null;
        backFit = job.fit;
        stage(back.note(), System.nanoTime(), job.candidate.plain.size(), job.candidate.plain.size());
        return job.candidate;
    }

    private boolean losesReturn(RouteFeed.Candidate c) {
        if (rowsBack == null || !backHeld) return false;
        if (c.plain.size() < liveTicks) return backFit == null;
        return c.same && (backFit == null || backCalm && !backFit.calm());
    }

    @Override
    void steerBack(List<InputRow> rows, int first) {
        RowsBack back = rowsBack;
        if (back == null) return;
        RowsBack.Fit fit = backFit;
        backFit = null;
        backHeld = fit != null && fit.rows == rows;
        backCalm = backHeld && fit.calm();
        backTicks = backHeld ? fit.ticksAfter() : 0;
        if (backHeld) fit.write(inputData.getRows(), first);
    }

    @Override
    void forgetAfter() {
        afterJob = null;
        rowsBack = null;
        backJob = null;
        checkJob = null;
        checked = null;
        checksInSteps = false;
        backFit = null;
        backHeld = false;
        keptShown = false;
        backTicks = 0;
    }

    @Override
    void rememberAfter(int first, int next, RoutePatches patches) {
        forgetAfter();
        if (next >= inputData.size() || isClosing(next)) return;
        Checkpoint end = checkpointAt.apply(next);
        RoutePatches was = frozenPatches();
        RoutePatches stays = oldPress.isEmpty() ? was : frozenPatches(this::beforeOld);
        Supplier<RowsBack> reads = RowsBack.ask(mc, simulator, end, inputData.getRows(), first, next, patches, was, stays, placeAt);
        if (reads != null) afterJob = new AfterJob(reads);
        else rowsBack = RowsBack.of(mc, simulator, end, inputData.getRows(), first, next, patches, was, stays);
    }

    private Thread lookAround(FastRoute.Start start, AABB region, RoutePatches patches, int row, Consumer<FastRoute> ready) {
        Thread t = crew.thread("pkc-route-snapshot", () -> {
            SimTrace.enter("snapshot");
            long t0 = System.nanoTime();
            try {
                ready.accept(mc.runOnServerThread(() -> FastRoute.build(mc, start, region, patches, row, MAX_TICKS)));
                stage("snapshot", t0, 0, 0);
            } catch (RuntimeException ignored) {
            } finally {
                SimTrace.enter(null);
            }
        });
        t.start();
        return t;
    }

    private static final class FieldJob {
        final int end;
        final Checkpoint cp;
        final long started;
        Thread thread;
        Thread look;
        volatile DistanceField field;
        volatile FastRoute fast;
        volatile Throwable error;

        FieldJob(int end, Checkpoint cp, long started) {
            this.end = end;
            this.cp = cp;
            this.started = started;
        }
    }

    private static boolean over(Thread t) {
        if (t.isAlive()) {
            try {
                t.join(1L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
        return !t.isAlive();
    }

    private boolean pollField() {
        FieldJob job = fieldJob;
        if (job == null) return false;
        if (!over(job.thread) || !over(job.look)) return true;
        fieldJob = null;
        if (!userStopped && (job.error != null || job.field == null)) {
            fail("Route search failed: " + job.error);
            return true;
        }
        if (userStopped) {
            fail("Stopped");
            return true;
        }
        if (tasSignature() != rowsSignature || startIndex() != endAt) {
            fail("Stopped: the TAS changed");
            return true;
        }
        field = job.field;
        String was = SimTrace.enter("setup");
        try {
            finishBegin(job.end, job.cp, job.started, job.fast);
        } finally {
            SimTrace.enter(was);
        }
        return true;
    }

    private void finishBegin(int e, Checkpoint cp, long fieldStart, FastRoute seen) {
        stage("field", fieldStart, 0, 0);
        readRetryRows();
        boolean capped = startsInAir && !retryRange().isEmpty();
        if (!startAt(e, cp, capped ? System.nanoTime() + airFirstNanos : Long.MAX_VALUE, seen)) return;
        startPress();
    }

    private boolean startAt(int row, Checkpoint cp, long deadline, FastRoute seen) {
        searchStart = cp;
        searchEnd = row;
        replaced = endAt - row + spanRows;
        findDeadline = deadline;
        fast = seen;
        if (seen == null) {
            final RoutePatches p = searchPatches;
            final AABB region = goal.region();
            long snapshotStart = System.nanoTime();
            String was = SimTrace.enter("snapshot");
            fast = mc.runOnServerThread(() -> FastRoute.build(mc, simulator, cp, region, p, row, MAX_TICKS));
            SimTrace.enter(was);
            stage("snapshot", snapshotStart, 0, 0);
        }
        if (fast == null || !fastPlaysLikeTheGame()) {
            hunting = false;
            fail(MOVES_DIFFERENTLY);
            return false;
        }
        baseElapsed = elapsedNanos;
        launch();
        return true;
    }

    private List<Integer> retryRange() {
        List<Integer> rows = new ArrayList<Integer>();
        if (spanFirst >= 0 && phase == Phase.RUNNING) return rows;
        int lo = Math.max(0, endAt - RETRY_ROWS);
        for (int i = endAt - 1; i >= lo; i--) {
            InputRow r = inputData.get(i);
            if (r.isKeyActive(InputRow.Key.LEFT_CLICK) || r.isKeyActive(InputRow.Key.RIGHT_CLICK)
                    || r.isKeyActive(InputRow.Key.CLOSE_INVENTORY) || r.isTeleportEnabled()) {
                break;
            }
            rows.add(i);
        }
        return rows;
    }

    private static final class RetryRow {
        final int row;
        final boolean air;

        RetryRow(int row, Checkpoint cp, FastRoute.Start start, InputRow template, boolean air) {
            this.row = row;
            this.air = air;
        }
    }

    private void readRetryRows() {
        List<Integer> rows = retryRange();
        List<RetryRow> out = new ArrayList<RetryRow>(rows.size());
        for (final int row : rows) {
            final Checkpoint cp = checkpointAt.apply(row);
            if (cp == null) continue;
            final InputRow template = inputData.get(Math.max(0, row - 1)).copy();
            out.add(mc.runOnServerThread(() -> {
                FastRoute.Start start = FastRoute.Start.read(simulator, cp);
                return new RetryRow(row, cp, start, template, ground.inAir(RouteProbe.read(simulator)));
            }));
        }
        retryStarts = out;
    }

    private List<Integer> retryOrder() {
        List<RetryRow> known = retryStarts;
        if (known == null) return new ArrayList<Integer>();
        List<Integer> order = new ArrayList<Integer>(known.size() + 1);
        for (RetryRow r : known) if (!r.air) order.add(r.row);
        for (RetryRow r : known) if (r.air) order.add(r.row);
        return order;
    }

    private boolean retryEarlier() {
        if (spanFirst >= 0 || userStopped || tasSignature() != rowsSignature || startIndex() != endAt) return false;
        boolean endCapped = retries == null && findDeadline != Long.MAX_VALUE;
        if (retries == null) {
            retries = retryOrder();
            retryStarted = System.nanoTime();
            if (endCapped) retries.add(endAt);
        }
        if (System.nanoTime() - retryStarted > retryTotalNanos && retries.contains(endAt)) {
            retries.clear();
            retries.add(endAt);
        }
        while (!retries.isEmpty()) {
            int row = retries.remove(0);
            Checkpoint cp = checkpointAt.apply(row);
            if (cp == null) continue;
            final Checkpoint at = cp;
            RouteProbe from = mc.runOnServerThread(() -> {
                simulator.restoreCheckpoint(at);
                return RouteProbe.read(simulator);
            });
            startsInAir = ground.inAir(from);
            return startAt(row, cp, row == endAt ? Long.MAX_VALUE : System.nanoTime() + retryNanos, null);
        }
        return false;
    }

    @Override
    public void cancel() {
        wake();
        stopRun(false);
    }

    private void stopRun(boolean calmGoesOn) {
        if (phase == Phase.RUNNING) {
            stops++;
            long now = System.nanoTime();
            haltAt = calmGoesOn ? now + MEMORY_GRACE_NANOS : stops > 1 ? now : now + (feed.ticks() >= LONG_CALM_TICKS ? LONG_CALM_GRACE_NANOS : feed.ticks() > 0 ? CALM_GRACE_NANOS : STOP_GRACE_NANOS);
            if (stoppedAt == 0L) stoppedAt = now;
            if (!quiet) System.out.println(String.format(Locale.ROOT, "[PKC-ROUTE] stop %d %s at %.1fs, %d threads, %d of them working", stops,
                    calmGoesOn ? "for memory" : "pressed", (now - searchStartedNanos) / 1e9, crew.running().alive(), crew.running().working()));
        }
        userStopped = true;
        stopPress();
        stopSearches();
        if (!calmGoesOn) feed.stop(true);
        if (!calmGoesOn && joining != null) joining.cancel();
    }

    public void onDocumentReplaced() {
        wake();
        stopPortfolio();
        hunting = false;
        joint = null;
        leaveSpan();
        endRowId = -1;
        phase = Phase.IDLE;
        mode = Mode.ROUTE;
        failure = null;
        resetOffers(Integer.MAX_VALUE);
    }

    private volatile boolean quiet;

    public void setQuiet(boolean on) {
        quiet = on;
    }

    @Override
    public void poll() {
        if (pausedAt != 0L) return;
        long polled = System.nanoTime();
        frames.frame(polled, phase == Phase.RUNNING);
        endThreads();
        pollRun();
        frames.polled(System.nanoTime() - polled);
        settleLonger();
        settlePath();
        noteResult();
        if (runLogPending && phase != Phase.RUNNING) {
            runLogPending = false;
            if (!quiet) System.out.println(runLine());
        }
        if (spent && phase != Phase.RUNNING && longerJob == null && (worker == null || !worker.isAlive())) letGo();
    }

    private void endThreads() {
        RunGroup.sweep();
        long now = System.nanoTime();
        RunGroup own = crew.running();
        if (phase == Phase.RUNNING) {
            overSince = 0L;
            if (limits()) share(own);
            else own.takeTurns(0);
            if (mostThreads > 0 && !limits()) own.limit(mostThreads);
            if (now >= haltAt) own.halt();
            if (stoppedAt != 0L && own.halted() && now - haltAt > SLOW_STOP_NANOS) tellSlowStop(own);
            return;
        }
        own.takeTurns(0);
        boolean helps = backJob != null || longerJob != null || pressJob != null || joining != null;
        if (LIMIT > 0) limit(own, !ending ? 0 : helps ? LIMIT : 1);
        if (!ending || backJob != null || longerJob != null || pressJob != null || joining != null) return;
        if (overSince == 0L) overSince = now;
        if (own.alive() == 0) {
            if (!quiet && stoppedAt != 0L) {
                System.out.println(String.format(Locale.ROOT, "[PKC-ROUTE] the last thread ended %d ms after the stop", (now - stoppedAt) / 1_000_000L));
            } else if (!quiet && now - overSince > STOP_GRACE_NANOS) {
                System.out.println(String.format(Locale.ROOT, "[PKC-ROUTE] the last thread ended %d ms after the search", (now - overSince) / 1_000_000L));
            }
            PlanSearch.letGo();
            feed.letGo();
            ending = false;
            stoppedAt = 0L;
            haltAt = Long.MAX_VALUE;
            return;
        }
        if (now - overSince > (userStopped ? 0L : STOP_GRACE_NANOS)) own.halt();
        if (now - overSince > SLOW_STOP_NANOS) tellSlowStop(own);
    }

    private void share(RunGroup own) {
        int ticks = feed.ticks();
        if (ticks != markedTicks) {
            markedTicks = ticks;
            if (ticks > 0) own.ledger().mark();
        }
        boolean far = ticks >= CALM_TAKES_LONG;
        long pressedFor = System.nanoTime() - Math.max(searchStartedNanos, freedAt);
        boolean fresh = ticks == 0 ? pressedFor < FIRST_LIMIT_NANOS : !far && feed.quietNanos() < GAINS_COME_NANOS;
        limit(own, onlyCalm ? Math.min(SEARCH_LIMIT, far ? LONG_CALM_LIMIT : CALM_LIMIT) : fresh ? FIRST_LIMIT : SEARCH_LIMIT);
        own.weigh(PRESS_TASK, HUNT_WEIGHT);
        own.weigh(HUNT_TASK, HUNT_WEIGHT);
        own.weigh(CALM_TASK, far ? FAR_CALM_WEIGHT : CALM_WEIGHT);
    }

    private void tellSlowStop(RunGroup group) {
        if (slowStopTold == group) return;
        slowStopTold = group;
        if (!quiet) System.out.println("[PKC-ROUTE] threads that do not stop: " + group.busy(8));
    }

    public void shortenSpan(int first, int last) {
        shorten(first, last);
        freesMiddle = phase == Phase.RUNNING;
        if (freesMiddle) rememberAfter(first, last + 1, searchPatches);
    }

    private void letGo() {
        spent = false;
        worker = null;
        swapping = null;
    }

    private void watchHeap() {
        long now = System.nanoTime();
        if (now - heapReadAt < HEAP_POLL_NANOS) return;
        heapReadAt = now;
        PlanSearch.letIdleGo();
        double share = heapShare.getAsDouble();
        WaveRoute swaps = swapping;
        if (share > HEAP_SWAP_SHARE && swaps != null) swaps.cancel();
        if (share > HEAP_STOP_SHARE && !userStopped) {
            stopRun(true);
            heapStopped = true;
        }
    }

    String runLine() {
        String result = phase == Phase.FOUND ? "found " + foundTicks + " ticks"
                : phase == Phase.FAILED ? "failed: " + failure : String.valueOf(phase).toLowerCase(Locale.ROOT);
        return String.format(Locale.ROOT, "[PKC-ROUTE] %s from tick %d, end tick %d, %s, stops %d%s, %.1fs | stages: %s| first by: %s | final by: %s | %s | calm: %s | choice: %s | gains: %s | %s | work: %s",
                mode == Mode.SHORTEN ? "shorten" : "route", searchEnd + 1, endAt + 1, result, stops, heapStopped ? " (memory full)" : "",
                (System.nanoTime() - searchStartedNanos) / 1e9, stageTimeline(), firstSource.isEmpty() ? "-" : firstSource, liveSource.isEmpty() ? "-" : liveSource, warmupNote, feed.note() + calmNote, choiceNote, feed.ledger(), frames.note(), crew.ledger());
    }

    private void pollRun() {
        settleAfter();
        if (phase == Phase.RUNNING) watchHeap();
        if (phase == Phase.RUNNING && mode == Mode.SHORTEN) {
            pollTrim();
            return;
        }
        if (phase == Phase.RUNNING && pollField()) return;
        if (phase != Phase.RUNNING || !hunting) return;
        boolean changed = tasSignature() != rowsSignature || (liveTicks == 0 && startIndex() != endAt);
        if (changed) {
            stopPortfolio();
            stopPress();
        }
        if (!changed && gameRefuses()) {
            stopPortfolio();
            hunting = false;
            fail(MOVES_DIFFERENTLY);
            return;
        }
        boolean pressing = pressing(changed);
        if (worker != null && worker.isAlive()) {
            progress();
            if (!changed && liveTicks == 0 && System.nanoTime() > findDeadline) {
                stopPortfolio();
            }
            if (!changed) publishRoute();
            return;
        }
        if (!changed) publishRoute();
        if (pressing) {
            elapsedNanos = Math.max(elapsedNanos, System.nanoTime() - searchStartedNanos);
            return;
        }
        if (changed) {
            backJob = null;
            checkJob = null;
        }
        if (backJob != null || checkJob != null || !changed && (rowsBack != null || afterJob != null || checksInSteps) && feed.waiting()) return;
        if (liveTicks > 0) {
            boolean joined = false;
            if (joining != null) {
                if (changed) joining.cancel();
                else if (joining.running()) return;
                else joined = showJoint(joining);
                joining = null;
            } else if (!changed && smoothsJoint()) {
                return;
            }
            if (!changed && pressedAt < 0 && !joined) offerCalmerPath(searchEnd);
            if (!changed) rememberWritten();
            hunting = false;
            takenBack = changed;
            phase = Phase.FOUND;
            failure = null;
            return;
        }
        settle();
    }

    private void stopPortfolio() {
        stopSearches();
        feed.stop(userStopped);
    }

    private void stopSearches() {
        portfolioStopped = true;
        WaveRoute sw = swapping;
        if (sw != null) sw.cancel();
    }

    private boolean submit(List<InputRow> rows, String source) {
        if (rows == null || rows.isEmpty()) return false;
        synchronized (laneLock) {
            for (List<InputRow> r : refusedRows) if (r == rows) return false;
            if (laneBest != null && rows.size() >= laneBest.size()) return false;
            laneBest = rows;
            feed.found(rows, source);
            return true;
        }
    }

    private void openLanes(List<InputRow> first, String source) {
        synchronized (laneLock) {
            laneBest = first;
            feed.found(first, source);
        }
    }

    private static final int SWAP_SHARE = 4;

    static long earlyQuiet(double gainSeconds) {
        double most = EARLY_QUIET_NANOS / 1.0e9;
        double early = Math.min(most, EARLY_LEAST_SECONDS + EARLY_PER_SECOND * gainSeconds);
        return (long) (Math.max(early, Math.min(gainSeconds, EARLY_MOST_SECONDS)) * 1.0e9);
    }

    private void launch() {
        final int index = searchEnd;
        calmNote = "";
        choiceNote = "";
        final InputRow template = templateAt(index);
        feedTemplate = template;
        feedCame = turnBefore(index);
        final ConstraintGoal g = goal;
        workerError = null;
        portfolioStopped = false;
        hunting = true;
        worker = crew.thread("pkc-route-search", () -> routeWorker(template, g));
        worker.start();
    }

    private void resetOffers(int ceiling) {
        pathChoice = null;
        longerJob = null;
        feed.stop(false);
        crew.running().halt();
        crew = new RouteCrew();
        markedTicks = 0;
        onlyCalm = false;
        if (LIMIT > 0 || mostThreads > 0) limit(crew.running(), FIRST_LIMIT);
        haltAt = Long.MAX_VALUE;
        overSince = 0L;
        stoppedAt = 0L;
        ending = true;
        final long began = System.nanoTime();
        feed = new RouteFeed(n -> waveOn(feedTemplate).threads(n), rows -> rateOf(rows), this::stage, calmThreads(), ceiling, began)
                .on(crew)
                .fewer(this::fewerTurns);
        liveTicks = 0;
        firstInsertNanos = 0L;
        synchronized (laneLock) {
            refusedRows.clear();
        }
    }

    private double rateOf(List<InputRow> rows) {
        if (fast == null) throw new CancellationException("the run is over");
        return waveOn(feedTemplate).rank(rows);
    }

    private int bound(int fallback) {
        int o = feed.ticks();
        return o > 0 ? o : fallback;
    }

    private List<InputRow> verified(RouteFeed.Candidate c) {
        RowsBack.Fit fit = backFit;
        List<InputRow> rows = fit != null && verify(fit.rows) == null ? fit.rows : null;
        if (rows == null) backFit = null;
        boolean loses = losesReturn(c);
        keptShown = loses && c.plain.size() < liveTicks;
        if (loses && !keptShown) {
            feed.verified(c, null);
            return null;
        }
        if (rows == null) rows = firstPassing(c, this::verify);
        if (keptShown && rows != null) {
            feed.verified(c, rows);
            feed.keeps(liveRows, liveSource);
            stage("kept, the rows after End need it", System.nanoTime(), liveTicks, liveTicks);
            return null;
        }
        keptShown = false;
        if (rows == null) calmNote += " | route verify failed";
        feed.verified(c, rows);
        return rows;
    }

    List<InputRow> firstPassing(RouteFeed.Candidate c, Function<List<InputRow>, String> check) {
        int n = c.choices.size();
        StringBuilder failed = new StringBuilder();
        for (int i = 0; i < n; i++) {
            String why = check.apply(c.choices.get(i));
            if (why == null) {
                choiceNote = String.format(Locale.ROOT, "calm choice %d of %d%s", i + 1, n, failed);
                return c.choices.get(i);
            }
            failed.append(String.format(Locale.ROOT, ", choice %d failed: %s", i + 1, why));
        }
        if (c.same) {
            choiceNote += " | recalm not used" + failed;
            return null;
        }
        String why = check.apply(c.plain);
        if (why != null) return null;
        choiceNote = (n == 0 ? "raw route, no calm choice" : "raw route") + failed;
        return c.plain;
    }

    private void publishRoute() {
        RouteFeed.Candidate c = taken();
        if (c == null || (portfolioStopped && !userStopped)) return;
        if (liveTicks > 0 && (c.same ? c.plain.size() > liveTicks : c.plain.size() >= liveTicks)) return;
        if (liveTicks == 0 && c.plain.size() > spanCap) return;
        if (tasSignature() != rowsSignature) return;
        List<InputRow> rows = verified(c);
        if (rows == null) {
            if (!keptShown) refused(c);
            if (liveTicks == 0 && refusedSince == 0L) refusedSince = System.nanoTime();
            return;
        }
        refusedSince = 0L;
        dropPress();
        int e = searchEnd;
        place(rows, c.source);
        steerBack(rows, e);
        liveRows = rows;
        feed.shown(liveTicks);
        onUserChange.accept(e);
        rowsSignature = tasSignature();
    }

    private void refusedUnseen(RouteFeed.Candidate c) {
        if (feed.refuse(c, null, "")) return;
        List<InputRow> first = firstRaw;
        if (first == null || first == c.plain || feed.best() != c.plain) return;
        synchronized (laneLock) {
            refusedRows.add(c.plain);
            if (laneBest == c.plain) {
                laneBest = first;
            }
        }
        feed.forget(c);
        feed.found(first, firstSource);
    }

    private void refused(RouteFeed.Candidate c) {
        if (liveTicks == 0) {
            refusedUnseen(c);
            return;
        }
        if (!feed.refuse(c, liveRows, liveSource)) return;
        synchronized (laneLock) {
            refusedRows.add(c.plain);
            if (laneBest == c.plain) {
                laneBest = liveRows;
            }
        }
    }

    private void publishTrim() {
        RouteFeed.Candidate c = taken();
        if (c == null || (portfolioStopped && !userStopped)) return;
        int current = liveTicks > 0 ? liveTicks : trimFrom;
        if (c.same ? c.plain.size() > current : c.plain.size() >= current) return;
        if (tasSignature() != rowsSignature) return;
        List<InputRow> rows = verified(c);
        if (rows == null) return;
        long tr = System.nanoTime();
        replaceTrim(rows);
        liveRows = rows;
        liveSource = c.source;
        feed.shown(rows.size());
        if (firstInsertNanos == 0L) firstInsertNanos = tr;
        stage(current == trimFrom ? "insert" : "replace", tr, current, rows.size());
        rowsSignature = tasSignature();
    }

    public boolean calmingAfterStop() {
        return phase == Phase.RUNNING && userStopped && (feed.calming() || joining != null);
    }

    String liveSource() {
        return liveSource;
    }

    private void routeWorker(InputRow template, ConstraintGoal g) {
        final FastRoute f = fast;
        SimTrace.enter("engine");
        try {
            FastWorld[] timeline = f.timeline(searchPatches, searchEnd, MAX_TICKS);
            FastWorld base = timeline != null ? timeline[0] : f.world;
            final WaveRoute build = new WaveRoute(base, f.start, g, field, template).timeline(timeline);
            final List<InputRow> near = planHint;
            planHint = null;
            if (near != null && build.lands(near)) huntShows(near);
            new RouteHunt(base, timeline, RouteRows.planStart(f, template), g, Math.max(2, workerCount()), () -> portfolioStopped,
                    work -> crew.thread(HUNT_TASK, "pkc-route-hunt", work), (keys, yaws) -> huntLands(build, keys, yaws)).run();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Throwable t) {
            if (feed.ticks() == 0) workerError = failure(t);
        } finally {
            onlyCalm = true;
            if (feed.ticks() > 0) feed.finish();
            SimTrace.enter(null);
        }
    }

    private boolean huntLands(WaveRoute build, int[] keys, float[] yaws) {
        List<InputRow> rows = build.rows(keys, yaws);
        if (rows == null || !build.lands(rows)) return false;
        huntShows(rows);
        return true;
    }

    private void huntShows(List<InputRow> rows) {
        synchronized (laneLock) {
            if (feed.ticks() > 0) {
                submit(rows, "plan");
                return;
            }
            if (firstFoundNanos == 0L) firstFoundNanos = System.nanoTime();
            firstRaw = rows;
            openLanes(rows, "plan");
        }
    }

    private void trimWorker(List<InputRow> human, FastRoute f, int index, RoutePatches patches, ConstraintGoal g,
                            InputRow template, final Vec3dCore from) {
        try {
            field = mc.runOnServerThread(() -> DistanceField.build(ground.worldGrid(), from, g.region(), FIELD_MARGIN, FIELD_BELOW,
                    new DistanceField.Costs()));
            if (!portfolioStopped) planTrim(template, human, f);
        } catch (Throwable t) {
            if (feed.ticks() > 0) {
                calmNote += " | improvement stopped: " + t;
            } else {
                workerError = failure(t);
            }
        } finally {
            if (feed.ticks() > 0) feed.finish();
        }
    }

    private static Throwable failure(Throwable t) {
        for (Throwable at = t; at != null; at = at.getCause()) {
            if (at instanceof CancellationException || at instanceof InterruptedException) return null;
        }
        return t;
    }

    private boolean trimGainsAreOver() {
        return feed.ticks() > 0 && feed.ticks() < CALM_TAKES_LONG && feed.planLanded() && feed.gainSeconds() <= EARLY_MOST_SECONDS
                && feed.quietNanos() > earlyQuiet(feed.gainSeconds());
    }

    private boolean trimTimeIsUp(long until, long longUntil) {
        if (!RowsPlan.tooLong(feed.ticks())) return System.nanoTime() > until;
        return System.nanoTime() > longUntil || feed.quietNanos() > Math.max(TRIM_LONG_QUIET_NANOS, (long) (feed.gainSeconds() * 1.0e9));
    }

    private boolean planTrim(final InputRow template, final List<InputRow> old, FastRoute f) throws InterruptedException {
        final long until = System.nanoTime() + Math.max(TRIM_PLAN_NANOS, old.size() * TRIM_ROW_NANOS);
        final long longUntil = Math.max(until, System.nanoTime() + old.size() * TRIM_LONG_ROW_NANOS);
        FastWorld[] timeline = f.timeline(searchPatches, searchEnd, MAX_TICKS);
        final WaveRoute swaps = waveOn(template);
        final int swapThreads = Math.max(1, workerCount() / SWAP_SHARE);
        RowsPlan.Config c = new RowsPlan.Config();
        c.threads = Math.max(1, workerCount() - swapThreads);
        c.shortest = () -> feed.ticks();
        c.cancelled = () -> portfolioStopped || trimTimeIsUp(until, longUntil) || trimGainsAreOver();
        c.onRoute = rows -> feed.found(rows, "plan");
        c.thread = crew::thread;
        RowsPlan plan = new RowsPlan(timeline != null ? timeline[0] : f.world, timeline, RouteRows.planStart(f, template), goal, waveOn(template), c);
        swapping = swaps;
        Thread beside = crew.thread("pkc-route-shorten-swap", () -> {
            SimTrace.enter("shorten swap");
            swaps.swapLane(() -> {
                List<InputRow> best = feed.best();
                return best == null ? old : best;
            }, rows -> feed.found(rows, "swap"), swapThreads);
        });
        long began = System.nanoTime();
        SimTrace.enter("shorten plan");
        beside.start();
        try {
            try {
                plan.run(old);
            } catch (RuntimeException e) {
                calmNote += " | plan search stopped: " + e;
            }
            long planOver = System.nanoTime();
            while (!portfolioStopped && beside.isAlive() && System.nanoTime() < until && !trimGainsAreOver()
                    && System.nanoTime() - planOver < TRIM_SWAP_NANOS) {
                beside.join(20L);
            }
        } finally {
            swaps.cancel();
            beside.join();
            swapping = null;
            SimTrace.enter(null);
        }
        stage("shorten plan [" + plan.note() + "] swap [" + swaps.swapNote() + "]", began, old.size(), bound(old.size()));
        return false;
    }

    private WaveRoute waveOn(InputRow template) {
        String was = SimTrace.enter("worlds");
        try {
            FastRoute f = fast;
            if (f == null) throw new CancellationException("the run is over");
            FastWorld[] timeline = f.timeline(searchPatches, searchEnd, MAX_TICKS);
            FastWorld base = timeline != null ? timeline[0] : f.world;
            return new WaveRoute(base, f.start, goal, field, template).timeline(timeline).came(feedCame);
        } finally {
            SimTrace.enter(was);
        }
    }

    private float turnBefore(int row) {
        InputRow before = row <= 0 || row > inputData.size() ? null : inputData.get(row - 1);
        return before == null || before.isYawLocked() || before.getYaw() == null ? 0.0F : before.getYaw();
    }

    private InputRow templateAt(int index) {
        return spanFirst >= 0 && spanRows > 0 ? inputData.get(index).copy() : inputData.get(Math.max(0, index - 1));
    }

    private void progress() {
        elapsedNanos = Math.max(baseElapsed, System.nanoTime() - searchStartedNanos);
    }

    private void settle() {
        progress();
        if (worker.isAlive()) return;
        hunting = false;
        boolean changed = tasSignature() != rowsSignature || startIndex() != endAt;
        boolean ran = workerError == null && !changed && !userStopped;
        if (ran && refusedSince != 0L) {
            fail(MOVES_DIFFERENTLY);
            return;
        }
        if (ran && retryEarlier()) return;
        if (workerError != null) {
            fail("Route search failed: " + workerError);
            return;
        }
        if (changed) {
            fail("Stopped: the TAS changed");
            return;
        }
        if (spanCap < Integer.MAX_VALUE && !userStopped) {
            fail(oldRowsStay());
            return;
        }
        if (userStopped) {
            fail("Stopped");
            return;
        }
        if (retries != null) {
            fail(String.format(Locale.ROOT, "No route found from tick %d, nor from the %d rows before it", endAt + 1,
                    retryRange().size()));
            return;
        }
        if (RouteChunks.gapOnTheWay(mc, ground.startPosition(searchStart), goal.region())) {
            fail(RouteChunks.BETWEEN);
            return;
        }
        fail(startsInAir
                ? String.format(Locale.ROOT, "No route found. The search starts in the air at tick %d, check the row before it",
                        searchEnd + 1)
                : "No route found.");
    }

    private boolean fastPlaysLikeTheGame() {
        final FastRoute f = fast;
        final Checkpoint cp = searchStart;
        final int index = searchEnd;
        final RoutePatches p = searchPatches;
        final InputRow template = templateAt(index);
        long started = System.nanoTime();
        boolean same = mc.runOnServerThread(() -> f.playsLikeTheGame(simulator, cp, template, p, index));
        if (!same) stage("the game moves differently", started, 0, 0);
        return same;
    }

    private boolean gameRefuses() {
        return fast != null && refusedSince != 0L && liveTicks == 0 && System.nanoTime() - refusedSince > REFUSED_NANOS;
    }

    private String verify(List<InputRow> rows) {
        CheckJob job = checked;
        if (job != null && job.check.rows == rows) {
            checked = null;
            String failed = job.check.failed();
            stage(failed == null ? "verify in steps" : refusal(failed), job.began, rows.size(), failed == null ? rows.size() : 0);
            return failed;
        }
        final FastRoute f = fast;
        final Checkpoint cp = searchStart;
        final int index = searchEnd;
        final RoutePatches p = searchPatches;
        final ConstraintGoal g = goal;
        long tv = System.nanoTime();
        String was = SimTrace.enter("verify");
        String failed = mc.runOnServerThread(() -> f.verify(simulator, cp, rows, p, index, g));
        SimTrace.enter(was);
        stage(failed == null ? "verify" : refusal(failed), tv, rows.size(), failed == null ? rows.size() : 0);
        return failed;
    }

    private void fail(String reason) {
        failure = heapStopped && reason.equals("Stopped") ? RouteHeap.isOwnProcess() ? OWN_HEAP_FULL : HEAP_FULL : reason;
        phase = Phase.FAILED;
        resultNoted = false;
    }

}
