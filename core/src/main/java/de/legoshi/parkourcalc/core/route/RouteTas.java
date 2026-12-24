package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.anglesolver.TickConstraints;
import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.route.goal.ConstraintGoal;
import de.legoshi.parkourcalc.core.route.goal.RoutePatches;
import de.legoshi.parkourcalc.core.route.goal.RouteProbe;
import de.legoshi.parkourcalc.core.route.model.PressedBlocks;
import de.legoshi.parkourcalc.core.route.smooth.CalmerLength;
import de.legoshi.parkourcalc.core.sim.BlockOverride;
import de.legoshi.parkourcalc.core.sim.BlockOverrides;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

abstract class RouteTas {

    public enum Phase { IDLE, RUNNING, FOUND, FAILED }

    public enum Mode { ROUTE, SHORTEN }

    static final int CALM_TAKES_LONG = 100;
    static final String HUNT_TASK = "hunt";
    static final String PRESS_TASK = "press";
    static final String CALM_TASK = "calm";
    static final double HUNT_WEIGHT = 10.0;
    static final double CALM_WEIGHT = 20.0;
    static final double FAR_CALM_WEIGHT = 1.0;
    static final int MOST_THREADS = 14;
    static final int CORES_PER_FREE = 6;
    static final int LIMIT = limit(Runtime.getRuntime().availableProcessors());
    static final int SEARCH_LIMIT = LIMIT == 0 ? 0 : Math.max(LIMIT, Math.min(8, Runtime.getRuntime().availableProcessors() - 1));
    static final int FIRST_LIMIT = LIMIT == 0 ? 0 : Math.max(SEARCH_LIMIT, burst(Runtime.getRuntime().availableProcessors()));
    static final long FIRST_LIMIT_NANOS = 5000L * 1_000_000L;
    static final long GAINS_COME_NANOS = 300L * 1_000_000L;
    static final int LANE_THREADS = 4;
    static final int CALM_LIMIT = 4;
    static final int SMALL_LONG_LIMIT = Runtime.getRuntime().availableProcessors();
    static final long CHECK_STEP_NANOS = 2500 * 1000L;
    public static final int MAX_TICKS = 1000;
    static final double TRIM_REACH = 0.1;
    static final double TRIM_HEIGHT = 1.0e-6;
    static final int RETRY_ROWS = 20;
    static final int NOT_YET = 1_000_000;
    static final String TOO_FAR = "The goal is too far away for one search";
    static final long STOP_GRACE_NANOS = 100_000_000L;
    static final long CALM_GRACE_NANOS = 600_000_000L;
    static final long LONG_CALM_GRACE_NANOS = 1000L * 1_000_000L;
    static final int LONG_CALM_TICKS = 100;
    static final long MEMORY_GRACE_NANOS = 3_000_000_000L;
    static final long SLOW_STOP_NANOS = 2_000_000_000L;

    final InputData inputData;
    final AngleSolverState solverState;
    final Simulator simulator;
    final RouteGround ground;
    final MinecraftAccess mc;
    final IntFunction<Checkpoint> checkpointAt;
    final Runnable ensureSimulated;
    final IntConsumer onUserChange;
    int endRowId = -1;
    List<Constraint> joint;
    boolean startsInAir;
    final Object laneLock = new Object();
    volatile String firstSource = "";
    final AtomicBoolean warmupCancel = new AtomicBoolean();
    boolean refusalNoted;
    volatile String warmupNote = "no warm-up";
    Phase phase = Phase.IDLE;
    int foundTicks;
    ConstraintGoal goal;
    Checkpoint searchStart;
    int searchEnd;
    long rowsSignature;
    boolean resultNoted;
    long resultRows;
    long failedSignature;
    boolean takenBack;
    int gainTicks;
    PathChoice settledChoice;
    BooleanSupplier prefersCalmer = () -> false;
    String failure;
    long elapsedNanos;
    int fastThreads;
    RoutePatches searchPatches;
    volatile String calmNote = "";
    volatile String choiceNote = "";
    volatile int stops;
    boolean runLogPending;
    boolean spent;
    Mode mode = Mode.ROUTE;
    int trimFirst;
    int trimFrom;
    long trimStarted;
    volatile long firstFoundNanos;
    long searchStartedNanos;
    final StringBuilder stages = new StringBuilder();
    int insertedAt = -1;
    volatile int liveTicks;
    volatile boolean userStopped;
    final List<List<InputRow>> refusedRows = new ArrayList<List<InputRow>>();
    boolean freesMiddle;
    BooleanSupplier pressesButtons = () -> false;
    IntFunction<Float> pitchAt = row -> 0f;
    IntFunction<Vec3dCore> placeAt = row -> null;
    AfterJob afterJob;
    List<BlockOverride> oldPress = Collections.emptyList();
    boolean fewer;
    List<BlockOverride> searchOverrides = Collections.emptyList();
    List<BlockOverride> pressBlocks = Collections.emptyList();
    int pressedAt = -1;
    int[] pressClicks = new int[0];
    boolean nothingToPress;
    volatile RowsBack rowsBack;
    int backTicks;
    volatile RouteCrew crew = new RouteCrew();
    int markedTicks;
    final RunGroup warming = new RunGroup("pkc-route-warming");
    final RouteFrames frames = new RouteFrames();
    long haltAt = Long.MAX_VALUE;
    long stoppedAt;
    long overSince;
    boolean ending;
    RunGroup slowStopTold;
    volatile RouteFeed feed = new RouteFeed(null, null, null, 1, 0, 0L);
    volatile InputRow feedTemplate;
    volatile String liveSource = "";
    long firstInsertNanos;
    float trimEndYaw;
    int endAt = -1;
    int replaced;
    int spanFirst = -1;
    int spanRows;
    int spanCap = Integer.MAX_VALUE;
    int spanCurrent;
    long freedAt = Long.MIN_VALUE;
    List<InputRow> hint;
    PathChoice pathChoice;
    final RouteJoint.Memory written = new RouteJoint.Memory();
    RouteJoint joining;
    Checkpoint joinStart;
    ConstraintGoal joinBetween;
    int joinLead;
    long joinSignature;
    int turnedBefore;

    RouteTas(InputData inputData, AngleSolverState solverState, Simulator simulator, MinecraftAccess mc,
             IntFunction<Checkpoint> checkpointAt, Runnable ensureSimulated, IntConsumer onUserChange) {
        this.inputData = inputData;
        this.solverState = solverState;
        this.simulator = simulator;
        ground = new RouteGround(mc, simulator);
        this.mc = mc;
        this.checkpointAt = checkpointAt;
        this.ensureSimulated = ensureSimulated;
        this.onUserChange = onUserChange;
    }

    abstract int allWorkers();

    abstract void forgetAfter();

    abstract void press();

    public abstract void cancel();

    public abstract void poll();

    public boolean startsInAir() {
        return mode == Mode.ROUTE && startsInAir;
    }

    public int startTick() {
        return searchEnd + 1;
    }

    public void search() {
        if (!canSearch()) return;
        leaveSpan();
        press();
    }

    abstract void steerBack(List<InputRow> rows, int at);

    abstract void turnRows(int first, int lead, List<InputRow> rows);

    public abstract void showPath(int path);

    abstract void rememberAfter(int first, int next, RoutePatches patches);

    public boolean isActive() {
        return endIndex() >= 0;
    }

    public int endIndex() {
        if (endRowId < 0) return -1;
        List<InputRow> rows = inputData.getRows();
        for (int i = rows.size() - 1; i >= 0; i--) {
            if (rows.get(i).getId() == endRowId) return i;
        }
        return -1;
    }

    public boolean isEnd(int rowIndex) {
        return endRowId >= 0 && rowIndex >= 0 && rowIndex < inputData.size()
                && inputData.get(rowIndex).getId() == endRowId;
    }

    public Phase phase() {
        if (mode == Mode.ROUTE && phase == Phase.FAILED && spanFirst < 0 && endIndex() < 0) return Phase.IDLE;
        return resultIsOld() ? Phase.IDLE : phase;
    }

    boolean resultIsOld() {
        if (!resultNoted || phase != Phase.FOUND && phase != Phase.FAILED) return false;
        return inputData.rowSignatureHash() != resultRows || phase == Phase.FAILED && tasSignature() != failedSignature;
    }

    void settlePath() {
        PathChoice choice = pathChoice();
        if (choice == null || choice == settledChoice) return;
        settledChoice = choice;
        if (prefersCalmer.getAsBoolean()) showPath(1);
    }

    void setPressesButtons(BooleanSupplier pressesButtons, IntFunction<Float> pitchAt) {
        this.pressesButtons = pressesButtons;
        this.pitchAt = pitchAt;
    }

    boolean nothingToPress() {
        return nothingToPress;
    }

    void endsAt(int row) {
        endRowId = inputData.get(row).getId();
    }

    void tellLonger(RouteHelperWire.State s) {
        PathChoice choice = pathChoice();
        if (choice == null || choice.count() < 2) return;
        s.lead = choice.lead;
        s.longer = choice.paths.get(1).rows;
        s.longerAfter = choice.paths.get(1).after;
        s.longerBack = choice.paths.get(1).ticksBack;
        s.longerTurns = choice.paths.get(1).turns;
        s.shortTurns = choice.paths.get(0).turns;
    }

    List<InputRow> rowsAfter(int next) {
        if (isClosing(next)) return Collections.emptyList();
        return new ArrayList<InputRow>(inputData.getRows().subList(next, Math.min(inputData.size(), next + RowsBack.touched())));
    }

    void dropPress() {
        if (pressedAt < 0) return;
        List<BlockOverride> live = new ArrayList<BlockOverride>(inputData.getBlockOverrides().all());
        live.removeAll(pressBlocks);
        inputData.getBlockOverrides().replaceAll(live);
        pressBlocks = Collections.emptyList();
        pressedAt = -1;
    }

    public boolean isRunning() {
        return phase == Phase.RUNNING;
    }

    public String failure() {
        return failure;
    }

    public double elapsedSeconds() {
        return elapsedNanos / 1.0e9;
    }

    public boolean canAddEnd() {
        return !isRunning() && endIndex() < 0 && inputData.size() > 0;
    }

    public int addEnd() {
        if (!canAddEnd()) return endIndex();
        leaveSpan();
        List<InputRow> rows = inputData.getRows();
        InputRow end = RouteRows.blankLike(rows.get(rows.size() - 1));
        rows.add(end);
        solverState.onRowsInserted(rows.size() - 1, 1, rows.size());
        endRowId = end.getId();
        phase = Phase.IDLE;
        mode = Mode.ROUTE;
        failure = null;
        onUserChange.accept(rows.size() - 1);
        return rows.size() - 1;
    }

    int startIndex() {
        if (spanFirst >= 0 && phase == Phase.RUNNING) return spanFirst;
        int e = endIndex();
        return e > 1 && isBlankLanding(e - 1) ? e - 1 : e;
    }

    boolean isIdle(int index) {
        InputRow row = inputData.get(index);
        for (InputRow.Key key : InputRow.Key.ALL) {
            if (row.isKeyActive(key)) return false;
        }
        return !row.isYawLocked() && !row.isPitchLocked() && !row.isTeleportEnabled();
    }

    boolean isClosing(int index) {
        return index == inputData.size() - 1 && isIdle(index);
    }

    boolean isBlankLanding(int index) {
        TickConstraints at = solverState.tickConstraintsOrNull(index);
        return isIdle(index) && at != null && !new ConstraintGoal(at.getConstraints()).isEmpty();
    }

    void keepJoint(int row) {
        List<Constraint> kept = joint;
        joint = null;
        if (kept != null && replaced == 0) solverState.tickConstraints(row).getConstraints().addAll(kept);
    }

    static int limit(int cores) {
        return cores >= 16 ? 8 : cores >= 8 ? cores / 2 : 0;
    }

    static int burst(int cores) {
        return Math.max(workersOn(cores), cores * 3 / 4);
    }

    int calmThreads() {
        return LIMIT > 0 ? Math.min(leadingWorkers(), CALM_LIMIT) : leadingWorkers();
    }

    int workerCount() {
        return LIMIT > 0 ? Math.min(allWorkers(), LANE_THREADS) : allWorkers();
    }

    int leadingWorkers() {
        return LIMIT > 0 ? Math.min(allWorkers(), FIRST_LIMIT) : allWorkers();
    }

    static int workersOn(int cores) {
        return Math.max(1, Math.min(MOST_THREADS, cores - Math.max(1, cores / CORES_PER_FREE)));
    }

    public int foundTicks() {
        return foundTicks;
    }

    int insertedAt() {
        return insertedAt;
    }

    String stageTimeline() {
        synchronized (stages) {
            return stages.toString();
        }
    }

    void stage(String name, long from, int before, int after) {
        long now = System.nanoTime();
        synchronized (stages) {
            stages.append(String.format(Locale.ROOT, "%s %.1f-%.1fs %d->%d; ", name, (from - searchStartedNanos) / 1e9,
                    (now - searchStartedNanos) / 1e9, before, after));
        }
    }

    public boolean hasGoal() {
        int e = endIndex();
        if (e < 0) return false;
        TickConstraints tc = solverState.tickConstraintsOrNull(e);
        return tc != null && !new ConstraintGoal(tc.getConstraints()).isEmpty();
    }

    public boolean canSearch() {
        return isActive() && !isRunning() && hasGoal();
    }

    public boolean canShorten() {
        return !isRunning() && inputData.size() > 1;
    }

    String trimRefusal(int first, int last) {
        if (first < 0 || last >= inputData.size() || last <= first) return "Pick at least two ticks from Start to End";
        if (isEnd(last) || (endRowId >= 0 && endIndex() >= first && endIndex() <= last)) return "There is a goal without a route between Start and End";
        return rowsRefusal(first, last, false);
    }

    String rowsRefusal(int first, int last, boolean presses) {
        InputRow template = inputData.get(first);
        for (int i = first; i <= last; i++) {
            InputRow r = inputData.get(i);
            boolean button = r.isKeyActive(InputRow.Key.RIGHT_CLICK) && pressesIn(i, i);
            if (button && !presses) {
                return String.format(Locale.ROOT, "Tick %d presses a button. Set Buttons to Press, or leave that tick out", i + 1);
            }
            if (r.isKeyActive(InputRow.Key.LEFT_CLICK) || !button && r.isKeyActive(InputRow.Key.RIGHT_CLICK)
                    || r.isKeyActive(InputRow.Key.CLOSE_INVENTORY)) {
                return String.format(Locale.ROOT, "Tick %d has a click in it. Set Start after it or End before it", i + 1);
            }
            if (r.isTeleportEnabled()) return String.format(Locale.ROOT, "Tick %d teleports. Set Start after it or End before it", i + 1);
            if (!r.sameEffects(template) || r.getHotbarSlot() != template.getHotbarSlot()) {
                return String.format(Locale.ROOT, "Tick %d changes effects or the hotbar slot. Set Start after it or End before it", i + 1);
            }
        }
        return null;
    }

    ConstraintGoal trimGoal(int next, RouteProbe end) {
        List<Constraint> own = new ArrayList<Constraint>();
        TickConstraints tc = next < inputData.size() ? solverState.tickConstraintsOrNull(next) : null;
        if (tc != null) {
            for (Constraint c : tc.getConstraints()) {
                if (ConstraintGoal.counts(c)) own.add(c.copy());
            }
        }
        boolean place = new ConstraintGoal(own).hasPlace();
        if (!place) {
            if (!end.onGround) return null;
            own.add(Constraint.range(Constraint.Field.X, end.position.x - TRIM_REACH, end.position.x + TRIM_REACH, true, true));
            own.add(Constraint.range(Constraint.Field.Z, end.position.z - TRIM_REACH, end.position.z + TRIM_REACH, true, true));
        }
        if (!ConstraintGoal.hasHeight(own)) {
            own.add(Constraint.range(Constraint.Field.Y, end.position.y - TRIM_HEIGHT, end.position.y + TRIM_HEIGHT, true, true));
        }
        return new ConstraintGoal(own);
    }

    public PathChoice pathChoice() {
        return phase == Phase.FOUND && pathChoice != null && tasSignature() == rowsSignature ? pathChoice : null;
    }

    void rememberWritten() {
        if (insertedAt < 0 || insertedAt + liveTicks > inputData.size()) return;
        written.add(inputData.getRows().subList(insertedAt, insertedAt + liveTicks));
    }

    int jointLead(int e) {
        if (!isBlankLanding(e)) return 0;
        int lead = written.lead(inputData.getRows(), e);
        for (int i = 1; i < lead; i++) {
            TickConstraints at = solverState.tickConstraintsOrNull(e - i);
            if (at != null && !at.getConstraints().isEmpty()) lead = i;
        }
        return lead;
    }

    void readJoint(int e) {
        if (joining != null) joining.cancel();
        joining = null;
        joinLead = 0;
        turnedBefore = 0;
        if (spanFirst < 0) return;
        int lead = jointLead(e);
        TickConstraints landing = solverState.tickConstraintsOrNull(e);
        if (lead == 0 || landing == null) return;
        joinStart = checkpointAt.apply(e - lead);
        joinBetween = new ConstraintGoal(landing.getConstraints());
        joinLead = joinStart == null ? 0 : lead;
    }

    boolean showJoint(RouteJoint done) {
        RouteJoint.Smooth shortest = done.calm();
        stage("joint [" + done.note() + "]", System.nanoTime(), 0, shortest == null ? 0 : done.lead);
        if (shortest == null || rowsSignature != joinSignature) return false;
        turnRows(done.first, done.lead, shortest.rows);
        RouteJoint.Smooth longer = done.longer();
        if (longer != null && CalmerLength.worthATick(longer.turns, shortest.turns)) {
            offerJoint(done.first, done.lead, shortest.rows, shortest.turns, longer.rows, longer.turns);
        }
        onUserChange.accept(done.first);
        rowsSignature = tasSignature();
        return true;
    }

    void offerJoint(int first, int lead, List<InputRow> shortest, double[] shortTurns, List<InputRow> longer, double[] longerTurns) {
        List<BlockOverride> overrides = new ArrayList<BlockOverride>(inputData.getBlockOverrides().all());
        List<InputRow> none = Collections.emptyList();
        PathChoice choice = new PathChoice();
        choice.first = first;
        choice.lead = lead;
        choice.paths.add(new Path(shortTurns, shortest, none, overrides, 0));
        choice.paths.add(new Path(longerTurns, longer, none,
                RouteRows.shifted(overrides, searchEnd, searchEnd + liveTicks - 1, longer.size() - lead), 0));
        pathChoice = choice;
    }

    int turnedBefore() {
        return mode == Mode.ROUTE ? turnedBefore : 0;
    }

    void replaceTrim(List<InputRow> rows) {
        final List<InputRow> fresh = new ArrayList<InputRow>(rows.size());
        for (InputRow r : rows) fresh.add(r.copy());
        final Checkpoint cp = searchStart;
        final RoutePatches p = searchPatches;
        final int first = trimFirst;
        float newYaw = ground.played(fresh, cp, p, first).yaw;
        int current = liveTicks > 0 ? liveTicks : trimFrom;
        int last = trimFirst + current - 1;
        double pitchSum = pitchOf(trimFirst, current);
        List<InputRow> all = inputData.getRows();
        if (freesMiddle) {
            solverState.clearConstraintsInRange(trimFirst + 1, last);
            freesMiddle = false;
        }
        int m = fresh.size();
        int cut = current - m;
        for (int i = 0; i < m; i++) all.set(trimFirst + i, fresh.get(i));
        List<Integer> drop = new ArrayList<Integer>(cut);
        for (int i = last; i >= trimFirst + m; i--) drop.add(i);
        inputData.removeRows(drop);
        solverState.onRowsRemoved(drop);
        keepLater(trimFirst + m, newYaw, pitchSum);
        steerBack(rows, trimFirst);
        shiftOverrides(trimFirst, last, m);
        liveTicks = m;
        insertedAt = trimFirst;
        foundTicks = m;
        failure = null;
        onUserChange.accept(trimFirst);
    }

    void shiftOverrides(int first, int last, int kept) {
        BlockOverrides overrides = inputData.getBlockOverrides();
        if (overrides == null || overrides.isEmpty()) return;
        overrides.replaceAll(RouteRows.shifted(overrides.all(), first, last, kept));
    }

    void searchSpan(int first, int last) {
        if (isRunning()) return;
        spanFirst = Math.max(0, first);
        spanRows = Math.max(0, last - first + 1);
        spanCap = Integer.MAX_VALUE;
        press();
        if (phase == Phase.RUNNING) rememberAfter(first, last + 1, searchPatches);
    }

    boolean pressesIn(int first, int last) {
        return !pressedIn(Math.max(0, first), Math.min(last, inputData.size() - 1)).isEmpty();
    }

    void improvePress(int first, int last) {
        fewer = true;
        searchSpan(first, last);
        fewer = false;
    }

    List<BlockOverride> pressedIn(int first, int last) {
        List<BlockOverride> out = new ArrayList<BlockOverride>();
        if (inputData.getBlockOverrides() == null) return out;
        Set<Integer> levers = new HashSet<Integer>();
        for (BlockOverride o : inputData.getBlockOverrides().all()) {
            if (PressedBlocks.isLever(o.block)) levers.add(o.startTick);
        }
        for (BlockOverride o : inputData.getBlockOverrides().all()) {
            if (!PressedBlocks.isHatch(o.block) && !PressedBlocks.isLever(o.block)) continue;
            boolean atTheClick = o.endTick != BlockOverride.NO_END || o.player || levers.contains(o.startTick);
            boolean pressed = atTheClick ? clickedAt(first, last, o.startTick)
                    : clickedAt(first, last, o.startTick - PressedBlocks.STONE_TICKS) || clickedAt(first, last, o.startTick - PressedBlocks.WOODEN_TICKS);
            if (pressed) out.add(o);
        }
        return out;
    }

    boolean clickedAt(int first, int last, int startTick) {
        for (int i = Math.max(first, startTick - 2); i <= Math.min(last, startTick - 1); i++) {
            if (inputData.get(i).isKeyActive(InputRow.Key.RIGHT_CLICK)) return true;
        }
        return false;
    }

    List<BlockOverride> beforeOld(List<BlockOverride> live) {
        List<BlockOverride> out = new ArrayList<BlockOverride>(live.size());
        for (BlockOverride o : live) out.add(oldPress.contains(o) ? o.withTicks(NOT_YET, NOT_YET) : o);
        return out;
    }

    List<BlockOverride> withoutOld(List<BlockOverride> live) {
        List<BlockOverride> out = new ArrayList<BlockOverride>(live);
        out.removeAll(oldPress);
        return out;
    }

    void leaveSpan() {
        spanFirst = -1;
        forgetAfter();
        spanRows = 0;
        spanCap = Integer.MAX_VALUE;
    }

    String spanRefusal(int first, int last) {
        if (last + 1 >= inputData.size()) return "End has to be a tick after Start";
        if (endRowId >= 0 && endIndex() >= first && endIndex() <= last) return "An unsearched goal lies between Start and End";
        return last < first ? null : rowsRefusal(first, last, pressesButtons.getAsBoolean());
    }

    ConstraintGoal spanGoal(Checkpoint cp) {
        List<InputRow> old = new ArrayList<InputRow>(spanRows);
        for (int i = 0; i < spanRows; i++) old.add(inputData.get(spanFirst + i));
        RouteProbe end = ground.played(old, cp, frozenPatches(), spanFirst);
        TickConstraints at = solverState.tickConstraintsOrNull(spanFirst + spanRows);
        ConstraintGoal own = at == null ? null : new ConstraintGoal(at.getConstraints());
        boolean place = own != null && own.hasPlace();
        if (!place && spanRows == 0) return null;
        trimEndYaw = end.yaw;
        spanCurrent = spanRows;
        if (place && (spanRows == 0 || !own.reached(end))) {
            if (fewer) spanCap = spanRows - 1;
            return own;
        }
        ConstraintGoal g = trimGoal(spanFirst + spanRows, end);
        if (g != null && g.reached(end)) spanCap = fewer ? spanRows - 1 : spanRows;
        return g;
    }

    double pitchOf(int first, int count) {
        double sum = 0.0;
        for (int i = first; i < first + count; i++) {
            Float pitch = inputData.get(i).getPitch();
            if (pitch != null) sum += pitch;
        }
        return sum;
    }

    double pitchMoved(int first, int count, List<InputRow> fresh) {
        Float at = pitchAt.apply(first);
        double from = at == null ? 0.0 : at;
        return RouteRows.pitchAfter(from, inputData.getRows().subList(first, first + count)) - RouteRows.pitchAfter(from, fresh);
    }

    void keepLater(int next, float newYaw, double pitchSum) {
        RowsBack back = rowsBack;
        if (back != null) {
            back.restore(inputData.getRows(), next);
            trimEndYaw = back.endYaw;
        }
        if (next < inputData.size() && !isClosing(next)) {
            InputRow after = inputData.get(next);
            double yawShift = (double) trimEndYaw - newYaw;
            if (yawShift != 0.0 && !after.isYawLocked()) {
                Float yaw = after.getYaw();
                after.setYaw((float) ((yaw == null ? 0.0 : yaw) + yawShift));
            }
            if (pitchSum != 0.0 && !after.isPitchLocked()) {
                Float pitch = after.getPitch();
                after.setPitch((float) ((pitch == null ? 0.0 : pitch) + pitchSum));
            }
        }
        trimEndYaw = newYaw;
    }

    void settleAfter() {
        AfterJob job = afterJob;
        if (job == null || job.thread.isAlive()) return;
        afterJob = null;
        rowsBack = job.back;
    }

    public int ticksBack() {
        return backTicks;
    }

    void keepAfterSpan(int e, List<InputRow> rows, double pitchSum) {
        if (spanFirst < 0) return;
        keepLater(e + rows.size(), ground.played(rows, searchStart, searchPatches, e).yaw, pitchSum);
        if (!oldPress.isEmpty()) {
            inputData.getBlockOverrides().replaceAll(withoutOld(inputData.getBlockOverrides().all()));
            oldPress = Collections.emptyList();
        }
        shiftOverrides(e, e + spanCurrent - 1, rows.size());
        spanCurrent = rows.size();
    }

    boolean limits() {
        return LIMIT > 0 || SMALL_LONG_LIMIT > 0 && feed.ticks() >= CALM_TAKES_LONG;
    }

    long tasSignature() {
        return tasSignature(goalRow());
    }

    long tasSignature(int goalAt) {
        long h = inputData.rowSignatureHash();
        BlockOverrides overrides = inputData.getBlockOverrides();
        h = h * 31 + (overrides == null ? 0 : overrides.modCount());
        Vec3dCore at = simulator.getStartPosition();
        Vec3dCore speed = simulator.getStartVelocity();
        h = h * 31 + Arrays.hashCode(new double[] {at.x, at.y, at.z, speed.x, speed.y, speed.z, simulator.getStartYaw()});
        TickConstraints tc = solverState.tickConstraintsOrNull(goalAt);
        if (tc == null) return h;
        for (Constraint c : tc.getConstraints()) {
            if (!ConstraintGoal.counts(c)) continue;
            h = h * 31 + Arrays.hashCode(new double[] {c.getField().ordinal(), c.getOp().ordinal(), c.getValue(),
                    c.getLo(), c.getHi(), c.isLoInclusive() ? 1 : 0, c.isHiInclusive() ? 1 : 0});
        }
        return h;
    }

    int goalRow() {
        if (mode == Mode.SHORTEN) return trimFirst + (liveTicks > 0 ? liveTicks : trimFrom);
        return liveTicks > 0 ? searchEnd + liveTicks : spanFirst >= 0 ? spanFirst + spanRows : endIndex();
    }

    RoutePatches frozenPatches() {
        return frozenPatches(live -> live);
    }

    RoutePatches frozenPatches(UnaryOperator<List<BlockOverride>> timing) {
        BlockOverrides live = inputData.getBlockOverrides();
        final BlockOverrides overrides = new BlockOverrides();
        if (live != null) overrides.replaceAll(timing.apply(new ArrayList<BlockOverride>(live.all())));
        return new RoutePatches() {
            @Override
            public List<BlockPatch> at(int row) {
                return overrides.isEmpty() ? Collections.<BlockPatch>emptyList() : overrides.patchesAtRow(row);
            }
        };
    }

    List<InputRow> fewerTurns(List<InputRow> rows) {
        return null;
    }

    void place(List<InputRow> rows, String source) {
        List<InputRow> copies = new ArrayList<InputRow>(rows.size());
        for (InputRow r : rows) copies.add(r.copy());
        List<InputRow> all = inputData.getRows();
        int e = searchEnd;
        double pitchSum = spanFirst >= 0 ? pitchMoved(e, spanCurrent, copies) : 0.0;
        if (liveTicks == 0) {
            putFirst(e, copies);
            insertedAt = e;
            firstInsertNanos = System.nanoTime();
            firstSource = source;
            stage("insert", firstInsertNanos, 0, copies.size());
        } else {
            long tr = System.nanoTime();
            int old = liveTicks;
            for (int i = 0; i < copies.size(); i++) all.set(e + i, copies.get(i));
            List<Integer> drop = new ArrayList<Integer>(old - copies.size());
            for (int i = e + old - 1; i >= e + copies.size(); i--) drop.add(i);
            inputData.removeRows(drop);
            solverState.onRowsRemoved(drop);
            stage("replace", tr, old, copies.size());
        }
        keepAfterSpan(e, copies, pitchSum);
        liveTicks = copies.size();
        liveSource = source;
        foundTicks = copies.size();
        failure = null;
    }

    public int improvingTicks() {
        return phase == Phase.RUNNING ? liveTicks : 0;
    }

    String refusal(String why) {
        if (refusalNoted) return "verify-failed";
        refusalNoted = true;
        return "verify-failed [" + why + "]";
    }

    void putFirst(int e, List<InputRow> copies) {
        List<InputRow> all = inputData.getRows();
        if (spanFirst < 0 || spanRows == 0) {
            dropReplaced();
            all.addAll(e, copies);
            solverState.onRowsInserted(e, copies.size(), inputData.size());
            keepJoint(e);
            if (spanFirst < 0) endRowId = -1;
            return;
        }
        int after = e + spanRows;
        int same = Math.min(spanRows, copies.size());
        solverState.clearConstraintsInRange(spanRows == 1 && isBlankLanding(e) ? e : e + 1, after - 1);
        for (int i = 0; i < same; i++) all.set(e + i, copies.get(i));
        if (copies.size() > same) {
            all.addAll(after, copies.subList(same, copies.size()));
            solverState.onRowsInserted(after, copies.size() - same, inputData.size());
            return;
        }
        List<Integer> drop = new ArrayList<Integer>(spanRows - same);
        for (int i = after - 1; i >= e + same; i--) drop.add(i);
        inputData.removeRows(drop);
        solverState.onRowsRemoved(drop);
    }

    void dropReplaced() {
        int rows = replaced + (joint == null ? 0 : 1);
        if (rows <= 0) return;
        List<Integer> drop = new ArrayList<Integer>(rows);
        for (int i = searchEnd + rows - 1; i >= searchEnd; i--) drop.add(i);
        inputData.removeRows(drop);
        solverState.onRowsRemoved(drop);
    }

    public static final class PathChoice {
        final List<Path> paths = new ArrayList<Path>();
        int first;
        int lead;
        int shown;

        public int count() {
            return paths.size();
        }

        public int ticks(int path) {
            return paths.get(path).rows.size() - lead;
        }

    }

    static final class Path {
        final double[] turns;
        final List<InputRow> rows;
        final List<InputRow> after;
        final List<BlockOverride> overrides;
        final int ticksBack;

        Path(double[] turns, List<InputRow> rows, List<InputRow> after, List<BlockOverride> overrides, int ticksBack) {
            this.turns = turns;
            this.rows = rows;
            this.after = after;
            this.overrides = overrides;
            this.ticksBack = ticksBack;
        }
    }

    final class AfterJob {
        final Thread thread;
        volatile RowsBack back;

        AfterJob(Supplier<RowsBack> reads) {
            thread = crew.urgent("pkc-route-after", () -> back = reads.get());
            thread.start();
        }
    }

    static final class Calmed {
        final double watch;
        final double sum;
        final double largest;
        final double worth;

        Calmed(List<List<InputRow>> choices, double[] turns, String note) {
            this.watch = turns[0];
            this.sum = turns[1];
            this.largest = turns[2];
            this.worth = turns[3];
        }

        @Override
        public String toString() {
            return String.format(Locale.ROOT, "%.2f %.0f/%.0f worth %.2f", watch, largest, sum, worth);
        }
    }
}
