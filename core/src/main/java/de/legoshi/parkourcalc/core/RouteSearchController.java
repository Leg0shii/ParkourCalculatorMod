package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.anglesolver.Medium;
import de.legoshi.parkourcalc.core.anglesolver.TickConstraints;
import de.legoshi.parkourcalc.core.concurrent.RunGroup;
import de.legoshi.parkourcalc.core.fastsim.FastWorld;
import de.legoshi.parkourcalc.core.fastsim.MovementRules;
import de.legoshi.parkourcalc.core.fastsim.Sines;
import de.legoshi.parkourcalc.core.fastsim.PressedBlocks;
import de.legoshi.parkourcalc.core.fastsim.SimTrace;
import de.legoshi.parkourcalc.core.fastsim.ExactVerdict;
import de.legoshi.parkourcalc.core.fastsim.FastPlayer;
import de.legoshi.parkourcalc.core.fastsim.FastSimulator;
import de.legoshi.parkourcalc.core.routesearch.CalmerLength;
import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.ports.Simulator;
import de.legoshi.parkourcalc.core.routesearch.BlockGrid;
import de.legoshi.parkourcalc.core.routesearch.ConstraintGoal;
import de.legoshi.parkourcalc.core.routesearch.RouteCompressor;
import de.legoshi.parkourcalc.core.routesearch.RouteLander;
import de.legoshi.parkourcalc.core.routesearch.RouteMemory;
import de.legoshi.parkourcalc.core.routesearch.RouteProbe;
import de.legoshi.parkourcalc.core.routesearch.RowsPlan;
import de.legoshi.parkourcalc.core.routesearch.DistanceField;
import de.legoshi.parkourcalc.core.routesearch.RouteSearch;
import de.legoshi.parkourcalc.core.routesearch.RouteSearchConfig;
import de.legoshi.parkourcalc.core.routesearch.RouteShortener;
import de.legoshi.parkourcalc.core.routesearch.RouteWarmup;
import de.legoshi.parkourcalc.core.routesearch.PlanSearch;
import de.legoshi.parkourcalc.core.routesearch.RouteAhead;
import de.legoshi.parkourcalc.core.routesearch.RouteSmoothing;
import de.legoshi.parkourcalc.core.routesearch.WaveRoute;
import de.legoshi.parkourcalc.core.sim.AABB;
import de.legoshi.parkourcalc.core.sim.BlockOverride;
import de.legoshi.parkourcalc.core.sim.BlockOverrides;
import de.legoshi.parkourcalc.core.sim.BlockPatch;
import de.legoshi.parkourcalc.core.sim.Checkpoint;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.Supplier;

public final class RouteSearchController {

    public enum Phase { IDLE, RUNNING, FOUND, FAILED }

    public enum Mode { ROUTE, SHORTEN }

    private static final double KEPT_QUIET_SECONDS = 4.0;
    private static final double KEPT_QUIET_SHARE = 2.0;
    private static final long REFUSED_NANOS = 3_000_000_000L;
    private static final int FIELD_MARGIN = 16;
    private static final int FIELD_BELOW = 24;
    private static final long LANDER_SLICE_NANOS = 200_000_000L;
    private static final long FIRST_SLICE_NANOS = Math.max(1L, 25L) * 1_000_000L;
    private static final int PROBE_LANDERS = 2;
    private static final long PROBE_MAX_ROW_NANOS = 64_000_000_000L;
    private static final long LANE_POLL_MILLIS = 50L;
    private static final int RIVAL_POOL = 24;
    private static final double EARLY_LEAST_SECONDS = 1.5;
    private static final double EARLY_PER_SECOND = 2.0;
    private static final double EARLY_MOST_SECONDS = 8.0;
    private static final long EARLY_QUIET_NANOS = 5000L * 1_000_000L;
    private static final int CALM_TAKES_LONG = 100;
    private static final String[] EBB_RESTS = "swap-lane,splice-lane,window-lane,squeeze-lane,mix-lane,engine-beside".split(",");
    private static final int MOST_THREADS = 14;
    private static final int CORES_PER_FREE = 6;
    private static final Map<String, Double> SHARES_ENGINE = shares("pkc.route.sharesEngine", "field:20,snapshot:20,staged:12,staged-retry:12,engine:6,engine-beside:4,calm:4");
    private static final Map<String, Double> SHARES_BEFORE = shares("pkc.route.sharesBefore",
            "field:20,snapshot:20,plan:8,press:8,hop:8,staged:8,staged-retry:8,front-narrow:6,chain:4,search:2,tails:2,lander:2,front-lander:2,front-beam:1,front-retry:1,probe:1,exact:0.5");
    private static final Map<String, Double> SHARES_FAR = shares("pkc.route.sharesFar",
            "field:20,snapshot:20,chain:16,plan:2,press:8,hop:1,staged:2,front-narrow:0.5,search:0.5,tails:0.5,lander:1,front-lander:1,front-beam:0.2,front-retry:0.2,probe:0.5,exact:0.2");
    private static final Map<String, Double> SHARES_PRESSED = shares("pkc.route.sharesPressed",
            "press:16,plan:3,exact:2,hop:1,staged:1,front-narrow:0.5,chain:0.5,search:0.5,tails:0.5,front-beam:0.3,front-retry:0.3");
    private static final Map<String, Double> SHARES_AFTER = shares("pkc.route.sharesAfter",
            "calm:20,plan:8,press:8,swap-lane:5,splice-lane:3,window-lane:2,chain:4,unloop:4,squeeze-lane:1,exact:2,front-beam:0.5,front-narrow:0.5,front-retry:0.5,staged:0.5,search:1");
    private static final Map<String, Double> SHARES_QUIET = shares("pkc.route.sharesQuiet",
            "calm:20,plan:6,press:6,swap-lane:5,exact:6,splice-lane:1,window-lane:1,chain:4,squeeze-lane:0.5,front-beam:0.3,front-narrow:0.3,front-retry:0.3,staged:0.3,tails:0.5,search:1");
    private static final Map<String, Double> SHARES_LATE = shares("pkc.route.sharesLate",
            "calm:20,plan:6,press:6,swap-lane:1,exact:6,splice-lane:1,window-lane:1,chain:4,squeeze-lane:0.5,front-beam:0.3,front-narrow:0.3,front-retry:0.3,staged:0.3,tails:0.5,search:1");
    private static final Map<String, Double> SHARES_LONG = shares("pkc.route.sharesLong",
            "chain:10,calm:1,plan:1,swap-lane:0.5,splice-lane:0.5,window-lane:0.5,unloop:1,squeeze-lane:0.3,exact:0.2,front-beam:0.2,front-narrow:0.2,front-retry:0.2,staged:0.3,search:1");
    private static final Map<String, Double> SHARES_LONG_QUIET = shares("pkc.route.sharesLongQuiet",
            "chain:10,calm:1,plan:0.5,swap-lane:0.3,splice-lane:0.3,window-lane:0.3,unloop:1,squeeze-lane:0.3,exact:10,front-beam:0.2,front-narrow:0.2,front-retry:0.2,staged:0.2,search:1");
    private static final double SWAP_OWED = 5.0;
    private static final double SWAP_OWED_WEIGHT = 8.0;
    private static final double SWAP_LEADS = 4.0;
    private static final int SWAP_LATELY = 3;
    private static final String SWAP_LANE = "swap-lane";
    private static final double FEW_PLAN_ALONE = 16.0;
    private static final double PLAN_ALONE = 0.0;
    private static final String[] NOBODY = new String[0];
    private static final String[] WAIT_FOR_PLAN = "search,staged,staged-retry,front-narrow,front-beam,front-retry,tails,lander,front-lander,probe,exact".split(",");
    private static final String[] WAIT_FOR_EXACT = "engine,engine-beside,plan,press,hop,staged,staged-retry,chain,search,tails,lander,probe,front-narrow,front-beam,front-retry,front-lander,swap-lane,splice-lane,window-lane,squeeze-lane".split(",");
    private static final String ENGINE_TASK = "engine";
    private static final String ENGINE_HELPS = "engine-beside";
    private static final int LIMIT = limit(Runtime.getRuntime().availableProcessors());
    private static final int SEARCH_LIMIT = LIMIT == 0 ? 0 : Math.max(LIMIT, Math.min(8, Runtime.getRuntime().availableProcessors() - 1));
    private static final int FIRST_LIMIT = LIMIT == 0 ? 0 : Math.max(SEARCH_LIMIT, burst(Runtime.getRuntime().availableProcessors()));
    private static final long FIRST_LIMIT_NANOS = 5000L * 1_000_000L;
    private static final long GAINS_COME_NANOS = 300L * 1_000_000L;
    private static final int LANE_THREADS = 4;
    private static final int CALM_LIMIT = 4;
    private static final int LONG_CALM_LIMIT = 8;
    private static final int LONG_LIMIT = 8;
    private static final int SMALL_LONG_LIMIT = Runtime.getRuntime().availableProcessors();
    private static final int CALM_BESIDE = CALM_LIMIT;
    private static final long CHECK_STEP_NANOS = 2500 * 1000L;
    private static final int CHECK_STEPS_FROM = 80;
    private static final int NEAR_MISSES = 200;
    private static final double NEAR_MISS_RADIUS = 0.5;
    private static final long SLICE_NANOS = 40_000_000L;
    private static final int GIVE_WAY = 3;
    private static final int GIVE_WAY_BELOW = 12;
    private static final long GIVE_WAY_AFTER_NANOS = 4000L * 1_000_000L;
    private static final int GIVE_WAY_SMALL = 8;
    private static final int TURNS = 4;
    private static final long HALF_AFTER_NANOS = 1000L * 1_000_000L;
    private static final long TURNS_AFTER_NANOS = 2000L * 1_000_000L;
    private static final long GIVE_WAY_SMALL_NANOS = 0L * 1_000_000L;
    private static final int[] BEAMS = {300, 1500};
    private static final int FAST_BEAM = 3000;
    private static final int FAST_WIDER = 3;
    private static final long ARCHIVE_BYTES_PER_ENTRY = 700L;
    private static final long ARCHIVE_MOST_BYTES = 600_000_000L;
    private static final long HEAP_POLL_NANOS = 500_000_000L;
    private static final double HEAP_SWAP_SHARE = 0.75;
    private static final double HEAP_CHAIN_SHARE = 0.85;
    private static final double HEAP_STOP_SHARE = 0.92;
    private static final long HEAP_SETTLE_NANOS = 3_000_000_000L;
    private static final String HEAP_FULL = "Stopped: the game is almost out of memory";
    private static final int[] FAST_HOLDS = {4, 8};
    private static final double FAST_GROUP_MARGIN = 15.0;
    private static final long WAVE_NANOS = 20_000_000_000L;
    private static final double[][] PORTFOLIO = {{0.0, 0.0}, {5.0, 0.0}, {5.0, 0.15}, {10.0, 0.3}};
    private static final double SHORTEN_SPREAD = 0.25;
    private static final int FAST_RANDOM = 0;
    public static final int MAX_TICKS = 1000;
    private static final double HINT_SPAN = 16.0;
    private static final int HINT_DEPTH = 32;
    private static final double BODY_HEIGHT = 1.8;
    private static final long TRIM_NANOS = 40_000_000_000L;
    private static final long TRIM_STAGE_NANOS = 10_000_000_000L;
    private static final long TRIM_STALL_NANOS = 4_000_000_000L;
    private static final long TRIM_ROW_NANOS = 200L * 1_000_000L;
    private static final long TRIM_PLAN_NANOS = 15_000L * 1_000_000L;
    private static final long TRIM_SWAP_NANOS = 3_000_000_000L;
    private static final long TRIM_LONG_ROW_NANOS = 400L * 1_000_000L;
    private static final long TRIM_LONG_QUIET_NANOS = 18_000L * 1_000_000L;
    private static final double TRIM_REACH = 0.1;
    private static final double TRIM_HEIGHT = 1.0e-6;
    private static final int MOST_AFTER = 1002;
    private static final int RETRY_ROWS = 20;

    private final InputData inputData;
    private final AngleSolverState solverState;
    private final Simulator simulator;
    private final MinecraftAccess mc;
    private final IntFunction<Checkpoint> checkpointAt;
    private final Runnable ensureSimulated;
    private final IntConsumer onUserChange;

    private int endRowId = -1;
    private List<Constraint> joint;
    private boolean startsInAir;
    private volatile RetryProbe probe;
    private volatile boolean probing;
    private final Object laneLock = new Object();
    private final Object exactLock = new Object();
    private List<InputRow> laneBest;
    private static final long EXACT_AFTER_NANOS = 3000L * 1_000_000L;
    private volatile String exactNote = "";
    private volatile int stagedShare;
    private final java.util.concurrent.atomic.AtomicReference<List<InputRow>> carriedRows =
            new java.util.concurrent.atomic.AtomicReference<List<InputRow>>();
    private final java.util.concurrent.atomic.AtomicInteger chainLanes = new java.util.concurrent.atomic.AtomicInteger();
    private volatile List<InputRow> firstRaw;
    private final List<List<InputRow>> basins = new ArrayList<List<InputRow>>();
    private final List<List<InputRow>> basinsSeen = new ArrayList<List<InputRow>>();
    private final Object frontLock = new Object();
    private volatile int frontShare;
    private final List<RouteSearch> frontSearches = new ArrayList<RouteSearch>();
    private volatile FieldJob fieldJob;
    private volatile WaveRoute swapping;
    private volatile boolean trimCovered;
    private volatile boolean trimChained;
    private List<InputRow> plainBest;
    private volatile String firstSource = "";
    private long wideStart;
    private final java.util.concurrent.atomic.AtomicBoolean warmupCancel = new java.util.concurrent.atomic.AtomicBoolean();
    private long refusedSince;
    private boolean walkedAfterRefusal;
    private boolean refusalNoted;
    private boolean warmupStarted;
    private volatile String warmupNote = "no warm-up";
    private volatile String p0Note = "";

    private String probeNote = "";
    private volatile String landerNote = "";
    private Phase phase = Phase.IDLE;
    private int foundTicks;
    private volatile RouteSearch search;
    private volatile boolean portfolioStopped;
    private volatile long portfolioExpanded;
    private volatile long portfolioNanos;
    private ConstraintGoal goal;
    private DistanceField field;
    private long sliceNanos = SLICE_NANOS;
    private long fieldNanos;
    private Checkpoint searchStart;
    private int searchEnd;
    private int beamStage;
    private long rowsSignature;
    private boolean resultNoted;
    private long resultRows;
    private long failedSignature;
    private boolean takenBack;
    private boolean noFastWorld;
    private boolean refused;
    private int gainTicks;
    private double gainSeconds;
    private PathChoice settledChoice;
    private java.util.function.BooleanSupplier prefersCalmer = () -> false;
    private String failure;
    private long expanded;
    private long elapsedNanos;
    private long baseExpanded;
    private long baseElapsed;
    private int depth;
    private int deepest;
    private volatile PlanSearch planned;
    private List<InputRow> reference = Collections.emptyList();
    private RouteSearch lastSearch;
    private Consumer<RouteSearchConfig> tuning;
    private boolean fastModel = true;
    private int fastBeam = FAST_BEAM;
    private int fastThreads;
    private volatile FastRoute fast;
    private RouteSearch.Patches searchPatches;
    private volatile Thread worker;
    private volatile Throwable workerError;
    private volatile RouteShortener shortener;
    private volatile RouteCompressor compressor;
    private volatile WaveRoute wave;
    private volatile String calmNote = "";
    private volatile String choiceNote = "";
    private volatile int stops;
    private final List<Rival> rivals = new ArrayList<Rival>();
    private boolean runLogPending;
    private boolean spent;
    private boolean heapStopped;
    private volatile boolean chainTooBig;
    private long beamsStoppedAt;
    private volatile boolean beamsTooBig;
    private double shareAtStart;
    private boolean searchKept;
    private long heapReadAt;
    private java.util.function.DoubleSupplier heapShare = RouteHeap::shareAfterCollection;
    private volatile long waveStarted;
    private int shortenedFrom;
    private Mode mode = Mode.ROUTE;
    private int trimFirst;
    private int trimLast;
    private int trimFrom;
    private volatile int trimBest;
    private volatile boolean calmsOwn;
    private volatile boolean calmsRest;
    private long trimStarted;
    private volatile long firstFoundNanos;
    private long searchStartedNanos;
    private final StringBuilder stages = new StringBuilder();
    private int insertedAt = -1;
    private volatile int liveTicks;
    private volatile boolean userStopped;
    private volatile String lastGuideNote = "";
    private volatile List<InputRow> liveRows;
    private final List<List<InputRow>> refusedRows = new ArrayList<List<InputRow>>();
    private final RouteAhead ahead = new RouteAhead(new RouteMemory());
    private volatile String aheadNote = "";
    private java.util.function.BooleanSupplier busy = () -> false;
    private boolean freesMiddle;
    private java.util.function.BooleanSupplier pressesButtons = () -> false;
    private IntFunction<Float> pitchAt = row -> 0f;
    private IntFunction<Vec3dCore> placeAt = row -> null;
    private static final double FAR = 30.0;
    private volatile boolean noWorldRead;
    private AfterJob afterJob;
    private RoutePress buttonPress;
    private PressJob pressJob;
    private static final int NOT_YET = 1_000_000;
    private List<BlockOverride> oldPress = Collections.emptyList();
    private boolean fewer;
    private List<BlockOverride> searchOverrides = Collections.emptyList();
    private List<BlockOverride> pressBlocks = Collections.emptyList();
    private int pressedAt = -1;
    private int[] pressClicks = new int[0];
    private boolean nothingToPress;
    private String pressNote = "";
    private volatile RowsBack rowsBack;
    private BackJob backJob;
    private CheckJob checkJob;
    private CheckJob checked;
    private boolean checksInSteps;
    private RemoteCheck remoteCheck;
    private RowsBack.Fit backFit;
    private boolean backHeld;
    private int backTicks;
    private boolean backCalm;
    private boolean keptShown;
    private volatile RouteCrew crew = new RouteCrew();
    private Map<String, Double> shared;
    private double swapWeight;
    private int markedTicks;
    private volatile boolean onlyCalm;
    private final RunGroup warming = new RunGroup("pkc-route-warming");
    private final RouteFrames frames = new RouteFrames();
    private long haltAt = Long.MAX_VALUE;
    private long stoppedAt;
    private long overSince;
    private boolean ending;
    private RunGroup slowStopTold;
    private volatile RouteFeed feed = new RouteFeed(null, null, null, 1, 0, 0L);
    private volatile InputRow feedTemplate;
    private volatile float feedCame;
    private volatile String liveSource = "";
    private long firstInsertNanos;
    private float trimEndYaw;
    private int endAt = -1;
    private int replaced;
    private int spanFirst = -1;
    private int spanRows;
    private int spanCap = Integer.MAX_VALUE;
    private int spanCurrent;
    private volatile List<RetryRow> retryStarts;
    private static final int PRESS_SHARE = 3;
    private static final String TOO_FAR = "The goal is too far away for one search";
    private static final String STILL_STOPPING = "The last search is still stopping, press again in a moment";
    private static final long LAST_RUN_WAIT_MILLIS = 500L;
    private static final long STOP_GRACE_NANOS = 100_000_000L;
    private static final long CALM_GRACE_NANOS = 600_000_000L;
    private static final long LONG_CALM_GRACE_NANOS = 1000L * 1_000_000L;
    private static final int LONG_CALM_TICKS = 100;
    private static final long MEMORY_GRACE_NANOS = 3_000_000_000L;
    private static final long SLOW_STOP_NANOS = 2_000_000_000L;
    private List<Integer> retries;
    private volatile long findDeadline = Long.MAX_VALUE;
    private volatile boolean deadlineHit;
    private long airFirstNanos = 5_000_000_000L;
    private long retryNanos = 8_000_000_000L;
    private long retryTotalNanos = 24_000_000_000L;
    private long retryStarted;

    public RouteSearchController(InputData inputData, AngleSolverState solverState, Simulator simulator,
                                 MinecraftAccess mc, IntFunction<Checkpoint> checkpointAt, Runnable ensureSimulated,
                                 IntConsumer onUserChange) {
        this.inputData = inputData;
        this.solverState = solverState;
        this.simulator = simulator;
        this.mc = mc;
        this.checkpointAt = checkpointAt;
        new RouteEarlierPress(mc, simulator, checkpointAt);
        this.ensureSimulated = ensureSimulated;
        this.onUserChange = onUserChange;
    }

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

    private boolean resultIsOld() {
        if (!resultNoted || phase != Phase.FOUND && phase != Phase.FAILED) return false;
        return inputData.rowSignatureHash() != resultRows || phase == Phase.FAILED && tasSignature() != failedSignature;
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
            gainSeconds = elapsedSeconds();
        }
    }

    private void settlePath() {
        PathChoice choice = pathChoice();
        if (choice == null || choice == settledChoice) return;
        settledChoice = choice;
        if (prefersCalmer.getAsBoolean()) showPath(1);
    }

    void setPrefersCalmer(java.util.function.BooleanSupplier prefersCalmer) {
        this.prefersCalmer = prefersCalmer;
    }

    void setPlaceAt(IntFunction<Vec3dCore> placeAt) {
        this.placeAt = placeAt;
    }

    void setPressesButtons(java.util.function.BooleanSupplier pressesButtons, IntFunction<Float> pitchAt) {
        this.pressesButtons = pressesButtons;
        this.pitchAt = pitchAt;
    }

    int pressedAt() {
        return pressedAt < 0 || insertedAt < 0 ? -1 : insertedAt + pressedAt;
    }

    boolean nothingToPress() {
        return nothingToPress;
    }

    int[] pressedTicks() {
        if (pressedAt() < 0) return new int[0];
        int[] out = pressClicks.clone();
        for (int i = 0; i < out.length; i++) out[i] += insertedAt;
        return out;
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
        buttonPress = new RoutePress(base, timeline, planStart(f, template), g,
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
            if (search != null) search.cancel();
        }
        return false;
    }

    private final class PressJob {
        final RoutePress.Found found;
        final Thread thread;
        volatile RowsBack.Fit fit;

        PressJob(RowsBack back, FastRoute from, RoutePress.Found found, ConstraintGoal goal, java.util.function.BooleanSupplier stopped) {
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
        RouteSearch.Patches patches = row -> blocks.patchesAtRow(row);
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

    void joins(int lead) {
        if (phase != Phase.RUNNING) return;
        TickConstraints landing = solverState.tickConstraintsOrNull(endAt);
        joinStart = checkpointAt.apply(endAt - lead);
        if (landing == null || joinStart == null) return;
        joinBetween = new ConstraintGoal(landing.getConstraints());
        joinLead = lead;
    }

    private volatile RouteRun remote;
    private RouteBefore before;
    private long beforeSignature;
    private long beforeSince;
    private boolean beforeAsked;
    private int mostThreads;
    private long pausedAt;
    private long freedAt = Long.MIN_VALUE;
    private boolean begunBefore;
    private RouteRun taken;
    private boolean beforePresses;
    private int beforeLead;
    private RouteKeeper keeper;
    private RouteKeeper.Ask keptAsk;
    private static final int KEPT_NEAR = 1;
    private static final int KEPT_NONE = 2;
    private int keptFrom;
    private long servedAsk;
    private List<InputRow> hint;
    private volatile List<InputRow> planHint;
    private String keptRules;
    private List<InputRow> beforeJoint;
    private boolean remoteOff;
    private boolean remoteRefused;
    private boolean remoteOffers;
    private boolean trimKeepsLater;
    private RouteHelperWire.Press asked;
    private List<InputRow> remoteAfter = Collections.emptyList();
    private int remoteBack;

    private boolean goesAway() {
        return !remoteOff && !quiet && fastModel && RouteHelper.isReady();
    }

    private String rulesVersion() {
        FastWorld probe = mc.runOnServerThread(() -> mc.snapshotFastWorld(0, 0, 0, 0, 0, 0, Collections.<BlockPatch>emptyList()));
        return probe == null ? "" : probe.rules().version;
    }

    private boolean checksRemoteInSteps(RouteHelperWire.Route r) {
        return r.lead == 0 && r.first == searchEnd && r.blocks.isEmpty();
    }

    private final class RemoteCheck {
        final RouteHelperWire.Route route;
        final long began = System.nanoTime();
        private Checkpoint at = searchStart;
        private int tick;
        private boolean lands;

        RemoteCheck(RouteHelperWire.Route route) {
            this.route = route;
        }

        boolean step() {
            return mc.runOnServerThread(this::play);
        }

        private boolean play() {
            long until = System.nanoTime() + CHECK_STEP_NANOS;
            simulator.restoreCheckpoint(at);
            try {
                while (tick < route.rows.size()) {
                    simulator.setBlockPatches(searchPatches.at(searchEnd + tick));
                    simulator.applyInput(route.rows.get(tick));
                    simulator.tick();
                    tick++;
                    if (tick < route.rows.size() && System.nanoTime() >= until) {
                        at = simulator.saveCheckpoint();
                        return false;
                    }
                }
            } finally {
                simulator.setBlockPatches(Collections.<BlockPatch>emptyList());
            }
            lands = goal.reached(RouteProbe.read(simulator));
            return true;
        }
    }

    private void forgetRemote() {
        RouteRun r = remote;
        remote = null;
        remoteCheck = null;
        remoteRefused = false;
        remoteOffers = false;
        if (r != null) r.forget();
    }

    private boolean startsHelper(int e, Vec3dCore from) {
        boolean trims = mode == Mode.SHORTEN;
        boolean span = !trims && spanFirst >= 0;
        int next = trims ? trimLast + 1 : span ? spanFirst + spanRows : endIndex();
        RouteHelperWire.Press p = new RouteHelperWire.Press();
        p.start = e;
        p.end = next;
        p.span = span;
        p.trims = trims;
        p.keepsLater = trims && trimKeepsLater;
        p.fewer = fewer;
        asked = p;
        if (!goesAway()) return false;
        if (next > inputData.size() || !trims && next == inputData.size()) return false;
        int[] box = FastRoute.box(from, goal.region());
        if (box == null) return false;
        endAt = e;
        p.lead = trims ? 0 : joinLead;
        p.spanRows = trims ? trimFrom : spanRows;
        if (hint != null) p.hint.addAll(hint);
        p.threads = fastThreads;
        p.box = box;
        tellRows(p, span || trims ? Math.min(inputData.size(), next + MOST_AFTER) : next + 1);
        long began = System.nanoTime();
        Sines.follow(mc::sineAndCosine);
        if (Sines.kind() == Sines.Kind.ASKED) return false;
        boolean goesOn = taken != null && p.lead == beforeLead;
        if (taken != null && !goesOn) taken.forget();
        remote = goesOn ? taken : RouteHelper.press(p, mc);
        taken = null;
        stage(remote == null ? "own process not ready" : goesOn ? "own process, begun before the press" : "own process", began, 0, 0);
        return remote != null;
    }

    private void tellRows(RouteHelperWire.Press p, int all) {
        int e = p.start;
        int next = p.end;
        p.first = Math.max(0, e - Math.max(RETRY_ROWS, p.lead) - 1);
        p.goalAtEnd = endRowId >= 0 && endIndex() == next;
        p.presses = pressesButtons.getAsBoolean();
        for (int i = p.first; i < all; i++) {
            p.rows.add(inputData.get(i));
        }
        for (int i = p.first; i <= Math.min(next, inputData.size() - 1); i++) {
            p.pitches.add(pitchAt.apply(i));
        }
        for (int i = e; i <= Math.min(next, inputData.size() - 1); i++) {
            TickConstraints at = solverState.tickConstraintsOrNull(i);
            p.constraints.add(at == null ? Collections.<Constraint>emptyList() : at.getConstraints());
        }
        if (inputData.getBlockOverrides() != null) p.overrides.addAll(inputData.getBlockOverrides().all());
        mc.runOnServerThread(() -> {
            for (int i = p.first; i <= e; i++) {
                Checkpoint at = checkpointAt.apply(i);
                p.starts.add(at == null ? null : FastRoute.Start.read(simulator, at));
            }
            Checkpoint after = all > next + 1 ? checkpointAt.apply(next) : null;
            if (after != null) p.after = FastRoute.Start.read(simulator, after);
            return null;
        });
    }

    private void lookBefore() {
        RouteBefore look = before;
        if (look == null || !fastModel) return;
        look.poll();
        boolean ready = phase() == Phase.IDLE && canSearch() && !busy.getAsBoolean();
        long now = System.nanoTime();
        long signature = ready ? aheadSignature() : 0L;
        if (signature != beforeSignature) {
            beforeSignature = signature;
            beforeSince = now;
            beforeAsked = false;
            look.drop();
            return;
        }
        if (!ready || beforeAsked || now - beforeSince < RouteBefore.WAIT_NANOS || remote != null && !remote.state().done || !RouteHelper.isReady()) return;
        beforeAsked = true;
        beforePresses = pressesButtons.getAsBoolean();
        int lead = jointLead(startIndex());
        beforeLead = lead;
        RouteKeeper.Ask ask = endAsk();
        if (ask == null) return;
        int e = ask.first;
        int next = endIndex();
        int[] box = FastRoute.box(ask.place, ask.where.region());
        if (box == null || RouteChunks.refusal(mc, ask.place, ask.where.region()) != null) return;
        if (look.had(ask) || keeper.knows(ask)) return;
        List<RouteKept> near = keeper.near(ask);
        look.begin(ask, near.isEmpty() ? null : new RouteNearRun(ask, near, Integer.MAX_VALUE, MAX_TICKS, true, keeper.store().build()).onlyBends(), known -> {
            RouteHelperWire.Press p = new RouteHelperWire.Press();
            p.start = e;
            p.end = next;
            p.span = true;
            p.spanRows = next - e;
            p.lead = lead;
            p.threads = fastThreads;
            p.most = RouteBefore.THREADS;
            p.box = box;
            if (known != null) p.hint.addAll(known);
            tellRows(p, next + 1);
            Sines.follow(mc::sineAndCosine);
            return Sines.kind() == Sines.Kind.ASKED ? null : RouteHelper.press(p, mc);
        });
    }

    RouteKeeper.Ask endAsk() {
        int e = startIndex();
        int next = endIndex();
        if (next < e || next >= inputData.size() || !isClosing(next) || !oldPress.isEmpty()) return null;
        FastRoute.Start from = keeper.read(e);
        if (from == null) return null;
        ConstraintGoal plain = new ConstraintGoal(solverState.tickConstraintsOrNull(next).getConstraints());
        if (!FastRoute.inReach(from.position, plain.region())) return null;
        ConstraintGoal where = new ConstraintGoal(plain.constraints(), surfaceHint(plain.region(), from.position.y));
        return new RouteKeeper.Ask(e, from, inputData.get(Math.max(0, e - 1)), where, pressesButtons.getAsBoolean() ? 1 : 0, 0L, 0, 0L, frozenPatches(), rules());
    }

    private String rules() {
        if (keptRules == null || keptRules.isEmpty()) keptRules = rulesVersion();
        return keptRules;
    }

    void setMost(int threads) {
        mostThreads = threads;
        begunBefore = threads > 0;
    }

    private void limit(RunGroup own, int threads) {
        own.limit(mostThreads > 0 && (threads <= 0 || threads > mostThreads) ? mostThreads : threads);
    }

    private void pollRemote() {
        if (phase != Phase.RUNNING) return;
        RouteRun r = remote;
        boolean trims = mode == Mode.SHORTEN;
        boolean changed = tasSignature() != rowsSignature || !trims && liveTicks == 0 && startIndex() != endAt;
        RouteHelperWire.State s = r.state();
        boolean over = s.over || r.broken();
        elapsedNanos = System.nanoTime() - searchStartedNanos;
        expanded = s.expanded;
        depth = s.depth;
        if (changed) {
            forgetRemote();
            if (liveTicks == 0) {
                fail("Stopped: the TAS changed");
                return;
            }
            takenBack = true;
            phase = Phase.FOUND;
            failure = null;
            return;
        }
        if (r instanceof RouteHelper.Run && !userStopped) {
            RouteHelper.Run begun = (RouteHelper.Run) r;
            if (begun.outdated()) {
                forgetRemote();
                searchesAnew(KEPT_NONE);
                stage("the blocks have changed since the goal was marked", System.nanoTime(), 0, 0);
                return;
            }
            if (begun.comparing()) return;
        }
        if (remoteCheck == null) {
            RouteHelperWire.Route route = r.take();
            if (route != null && checksRemoteInSteps(route)) remoteCheck = new RemoteCheck(route);
            else if (route != null) showRemote(route);
        }
        if (remoteCheck != null) {
            if (remoteCheck.step()) {
                showRemote(remoteCheck.route);
                remoteCheck = null;
            }
            return;
        }
        if (remoteRefused && liveTicks == 0 && !userStopped) {
            searchesAfter(r);
            return;
        }
        if (!over || !remoteRefused && r.waiting()) return;
        nothingToPress = s.nothingToPress;
        if (liveTicks > 0) {
            if (r.known() && joinsKnown()) return;
            if (!r.known() && !userStopped && r.broken() && pressedAt < 0 && goesOnInside()) return;
            if (r instanceof RouteKeptRun && !((RouteKeptRun) r).note().isEmpty()) stage("kept [" + ((RouteKeptRun) r).note() + "]", searchStartedNanos, liveTicks, liveTicks);
            if (r instanceof RouteNearRun) stage("near routes [" + ((RouteNearRun) r).note() + "]", searchStartedNanos, 0, liveTicks);
            remoteOffers = pressedAt < 0;
            if (trims) trimBest = liveTicks;
            else rememberWritten();
            phase = Phase.FOUND;
            failure = null;
            return;
        }
        if (!userStopped && (r.broken() || s.failure == null)) {
            searchesAfter(r);
            return;
        }
        if (!trims && !userStopped && RouteChunks.gapOnTheWay(mc, startPosition(searchStart), goal.region())) fail(RouteChunks.BETWEEN);
        else fail(s.failure == null ? "Stopped" : s.failure);
    }

    void setKept(RouteStore store) {
        keeper = store == null ? null : new RouteKeeper(mc, simulator, checkpointAt, store, crew);
        before = keeper == null ? null : new RouteBefore(mc, crew, keeper, MAX_TICKS);
        if (store != null) store.open();
    }

    void hint(List<InputRow> rows) {
        hint = rows.isEmpty() ? null : rows;
    }

    private boolean startsKept(int e) {
        keptAsk = null;
        beforeJoint = null;
        if (keeper == null || quiet || !fastModel || mode != Mode.ROUTE) return false;
        long began = System.nanoTime();
        boolean span = spanFirst >= 0;
        int next = span ? spanFirst + spanRows : endIndex();
        FastRoute.Start from = keeper.read(e);
        if (from == null || next < e) return false;
        long after = 0L;
        if (next < inputData.size() && !isClosing(next)) {
            FastRoute.Start end = keeper.read(next);
            if (end == null) return false;
            after = RouteKept.mixed(RouteKept.startHash(end, null), RouteKept.rowsHash(inputData.getRows().subList(next, Math.min(inputData.size(), next + MOST_AFTER))));
            for (BlockOverride o : searchOverrides) after = RouteKept.mixed(RouteKept.mixed(after, BlockPatch.posKey(o.x, o.y, o.z)), 31L * o.startTick + o.endTick);
        }
        FastRoute.Start joined = joinLead > 0 ? keeper.read(e - joinLead) : null;
        keptAsk = new RouteKeeper.Ask(e, from, inputData.get(Math.max(0, e - 1)), goal, pressesButtons.getAsBoolean() ? 1 : 0, after,
                joinLead, joined == null ? 0L : RouteKept.startHash(joined, null), searchPatches, rules());
        if (taken != null) return false;
        List<RouteKeeper.Match> known = keptFrom > 0 ? Collections.<RouteKeeper.Match>emptyList() : keeper.find(keptAsk, spanCap, span ? copies(inputData.getRows().subList(e, next)) : Collections.<InputRow>emptyList());
        boolean shown = false;
        for (RouteKeeper.Match m : known) shown |= m.shown;
        boolean trusts = keptAsk.after == 0L && !shown;
        long asks = RouteKept.mixed(RouteKept.mixed(keptAsk.start, keptAsk.goal), keptAsk.after);
        if (servedAsk != asks) servedAsk = 0L;
        if (servedAsk != 0L && !known.isEmpty()) {
            RouteKeeper.Match best = known.get(0);
            List<InputRow> rows = best.kept.route().rows;
            hint = copies(rows.subList(best.from, rows.size()));
            stage("known route served before, searching on from it", began, 0, best.ticks());
            return false;
        }
        if (shown) known = Collections.<RouteKeeper.Match>emptyList();
        List<RouteKept> near = !known.isEmpty() || fewer || keptFrom >= KEPT_NONE ? Collections.<RouteKept>emptyList() : keeper.near(keptAsk);
        if (known.isEmpty() && near.isEmpty()) return false;
        RouteHelperWire.Press p = new RouteHelperWire.Press();
        p.start = e;
        p.end = next;
        p.span = span;
        p.fewer = fewer;
        asked = p;
        endAt = e;
        if (known.isEmpty()) {
            RouteNearRun bends = new RouteNearRun(keptAsk, near, spanCap, MAX_TICKS, trusts, keeper.store().build());
            remote = bends;
            bends.begin(crew, mc);
            stage("near routes, " + near.size() + " known", began, 0, 0);
            return true;
        }
        servedAsk = asks;
        RouteKeptRun run = new RouteKeptRun(keptAsk, known, MAX_TICKS, keeper.store());
        remote = run;
        run.begin(crew, mc);
        stage("kept route from tick " + known.get(0).from, began, 0, known.get(0).ticks());
        return true;
    }

    private void keepRoute() {
        if (keeper == null) return;
        RouteKeeper.Ask ask = keptAsk;
        if (ask != null && phase != Phase.RUNNING) {
            keptAsk = null;
            if (phase == Phase.FOUND && (!(remote instanceof RouteKeptRun) || ((RouteKeptRun) remote).fresh()) && pressedAt < 0 && liveTicks > 0 && insertedAt == ask.first
                    && searchEnd == ask.first && tasSignature() == rowsSignature && ask.first + liveTicks <= inputData.size()) keep(ask);
        }
        if (keeper.busy()) keeper.poll(() -> phase == Phase.FOUND && tasSignature() == rowsSignature);
    }

    private void keep(RouteKeeper.Ask ask) {
        int lead = beforeJoint == null ? 0 : turnedBefore;
        if (lead > 0 && lead != ask.lead) return;
        List<InputRow> shown = copies(inputData.getRows().subList(ask.first - lead, ask.first + liveTicks));
        List<InputRow> plain = lead > 0 ? beforeJoint : shown;
        if (plain.size() != liveTicks) return;
        boolean settled = secondsSinceGain() >= Math.max(KEPT_QUIET_SECONDS, KEPT_QUIET_SHARE * gainSeconds);
        boolean whole = !deadlineHit && (!userStopped || settled);
        int next = ask.first + liveTicks;
        RouteKept was = remote instanceof RouteKeptRun ? ((RouteKeptRun) remote).kept() : null;
        keeper.keep(ask, new RouteKeeper.Result(plain, shown, ask.after == 0L ? null : copies(rowsAfter(next)), backTicks, whole, was == null ? remote instanceof RouteNearRun : was.derived, was == null ? userStopped || deadlineHit ? 0 : RouteKept.SETTLED : ((RouteKeptRun) remote).passes(),
                () -> !checksLength() && !lookingForCalmer(), this::endState));
    }

    private RouteHelperWire.State endState() {
        if (remote != null) return remote.state();
        RouteHelperWire.State s = new RouteHelperWire.State();
        s.verdict = exactVerdict();
        tellLonger(s);
        return s;
    }

    private boolean joinsKnown() {
        if (joining == null) return smoothsJoint();
        if (joining.running()) return true;
        RouteJoint done = joining;
        joining = null;
        showJoint(done);
        return false;
    }

    private void searchesAfter(RouteRun r) {
        boolean refused = remoteRefused;
        if (!r.known()) {
            stage(refused ? "own process: the game refused its route" : "own process ended", System.nanoTime(), 0, 0);
            searchesInside();
            return;
        }
        boolean exact = r instanceof RouteKeptRun;
        String why = refused ? "known route refused by the game" : exact ? "kept route: the blocks have changed" : "near routes [" + ((RouteNearRun) r).note() + "]";
        if (!exact) hint = ((RouteNearRun) r).hint();
        if (refused && exact) keeper.drop(((RouteKeptRun) r).kept());
        searchesAnew(exact ? KEPT_NEAR : KEPT_NONE);
        stage(why, System.nanoTime(), 0, 0);
    }

    private void searchesAnew(int from) {
        keptFrom = from;
        try {
            searchesAgain();
        } finally {
            keptFrom = 0;
            hint = null;
        }
    }

    private void searchesInside() {
        remoteOff = true;
        try {
            searchesAgain();
        } finally {
            remoteOff = false;
        }
    }

    private void searchesAgain() {
        RouteHelperWire.Press p = asked;
        phase = Phase.IDLE;
        if (p.trims && p.keepsLater) shortenSpan(p.start, p.end - 1);
        else if (p.trims) shorten(p.start, p.end - 1);
        else if (p.fewer) improvePress(p.start, p.end - 1);
        else if (p.span) searchSpan(p.start, p.end - 1);
        else press();
    }

    private boolean goesOnInside() {
        boolean later = asked.span || asked.keepsLater;
        Mode was = mode;
        int ticks = liveTicks;
        int first = searchEnd;
        int from = trimFrom;
        forgetRemote();
        remoteOff = true;
        phase = Phase.IDLE;
        try {
            if (later) shortenSpan(first, first + ticks - 1);
            else shorten(first, first + ticks - 1);
        } finally {
            remoteOff = false;
        }
        if (phase == Phase.RUNNING) {
            calmsRest = true;
            stage("own process ended, the search goes on in the game", System.nanoTime(), ticks, ticks);
            return true;
        }
        mode = was;
        trimFrom = from;
        liveTicks = ticks;
        foundTicks = ticks;
        insertedAt = first;
        failure = null;
        return false;
    }

    private void settleRemote() {
        RouteRun r = remote;
        if (r == null || phase == Phase.RUNNING) return;
        if (resultIsOld()) {
            forgetRemote();
            return;
        }
        RouteHelperWire.State s = r.state();
        if (!remoteOffers || phase != Phase.FOUND || s.longer == null || tasSignature() != rowsSignature) return;
        remoteOffers = false;
        if (s.longer.size() - s.lead <= liveTicks) return;
        if (s.lead > 0) {
            if (s.lead == turnedBefore && passes(s.lead, s.longer, searchPatches)) offerJoint(searchEnd - s.lead, s.lead,
                    copies(inputData.getRows().subList(searchEnd - s.lead, searchEnd + liveTicks)), s.shortTurns, s.longer, s.longerTurns);
            return;
        }
        if (turnedBefore > 0 || !passes(0, s.longer, searchPatches)) return;
        offerRemote(s);
    }

    private void offerRemote(RouteHelperWire.State s) {
        List<InputRow> all = inputData.getRows();
        int next = searchEnd + liveTicks;
        int kept = s.longerAfter.size();
        if (next + kept > all.size()) return;
        List<InputRow> after = copies(all.subList(next, next + kept));
        List<InputRow> moved = copies(after);
        for (int i = 0; i < kept; i++) steer(moved.get(i), s.longerAfter.get(i));
        List<BlockOverride> overrides = new ArrayList<BlockOverride>(inputData.getBlockOverrides().all());
        boolean later = mode == Mode.SHORTEN || spanFirst >= 0;
        PathChoice choice = new PathChoice();
        choice.first = searchEnd;
        choice.paths.add(new Path(s.shortTurns, copies(all.subList(searchEnd, next)), after, overrides, backTicks));
        choice.paths.add(new Path(s.longerTurns, s.longer, moved, later ? shifted(overrides, searchEnd, next - 1, s.longer.size()) : overrides, s.longerBack));
        pathChoice = choice;
    }

    private static void steer(InputRow row, InputRow like) {
        if (!java.util.Objects.equals(row.getYaw(), like.getYaw())) row.setYaw(like.getYaw());
        if (!java.util.Objects.equals(row.getPitch(), like.getPitch())) row.setPitch(like.getPitch());
        for (InputRow.Key k : InputRow.Key.ALL) if (row.isKeyActive(k) != like.isKeyActive(k)) row.setKeyActive(k, like.isKeyActive(k));
    }

    private void showRemoteJoint(RouteHelperWire.Route r) {
        if (r.first != searchEnd || r.lead != joinLead || pressedAt >= 0 || r.rows.size() != r.lead + liveTicks) return;
        long began = System.nanoTime();
        boolean lands = passes(r.lead, r.rows, searchPatches);
        stage("joint", began, 0, lands ? r.lead : 0);
        if (!lands) return;
        turnRows(searchEnd - r.lead, r.lead, r.rows);
        joinLead = 0;
        onUserChange.accept(searchEnd - r.lead);
        rowsSignature = tasSignature();
    }

    private void showRemote(RouteHelperWire.Route r) {
        if (r.lead > 0) {
            showRemoteJoint(r);
            return;
        }
        if (liveTicks == 0 && r.first != searchEnd && r.first < endAt) {
            Checkpoint cp = checkpointAt.apply(r.first);
            if (cp == null) return;
            searchStart = cp;
            searchEnd = r.first;
            replaced = endAt - r.first + spanRows;
            startsInAir = false;
        }
        int most = liveTicks > 0 ? liveTicks : mode == Mode.SHORTEN ? trimFrom : spanCap;
        if (r.first != searchEnd || r.rows.isEmpty() || r.rows.size() > most) return;
        final BlockOverrides blocks = new BlockOverrides();
        List<BlockOverride> own = new ArrayList<BlockOverride>(searchOverrides);
        own.addAll(r.blocks);
        blocks.replaceAll(own);
        RemoteCheck done = remoteCheck != null && remoteCheck.route == r ? remoteCheck : null;
        long began = done != null ? done.began : System.nanoTime();
        boolean lands = done != null ? done.lands : passes(0, r.rows, r.blocks.isEmpty() ? searchPatches : row -> blocks.patchesAtRow(row));
        stage(!lands ? "verify-failed" : done != null ? "verify in steps" : "verify", began, r.rows.size(), lands ? r.rows.size() : 0);
        if (!lands) {
            remoteRefused = true;
            return;
        }
        if (firstFoundNanos == 0L) firstFoundNanos = System.nanoTime();
        remoteAfter = r.after;
        remoteBack = r.back;
        if (mode == Mode.SHORTEN) {
            replaceTrim(r.rows);
            if (firstInsertNanos == 0L) firstInsertNanos = began;
            liveRows = r.rows;
            liveSource = r.source;
            rowsSignature = tasSignature();
            return;
        }
        dropPress();
        place(r.rows, r.source);
        steerBack(r.rows, searchEnd);
        if (!r.blocks.isEmpty() || r.clicks.length > 0) {
            pressBlocks = r.blocks;
            pressedAt = r.clicks[0];
            pressClicks = r.clicks;
            List<BlockOverride> live = new ArrayList<BlockOverride>(inputData.getBlockOverrides().all());
            live.addAll(pressBlocks);
            inputData.getBlockOverrides().replaceAll(live);
        }
        liveRows = r.rows;
        onUserChange.accept(searchEnd);
        rowsSignature = tasSignature();
    }

    private boolean passes(int lead, List<InputRow> rows, RouteSearch.Patches patches) {
        final Checkpoint cp = lead > 0 ? joinStart : searchStart;
        final int first = searchEnd - lead;
        final ConstraintGoal g = goal;
        final ConstraintGoal between = joinBetween;
        return mc.runOnServerThread(() -> {
            simulator.restoreCheckpoint(cp);
            try {
                for (int i = 0; i < rows.size(); i++) {
                    if (lead > 0 && i == lead && !between.reached(RouteProbe.read(simulator))) return false;
                    simulator.setBlockPatches(patches.at(first + i));
                    simulator.applyInput(rows.get(i));
                    simulator.tick();
                }
            } finally {
                simulator.setBlockPatches(Collections.<BlockPatch>emptyList());
            }
            return g.reached(RouteProbe.read(simulator));
        });
    }

    private void dropPress() {
        if (pressedAt < 0) return;
        List<BlockOverride> live = new ArrayList<BlockOverride>(inputData.getBlockOverrides().all());
        live.removeAll(pressBlocks);
        inputData.getBlockOverrides().replaceAll(live);
        pressBlocks = Collections.emptyList();
        pressedAt = -1;
    }

    private void forgetExact() {
        synchronized (exactLock) {
            exactNote = "";
        }
    }

    ExactVerdict exactVerdict() {
        if (remote != null) return remote.state().verdict;
        if (missesPresses()) return null;
        return null;
    }

    String exactNote() {
        return exactNote;
    }

    boolean checksLength() {
        if (remote != null) return remote.state().checks;
        return false;
    }

    private boolean missesPresses() {
        return (pressesButtons.getAsBoolean() || pressedAt >= 0);
    }

    boolean shortestPossible(int ticks) {
        ExactVerdict v = exactVerdict();
        return v != null && v.state == ExactVerdict.State.SETTLED && v.shortest(ticks);
    }

    boolean lookingForCalmer() {
        return longerJob != null || remote != null && phase != Phase.RUNNING && remote.state().choosing;
    }

    double secondsSinceGain() {
        return Math.max(0.0, elapsedSeconds() - gainSeconds);
    }

    boolean keepsOldRows() {
        return spanFirst >= 0 && spanCap < Integer.MAX_VALUE;
    }

    boolean refused() {
        return refused;
    }

    boolean lacksFastWorld() {
        return noFastWorld;
    }

    public Mode mode() {
        return mode;
    }

    public int trimFrom() {
        return trimFrom;
    }

    public int trimTicks() {
        int best = trimBest;
        return best > 0 ? best : trimFrom;
    }

    public boolean isRunning() {
        return phase == Phase.RUNNING;
    }

    public boolean startsInAir() {
        return mode == Mode.ROUTE && startsInAir;
    }

    public int startTick() {
        return searchEnd + 1;
    }

    public String failure() {
        return failure;
    }

    public int depth() {
        return depth;
    }

    public long expanded() {
        return expanded;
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
        InputRow end = blankLike(rows.get(rows.size() - 1));
        rows.add(end);
        solverState.onRowsInserted(rows.size() - 1, 1, rows.size());
        endRowId = end.getId();
        phase = Phase.IDLE;
        mode = Mode.ROUTE;
        failure = null;
        onUserChange.accept(rows.size() - 1);
        return rows.size() - 1;
    }

    int addNextEnd() {
        if (isRunning()) return -1;
        endRowId = -1;
        return addEnd();
    }

    private int startIndex() {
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

    private boolean isClosing(int index) {
        return index == inputData.size() - 1 && isIdle(index);
    }

    boolean isBlankLanding(int index) {
        TickConstraints at = solverState.tickConstraintsOrNull(index);
        return isIdle(index) && at != null && !new ConstraintGoal(at.getConstraints()).isEmpty();
    }

    private void keepJoint(int row) {
        List<Constraint> kept = joint;
        joint = null;
        if (kept != null && replaced == 0) solverState.tickConstraints(row).getConstraints().addAll(kept);
    }

    public void setReference(List<InputRow> rows) {
        List<InputRow> copies = new ArrayList<InputRow>();
        if (rows != null) {
            for (InputRow r : rows) copies.add(r.copy());
        }
        reference = copies;
    }

    void setTuning(Consumer<RouteSearchConfig> tuning) {
        this.tuning = tuning;
    }

    void setSliceNanos(long sliceNanos) {
        this.sliceNanos = sliceNanos;
    }

    long fieldNanos() {
        return fieldNanos;
    }

    void keepSearch() {
        searchKept = true;
    }

    RouteSearch lastSearch() {
        return lastSearch;
    }

    int beamWidth() {
        if (fast != null) return beamStage == 0 ? fastBeam : fastBeam * FAST_WIDER;
        return BEAMS[beamStage];
    }

    void setFastModel(boolean on) {
        fastModel = on;
    }

    void setFastBeam(int beam) {
        fastBeam = beam > 0 ? beam : FAST_BEAM;
    }

    void setShortenNanos(long nanos) {
        Math.max(0L, nanos);
    }

    int shortenedFrom() {
        return shortenedFrom;
    }

    void setFastThreads(int threads) {
        fastThreads = Math.max(0, threads);
    }

    private static Map<String, Double> shares(String property, String given) {
        Map<String, Double> shares = new LinkedHashMap<String, Double>();
        for (String lane : System.getProperty(property, given).split(",")) {
            int at = lane.indexOf(':');
            shares.put(lane.substring(0, at), Double.parseDouble(lane.substring(at + 1)));
        }
        return shares;
    }

    static int limit(int cores) {
        return cores >= 16 ? 8 : cores >= 8 ? cores / 2 : 0;
    }

    static int burst(int cores) {
        return Math.max(workersOn(cores), cores * 3 / 4);
    }

    private int calmThreads() {
        return LIMIT > 0 ? Math.min(leadingWorkers(), CALM_LIMIT) : leadingWorkers();
    }

    private int workerCount() {
        return LIMIT > 0 ? Math.min(allWorkers(), LANE_THREADS) : allWorkers();
    }

    private int leadingWorkers() {
        return LIMIT > 0 ? Math.min(allWorkers(), FIRST_LIMIT) : allWorkers();
    }

    private int allWorkers() {
        if (fastThreads > 0) return fastThreads;
        return workersOn(Runtime.getRuntime().availableProcessors());
    }

    private static int workersOn(int cores) {
        return Math.max(1, Math.min(MOST_THREADS, cores - Math.max(1, cores / CORES_PER_FREE)));
    }

    boolean usesFastModel() {
        return fast != null;
    }

    long fastSnapshotNanos() {
        return fast == null ? 0L : fast.snapshotNanos;
    }

    public int foundTicks() {
        return foundTicks;
    }

    FastWorld[] calmTimeline() {
        FastRoute f = fast;
        if (f == null) return null;
        FastWorld[] t = f.timeline(searchPatches, searchEnd, 40);
        return t != null ? t : new FastWorld[] {f.world};
    }

    String fastStart() {
        FastRoute f = fast;
        if (f == null || !(f.start instanceof de.legoshi.parkourcalc.core.fastsim.FastSimulator.State)) return "-";
        return ((de.legoshi.parkourcalc.core.fastsim.FastSimulator.State) f.start).player.describe();
    }

    String calmNote() {
        return feed.note() + calmNote;
    }

    double firstFoundSeconds() {
        long f = firstFoundNanos;
        return f == 0L ? Double.NaN : (f - searchStartedNanos) / 1.0e9;
    }

    int insertedAt() {
        return insertedAt;
    }

    String stageTimeline() {
        synchronized (stages) {
            return stages.toString();
        }
    }

    private void stage(String name, long from, int before, int after) {
        long now = System.nanoTime();
        synchronized (stages) {
            stages.append(String.format(Locale.ROOT, "%s %.1f-%.1fs %d->%d; ", name, (from - searchStartedNanos) / 1e9,
                    (now - searchStartedNanos) / 1e9, before, after));
        }
    }

    private static int size(List<InputRow> rows) {
        return rows == null ? 0 : rows.size();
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
        deadlineHit = false;
        trimFirst = first;
        trimLast = last;
        trimFrom = last - first + 1;
        trimBest = 0;
        calmsOwn = false;
        calmsRest = false;
        elapsedNanos = 0;
        expanded = 0;
        depth = 0;
        deepest = 0;
        planned = null;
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
        final RouteSearch.Patches p = frozenPatches();
        final RouteProbe end = played(human, cp, p, first);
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
        Vec3dCore startPos = startPosition(cp);
        if (!FastRoute.inReach(startPos, goal.region())) {
            fail(TOO_FAR);
            return;
        }
        field = null;
        searchStart = cp;
        searchEnd = first;
        searchPatches = p;
        final AABB region = goal.region();
        boolean away = goesAway();
        final FastRoute.Start from = away ? null : mc.runOnServerThread(() -> FastRoute.Start.read(simulator, cp));
        fast = null;
        failure = null;
        phase = Phase.RUNNING;
        resultNoted = false;
        gainTicks = 0;
        gainSeconds = 0.0;
        trimStarted = System.nanoTime();
        searchStartedNanos = trimStarted;
        resetOffers(trimFrom);
        rowsSignature = tasSignature();
        userStopped = false;
        stops = 0;
        runLogPending = true;
        spent = true;
        heapStopped = false;
        chainTooBig = false;
        beamsTooBig = false;
        RouteHeap.mark();
        shareAtStart = heapShare.getAsDouble();
        firstFoundNanos = 0L;
        synchronized (stages) {
            stages.setLength(0);
        }
        if (!away) launchTrim(human, startPos, from);
        else if (!startsHelper(first, startPos)) searchesInside();
    }

    private String trimRefusal(int first, int last) {
        if (first < 0 || last >= inputData.size() || last <= first) return "Pick at least two ticks from Start to End";
        if (isEnd(last) || (endRowId >= 0 && endIndex() >= first && endIndex() <= last)) return "There is a goal without a route between Start and End";
        return rowsRefusal(first, last, false);
    }

    private String rowsRefusal(int first, int last, boolean presses) {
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

    private ConstraintGoal trimGoal(int next, RouteProbe end) {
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

    private void launchTrim(final List<InputRow> human, final Vec3dCore startPos, final FastRoute.Start from) {
        final FastRoute read = fast;
        final int index = searchEnd;
        final RouteSearch.Patches patches = searchPatches;
        final ConstraintGoal g = goal;
        final InputRow template = human.get(0);
        feedTemplate = template;
        feedCame = turnBefore(index);
        workerError = null;
        portfolioStopped = false;
        shortener = null;
        compressor = null;
        wave = null;
        trimCovered = false;
        trimChained = false;
        noWorldRead = false;
        worker = crew.thread("pkc-route-shorten", () -> {
            FastRoute f = read != null ? read : worldFor(from, g.region(), patches, index);
            if (f != null) trimWorker(human, f, index, patches, g, template, startPos);
        });
        worker.start();
    }

    private FastRoute worldFor(FastRoute.Start from, AABB region, RouteSearch.Patches patches, int row) {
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
            RouteShortener sh = shortener;
            if (sh != null) sh.cancel();
            RouteCompressor rcx = compressor;
            if (rcx != null) rcx.cancel();
        }
        elapsedNanos = System.nanoTime() - trimStarted;
        RouteShortener sh = shortener;
        if (sh != null && sh.current() != null) depth = sh.current().depth();
        WaveRoute w = wave;
        if (w != null) depth = w.depth();
        RouteCompressor rc = compressor;
        if (rc != null) {
            int len = rc.length();
            if (len > 0 && len < trimTicks()) trimBest = len;
        }
        if (!changed) publishTrim();
        if (worker != null && worker.isAlive()) return;
        if ((!portfolioStopped || userStopped) && tasSignature() == rowsSignature) publishTrim();
        if (changed) {
            backJob = null;
            checkJob = null;
        }
        if (backJob != null || checkJob != null || !changed && (rowsBack != null || afterJob != null || checksInSteps) && feed.waiting()) return;
        compressor = null;
        shortener = null;
        if (noWorldRead) {
            noFastWorld = true;
            fail("Improve does not work on this Minecraft version yet");
            return;
        }
        if (liveTicks > 0) {
            trimBest = liveTicks;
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
        if (calmsRest) {
            liveTicks = trimFrom;
            foundTicks = trimFrom;
            insertedAt = trimFirst;
            phase = Phase.FOUND;
            failure = null;
            return;
        }
        if (workerError != null) {
            fail("Shortening failed: " + workerError);
            return;
        }
        fail("No shorter path found");
    }

    public static final class PathChoice {
        private final List<Path> paths = new ArrayList<Path>();
        private int first;
        private int lead;
        private int shown;

        public int count() {
            return paths.size();
        }

        public int ticks(int path) {
            return paths.get(path).rows.size() - lead;
        }

    }

    private static final class Path {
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

    private final class LongerJob {
        final int first;
        final List<InputRow> shortest;
        final double[] now;
        final CalmerLength.Result longer;
        final Thread thread;
        volatile RowsBack.Fit fit;

        LongerJob(int first, List<InputRow> shortest, double[] now, CalmerLength.Result longer, RowsBack back, ConstraintGoal goal,
                  java.util.function.BooleanSupplier stopped) {
            this.first = first;
            this.shortest = shortest;
            this.now = now;
            this.longer = longer;
            thread = crew.urgent("pkc-route-back", () -> fit = back.fit(Collections.singletonList(longer.rows), goal::reached, stopped));
            thread.start();
        }
    }

    private PathChoice pathChoice;
    private LongerJob longerJob;
    private final RouteJoint.Memory written = new RouteJoint.Memory();
    private RouteJoint joining;
    private Checkpoint joinStart;
    private ConstraintGoal joinBetween;
    private int joinLead;
    private long joinSignature;
    private int turnedBefore;

    public PathChoice pathChoice() {
        return phase == Phase.FOUND && pathChoice != null && tasSignature() == rowsSignature ? pathChoice : null;
    }

    private void offerCalmerPath(int first) {
        CalmerLength.Result longer = feed.longer();
        if (longer == null || fast == null || longer.rows.size() <= liveTicks || first + liveTicks > inputData.size()) return;
        List<InputRow> shortest = copies(inputData.getRows().subList(first, first + liveTicks));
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
        List<InputRow> after = copies(inputData.getRows().subList(next, next + kept));
        List<InputRow> moved = copies(longer);
        moved.addAll(copies(after));
        if (kept > 0) turnAfter(moved, longer.size(), first, shortest, longer, fit);
        List<InputRow> joined = copies(moved.subList(0, longer.size()));
        double[] seen = fit == null ? turns : waveOn(feedTemplate).turns(joined);
        if (fit != null && !CalmerLength.worthATick(seen, now)) return;
        List<BlockOverride> overrides = new ArrayList<BlockOverride>(inputData.getBlockOverrides().all());
        PathChoice choice = new PathChoice();
        choice.first = first;
        choice.paths.add(new Path(now, shortest, after, overrides, backTicks));
        choice.paths.add(new Path(seen, joined, copies(moved.subList(longer.size(), moved.size())),
                later ? shifted(overrides, first, next - 1, longer.size()) : overrides, fit == null ? 0 : fit.ticksAfter()));
        pathChoice = choice;
        rowsSignature = tasSignature();
    }

    private void rememberWritten() {
        if (insertedAt < 0 || insertedAt + liveTicks > inputData.size()) return;
        written.add(inputData.getRows().subList(insertedAt, insertedAt + liveTicks));
    }

    private int jointLead(int e) {
        if (!fastModel || !isBlankLanding(e)) return 0;
        int lead = written.lead(inputData.getRows(), e);
        for (int i = 1; i < lead; i++) {
            TickConstraints at = solverState.tickConstraintsOrNull(e - i);
            if (at != null && !at.getConstraints().isEmpty()) lead = i;
        }
        return lead;
    }

    private void readJoint(int e) {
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

    private boolean smoothsJoint() {
        if (joinLead == 0 || stops > 1 || pressedAt >= 0 || fast == null && (remote == null || !remote.known())) return false;
        int next = searchEnd + liveTicks;
        if (next < inputData.size() && !isClosing(next)) return false;
        List<InputRow> all = inputData.getRows();
        List<InputRow> route = all.subList(searchEnd, next);
        if (joinLead + liveTicks > RouteJoint.MOST_TICKS || !RouteJoint.rough(route)) return false;
        int first = searchEnd - joinLead;
        List<InputRow> longer = null;
        CalmerLength.Result calmer = feed.longer();
        if (calmer != null && calmer.rows.size() > liveTicks && verify(calmer.rows) == null) {
            longer = copies(all.subList(first, searchEnd));
            longer.addAll(copies(calmer.rows));
        }
        joining = new RouteJoint(mc, simulator, joinStart, first, joinLead, copies(all.subList(first, next)), longer,
                searchPatches, joinBetween, goal, workerCount(), crew);
        joinLead = 0;
        joinSignature = rowsSignature;
        joining.begin();
        return true;
    }

    private boolean showJoint(RouteJoint done) {
        RouteJoint.Smooth shortest = done.calm();
        stage("joint [" + done.note() + "]", System.nanoTime(), 0, shortest == null ? 0 : done.lead);
        if (shortest == null || rowsSignature != joinSignature) return false;
        turnRows(done.first, done.lead, shortest.rows);
        forgetExact();
        RouteJoint.Smooth longer = done.longer();
        if (longer != null && CalmerLength.worthATick(longer.turns, shortest.turns)) {
            offerJoint(done.first, done.lead, shortest.rows, shortest.turns, longer.rows, longer.turns);
        }
        onUserChange.accept(done.first);
        rowsSignature = tasSignature();
        return true;
    }

    private void turnRows(int first, int lead, List<InputRow> rows) {
        List<InputRow> all = inputData.getRows();
        beforeJoint = copies(all.subList(first + lead, first + rows.size()));
        List<InputRow> fresh = copies(rows);
        for (int i = 0; i < fresh.size(); i++) all.set(first + i, fresh.get(i));
        liveRows = rows.subList(lead, rows.size());
        turnedBefore = lead;
    }

    private void offerJoint(int first, int lead, List<InputRow> shortest, double[] shortTurns, List<InputRow> longer, double[] longerTurns) {
        List<BlockOverride> overrides = new ArrayList<BlockOverride>(inputData.getBlockOverrides().all());
        List<InputRow> none = Collections.emptyList();
        PathChoice choice = new PathChoice();
        choice.first = first;
        choice.lead = lead;
        choice.paths.add(new Path(shortTurns, shortest, none, overrides, 0));
        choice.paths.add(new Path(longerTurns, longer, none,
                shifted(overrides, searchEnd, searchEnd + liveTicks - 1, longer.size() - lead), 0));
        pathChoice = choice;
    }

    int turnedBefore() {
        return mode == Mode.ROUTE ? turnedBefore : 0;
    }

    private void turnAfter(List<InputRow> all, int next, int first, List<InputRow> shortest, List<InputRow> longer, RowsBack.Fit fit) {
        RowsBack back = rowsBack;
        if (back != null) back.putOld(all, next);
        double facing = back != null ? back.endYaw : played(shortest, searchStart, searchPatches, first).yaw;
        InputRow after = all.get(next);
        double shift = facing - played(longer, searchStart, searchPatches, first).yaw;
        if (shift != 0.0 && !after.isYawLocked()) after.setYaw((float) ((after.getYaw() == null ? 0.0 : after.getYaw()) + shift));
        if (fit != null) fit.write(all, 0);
    }

    private static List<InputRow> copies(List<InputRow> rows) {
        List<InputRow> out = new ArrayList<InputRow>(rows.size());
        for (InputRow r : rows) out.add(r.copy());
        return out;
    }

    public void showPath(int path) {
        PathChoice choice = pathChoice();
        if (choice == null || path == choice.shown || path < 0 || path >= choice.paths.size()) return;
        Path to = choice.paths.get(path);
        List<InputRow> fresh = copies(to.rows);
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
        if (mode == Mode.SHORTEN) trimBest = fresh.size();
        liveRows = to.rows.subList(choice.lead, to.rows.size());
        backTicks = to.ticksBack;
        if (spanFirst >= 0) spanCurrent = liveTicks;
        if (mode == Mode.ROUTE) rememberWritten();
        onUserChange.accept(first);
        rowsSignature = tasSignature();
        resultNoted = false;
    }

    private void replaceTrim(List<InputRow> rows) {
        final List<InputRow> fresh = new ArrayList<InputRow>(rows.size());
        for (InputRow r : rows) fresh.add(r.copy());
        final Checkpoint cp = searchStart;
        final RouteSearch.Patches p = searchPatches;
        final int first = trimFirst;
        float newYaw = played(fresh, cp, p, first).yaw;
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
        trimBest = m;
        insertedAt = trimFirst;
        foundTicks = m;
        failure = null;
        onUserChange.accept(trimFirst);
    }

    private void shiftOverrides(int first, int last, int kept) {
        BlockOverrides overrides = inputData.getBlockOverrides();
        if (overrides == null || overrides.isEmpty()) return;
        overrides.replaceAll(shifted(overrides.all(), first, last, kept));
    }

    static List<BlockOverride> shifted(List<BlockOverride> rows, int first, int last, int kept) {
        int cut = last - first + 1 - kept;
        int keptEnd = first + kept;
        int after = last + 2;
        List<BlockOverride> next = new ArrayList<BlockOverride>(rows.size());
        for (BlockOverride o : rows) {
            int s = o.startTick;
            int e = o.endTick;
            boolean inside = s >= keptEnd + 1 && s < after && e != BlockOverride.NO_END && e < after;
            if (inside) {
                next.add(o);
                continue;
            }
            int ns = s >= after ? s - cut : Math.min(s, keptEnd + 1);
            int ne = e == BlockOverride.NO_END ? e : e >= after ? e - cut : Math.min(e, keptEnd);
            next.add(ns == s && ne == e ? o : o.withTicks(ns, ne));
        }
        return next;
    }

    boolean isFar() {
        int last = inputData.size() - 1;
        int end = endIndex() >= 0 ? endIndex() : last >= 0 && isBlankLanding(last) ? last : solverState.getRouteEndTick();
        boolean closes = end >= 0 && end <= last && isBlankLanding(end);
        int start = closes ? end > 1 && isBlankLanding(end - 1) ? end - 1 : end : solverState.getRouteStartTick();
        Vec3dCore from = end < 0 || end > last || start < 0 ? null : placeAt.apply(start);
        TickConstraints at = from == null ? null : solverState.tickConstraintsOrNull(end);
        if (at == null || at.getConstraints().isEmpty()) return false;
        AABB to = new ConstraintGoal(at.getConstraints()).region();
        double x = Math.max(0.0, Math.max(to.min.x - from.x, from.x - to.max.x));
        double y = Math.max(0.0, Math.max(to.min.y - from.y, from.y - to.max.y));
        double z = Math.max(0.0, Math.max(to.min.z - from.z, from.z - to.max.z));
        return x * x + y * y + z * z > FAR * FAR;
    }

    public void windowShown(boolean solving) {
        boolean far = isFar();
        if (before != null && phase == Phase.IDLE && RouteHelper.changes(far)) {
            before.drop();
            beforeAsked = false;
        }
        if (mc.isReady() && RouteHelper.wanted(this::rulesVersion, remote != null || !isRunning(), far)) return;
        if (warmupStarted || isRunning() || solving || !mc.isReady()) return;
        warmupStarted = true;
        Thread t = warming.thread("warmup", "pkc-route-warmup", () -> {
            try {
                FastWorld probe = mc.runOnServerThread(() -> mc.snapshotFastWorld(0, 0, 0, 0, 0, 0,
                        Collections.<BlockPatch>emptyList()));
                if (probe == null || warmupCancel.get()) {
                    warmupNote = "warm-up skipped";
                    return;
                }
                long t0 = System.nanoTime();
                SimTrace.enter("warmup");
                int found = RouteWarmup.run(probe.rules(), RouteWarmup.DEFAULT_NANOS, RouteWarmup.threads(), warmupCancel);
                warmupNote = String.format(Locale.ROOT, "warm-up %d found in %.1fs%s", found, (System.nanoTime() - t0) / 1e9,
                        warmupCancel.get() ? ", cancelled" : "");
            } catch (Throwable e) {
                warmupNote = "warm-up failed: " + e;
            } finally {
                SimTrace.enter(null);
            }
        });
        t.start();
    }

    public void search() {
        if (!canSearch()) return;
        leaveSpan();
        press();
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

    private List<BlockOverride> pressedIn(int first, int last) {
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

    private boolean clickedAt(int first, int last, int startTick) {
        for (int i = Math.max(first, startTick - 2); i <= Math.min(last, startTick - 1); i++) {
            if (inputData.get(i).isKeyActive(InputRow.Key.RIGHT_CLICK)) return true;
        }
        return false;
    }

    private List<BlockOverride> beforeOld(List<BlockOverride> live) {
        List<BlockOverride> out = new ArrayList<BlockOverride>(live.size());
        for (BlockOverride o : live) out.add(oldPress.contains(o) ? o.withTicks(NOT_YET, NOT_YET) : o);
        return out;
    }

    private List<BlockOverride> withoutOld(List<BlockOverride> live) {
        List<BlockOverride> out = new ArrayList<BlockOverride>(live);
        out.removeAll(oldPress);
        return out;
    }

    private void leaveSpan() {
        spanFirst = -1;
        forgetAfter();
        spanRows = 0;
        spanCap = Integer.MAX_VALUE;
    }

    private void press() {
        taken = takesOver() ? before.handOver(fastThreads) : null;
        endWarmup();
        mode = Mode.ROUTE;
        searchStartedNanos = System.nanoTime();
        String was = SimTrace.enter("setup");
        try {
            begin();
        } finally {
            SimTrace.enter(was);
            if (taken != null) taken.forget();
            taken = null;
        }
    }

    private boolean takesOver() {
        return before != null && before.handsOver() && !fewer && hint == null && goesAway()
                && (spanFirst < 0 || spanFirst == startIndex() && spanFirst + spanRows == endIndex()) && aheadSignature() == beforeSignature
                && pressesButtons.getAsBoolean() == beforePresses;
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
        if (before != null) before.drop();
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
        chainTooBig = false;
        beamsTooBig = false;
        RouteHeap.mark();
        shareAtStart = heapShare.getAsDouble();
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
        if (fastModel && !FastRoute.inReach(startPos, plain.region())) {
            fail(TOO_FAR);
            return;
        }
        String unloaded = RouteChunks.refusal(mc, startPos, plain.region());
        if (unloaded != null) {
            fail(unloaded);
            return;
        }
        startsInAir = inAir(from);
        goal = new ConstraintGoal(plain.constraints(), surfaceHint(plain.region(), startPos.y));
        searchPatches = span ? frozenPatches(live -> shifted(beforeOld(live), spanFirst, spanFirst + spanRows - 1, MAX_TICKS)) : frozenPatches();
        List<BlockOverride> live = inputData.getBlockOverrides() == null ? Collections.<BlockOverride>emptyList()
                : new ArrayList<BlockOverride>(inputData.getBlockOverrides().all());
        searchOverrides = span ? shifted(beforeOld(live), spanFirst, spanFirst + spanRows - 1, MAX_TICKS) : live;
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
        stopProbe();
        probing = false;
        dropCarried();
        probeNote = "";
        stopStaged();
        stopFront();
        firstSource = "";
        wideStart = 0L;
        rowsSignature = tasSignature();
        failure = null;
        expanded = 0;
        elapsedNanos = 0;
        baseExpanded = 0;
        baseElapsed = 0;
        depth = 0;
        deepest = 0;
        planned = null;
        search = null;
        fast = null;
        refusedSince = 0L;
        walkedAfterRefusal = false;
        refusalNoted = false;
        phase = Phase.RUNNING;
        resultNoted = false;
        gainTicks = 0;
        gainSeconds = 0.0;
        planHint = null;
        boolean started = startsKept(e) || startsHelper(e, startPos);
        List<InputRow> first = hint;
        hint = null;
        if (started) return;
        planHint = fewer || mode != Mode.ROUTE ? null : first;
        final long fieldStart = System.nanoTime();
        final Vec3dCore from0 = startPos;
        final AABB region = goal.region();
        if (fastModel) {
            final FieldJob job = new FieldJob(e, cp, fieldStart);
            Thread t = crew.thread("pkc-route-field", () -> {
                SimTrace.enter("field");
                try {
                    job.field = mc.runOnServerThread(() -> DistanceField.build(worldGrid(), from0, region, FIELD_MARGIN, FIELD_BELOW,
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
            return;
        }
        fieldJob = null;
        String was = SimTrace.enter("field");
        field = DistanceField.build(worldGrid(), startPos, region, FIELD_MARGIN, FIELD_BELOW, new DistanceField.Costs());
        SimTrace.enter(was);
        finishBegin(e, cp, fieldStart, null);
    }

    private String oldRowsStay() {
        int best = feed.ticks();
        return best > 0 && best < Integer.MAX_VALUE
                ? String.format(Locale.ROOT, "The shortest new route has %d ticks, your %d ticks stay", best, spanRows)
                : String.format(Locale.ROOT, "No route of %d ticks or less found, your rows stay", spanRows);
    }

    private String spanRefusal(int first, int last) {
        if (last + 1 >= inputData.size()) return "End has to be a tick after Start";
        if (endRowId >= 0 && endIndex() >= first && endIndex() <= last) return "An unsearched goal lies between Start and End";
        return last < first ? null : rowsRefusal(first, last, pressesButtons.getAsBoolean());
    }

    private ConstraintGoal spanGoal(Checkpoint cp) {
        List<InputRow> old = new ArrayList<InputRow>(spanRows);
        for (int i = 0; i < spanRows; i++) old.add(inputData.get(spanFirst + i));
        RouteProbe end = played(old, cp, frozenPatches(), spanFirst);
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

    private RouteProbe played(List<InputRow> rows, Checkpoint cp, RouteSearch.Patches p, int first) {
        return mc.runOnServerThread(() -> {
            try {
                simulator.restoreCheckpoint(cp);
                for (int i = 0; i < rows.size(); i++) {
                    simulator.setBlockPatches(p.at(first + i));
                    simulator.applyInput(rows.get(i));
                    simulator.tick();
                }
                return RouteProbe.read(simulator);
            } finally {
                simulator.setBlockPatches(Collections.<BlockPatch>emptyList());
            }
        });
    }

    private double pitchOf(int first, int count) {
        double sum = 0.0;
        for (int i = first; i < first + count; i++) {
            Float pitch = inputData.get(i).getPitch();
            if (pitch != null) sum += pitch;
        }
        return sum;
    }

    private double pitchMoved(int first, int count, List<InputRow> fresh) {
        Float at = pitchAt.apply(first);
        double from = at == null ? 0.0 : at;
        return pitchAfter(from, inputData.getRows().subList(first, first + count)) - pitchAfter(from, fresh);
    }

    private static double pitchAfter(double pitch, List<InputRow> rows) {
        double now = pitch;
        for (InputRow row : rows) {
            if (row.getPitch() != null) now = row.isPitchLocked() ? row.getPitch() : now + row.getPitch();
        }
        return now;
    }

    private void keepLater(int next, float newYaw, double pitchSum) {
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

    private final class BackJob {
        final RouteFeed.Candidate candidate;
        final Thread thread;
        volatile RowsBack.Fit fit;

        BackJob(RowsBack back, RouteFeed.Candidate candidate, ConstraintGoal goal, java.util.function.BooleanSupplier stopped,
                java.util.function.BooleanSupplier patient) {
            this.candidate = candidate;
            List<List<InputRow>> choices = new ArrayList<List<InputRow>>(candidate.choices);
            if (!candidate.same) choices.add(candidate.plain);
            thread = crew.urgent("pkc-route-back", () -> fit = back.fit(choices, goal::reached, stopped, patient));
            thread.start();
        }
    }

    private final class AfterJob {
        final Thread thread;
        volatile RowsBack back;

        AfterJob(Supplier<RowsBack> reads) {
            thread = crew.urgent("pkc-route-after", () -> back = reads.get());
            thread.start();
        }
    }

    private void settleAfter() {
        AfterJob job = afterJob;
        if (job == null || job.thread.isAlive()) return;
        afterJob = null;
        rowsBack = job.back;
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

    private void steerBack(List<InputRow> rows, int first) {
        if (remote != null) {
            int next = first + rows.size();
            for (int i = 0; i < remoteAfter.size() && next + i < inputData.size(); i++) steer(inputData.get(next + i), remoteAfter.get(i));
            backTicks = remoteBack;
            return;
        }
        RowsBack back = rowsBack;
        if (back == null) return;
        RowsBack.Fit fit = backFit;
        backFit = null;
        backHeld = fit != null && fit.rows == rows;
        backCalm = backHeld && fit.calm();
        backTicks = backHeld ? fit.ticksAfter() : 0;
        if (backHeld) fit.write(inputData.getRows(), first);
    }

    private void forgetAfter() {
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

    public int ticksBack() {
        return backTicks;
    }

    private void rememberAfter(int first, int next, RouteSearch.Patches patches) {
        forgetAfter();
        if (remote != null) return;
        if (!fastModel || next >= inputData.size() || isClosing(next)) return;
        Checkpoint end = checkpointAt.apply(next);
        RouteSearch.Patches was = frozenPatches();
        RouteSearch.Patches stays = oldPress.isEmpty() ? was : frozenPatches(this::beforeOld);
        Supplier<RowsBack> reads = RowsBack.ask(mc, simulator, end, inputData.getRows(), first, next, patches, was, stays, placeAt);
        if (reads != null) afterJob = new AfterJob(reads);
        else rowsBack = RowsBack.of(mc, simulator, end, inputData.getRows(), first, next, patches, was, stays);
    }

    private void keepAfterSpan(int e, List<InputRow> rows, double pitchSum) {
        if (spanFirst < 0) return;
        keepLater(e + rows.size(), played(rows, searchStart, searchPatches, e).yaw, pitchSum);
        if (!oldPress.isEmpty()) {
            inputData.getBlockOverrides().replaceAll(withoutOld(inputData.getBlockOverrides().all()));
            oldPress = Collections.emptyList();
        }
        shiftOverrides(e, e + spanCurrent - 1, rows.size());
        spanCurrent = rows.size();
    }

    private Thread lookAround(FastRoute.Start start, AABB region, RouteSearch.Patches patches, int row, Consumer<FastRoute> ready) {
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
        fieldNanos = System.nanoTime() - fieldStart;
        stage("field", fieldStart, 0, 0);
        readRetryRows();
        boolean capped = startsInAir && !retryRange().isEmpty();
        probing = capped && fastModel;
        engineFirst = fastModel && pressedAt < 0;
        if (probing) {
            startAt(e, cp, Long.MAX_VALUE, seen);
            if (fast != null) startProbe();
        } else {
            startAt(e, cp, capped ? System.nanoTime() + airFirstNanos : Long.MAX_VALUE, seen);
        }
        startPress();
        settle();
    }

    private void startProbe() {
        String was = SimTrace.enter("probe setup");
        try {
            launchProbe();
        } finally {
            SimTrace.enter(was);
        }
    }

    private void launchProbe() {
        List<Integer> order = retryOrder();
        List<RetryRow> rows = new ArrayList<RetryRow>();
        for (int row : order) {
            RetryRow r = retryStart(row);
            if (r != null) rows.add(r);
        }
        if (rows.isEmpty()) return;
        RetryProbe p = new RetryProbe(rows, baseConfig(), goal, searchPatches);
        synchronized (frontLock) {
            RetryProbe had = probe;
            if (had != null && had.foundRows != null) return;
            probe = p;
        }
        Thread t = crew.thread("pkc-route-probe", p);
        t.start();
    }

    private void stopProbe() {
        RetryProbe p = probe;
        probe = null;
        if (p == null) return;
        p.stop();
        if (probeNote.isEmpty()) probeNote = p.note.isEmpty() ? "no route" : p.note;
    }

    private String liveProbeNote() {
        RetryProbe p = probe;
        if (p == null) return probeNote;
        synchronized (p.trail) {
            return p.note.isEmpty() ? "running" : "running, " + p.note;
        }
    }

    private final class RetryProbe implements Runnable {
        final List<RetryRow> rows;
        final RouteSearchConfig config;
        final ConstraintGoal g;
        final RouteSearch.Patches patches;
        volatile boolean stopped;
        volatile RouteSearch search;
        volatile RouteLander lander;
        volatile FastRoute foundFast;
        volatile List<InputRow> foundRows;
        volatile String note = "";
        volatile String source = "probe";
        final StringBuilder trail = new StringBuilder();

        RetryProbe(List<RetryRow> rows, RouteSearchConfig config, ConstraintGoal g, RouteSearch.Patches patches) {
            this.rows = rows;
            this.config = config;
            this.g = g;
            this.patches = patches;
        }

        void stop() {
            stopped = true;
            RouteSearch s = search;
            if (s != null) s.cancel();
            RouteLander l = lander;
            if (l != null) l.close();
        }

        @Override
        public void run() {
            SimTrace.enter("probe");
            try {
                while (!stopped && config.rests.getAsBoolean()) {
                    Thread.sleep(LANE_POLL_MILLIS);
                }
                long budget = retryNanos;
                while (!stopped && foundRows == null) {
                    for (int i = 0; i < rows.size() && !stopped && foundRows == null; i++) {
                        attempt(rows.get(i), budget);
                    }
                    if (budget >= PROBE_MAX_ROW_NANOS) break;
                    budget = budget < retryNanos ? retryNanos : Math.min(PROBE_MAX_ROW_NANOS, budget * 2);
                }
            } catch (Throwable t) {
                note = "probe stopped: " + t;
            } finally {
                SimTrace.enter(null);
            }
        }

        private void attempt(RetryRow at, long budget) {
            final int row = at.row;
            final Checkpoint cp = at.cp;
            final InputRow template = at.template;
            final FastRoute.Start start0 = at.start;
            final AABB region = g.region();
            SimTrace.enter("probe setup");
            FastRoute f = mc.runOnServerThread(() -> FastRoute.build(mc, start0, region, patches, row, MAX_TICKS));
            SimTrace.enter("probe");
            if (f == null || stopped) return;
            FastWorld[] timeline = f.timeline(patches, row, MAX_TICKS);
            FastWorld base = timeline != null ? timeline[0] : f.world;
            RouteLander l = new RouteLander(new WaveRoute(base, f.start, g, field, template).timeline(timeline), PROBE_LANDERS);
            lander = l;
            boolean extended = budget >= retryNanos;
            try {
                long rowStart = System.nanoTime();
                long rowEnd = rowStart + budget;
                for (int k = 0; k < PORTFOLIO.length && !stopped && foundRows == null; k++) {
                    long slice = rowEnd - System.nanoTime();
                    if (slice <= 0L) break;
                    RouteSearchConfig c = memberConfig(config, k);
                    RouteSearch m = new RouteSearch(f.sim, f.start, row, template, g, c, patches);
                    m.setWorkers(f.workers(probeWorkers()));
                    search = m;
                    if (stopped) m.cancel();
                    long end = System.nanoTime() + slice;
                    while (!stopped) {
                        long left = end - System.nanoTime();
                        if (left <= 0L && !extended && (!m.nearMisses().isEmpty() || l.tries() > 0)) {
                            extended = true;
                            rowEnd = rowStart + retryNanos;
                            end = rowEnd;
                            left = end - System.nanoTime();
                        }
                        if (left <= 0L) break;
                        long ran = System.nanoTime();
                        m.run(Math.min(feed.ticks() == 0 ? FIRST_SLICE_NANOS : LANDER_SLICE_NANOS, left));
                        long rest = smallCrew() ? giveWay(System.nanoTime() - ran) : 0L;
                        end += rest;
                        rowEnd += rest;
                        l.offer(m.nearMisses());
                        List<InputRow> hit = m.status() == RouteSearch.Status.FOUND ? m.rows() : l.best();
                        if (hit != null) {
                            found(row, cp, hit, m.status() == RouteSearch.Status.FOUND ? "p" + k : l.note());
                            break;
                        }
                        if (m.status() != RouteSearch.Status.RUNNING) break;
                    }
                    if (m.status() == RouteSearch.Status.RUNNING) {
                        m.cancel();
                        m.run(1_000_000L);
                    }
                }
            } finally {
                RouteSearch last = search;
                synchronized (trail) {
                    trail.append(String.format(Locale.ROOT, "%s%d %.0fs(%s, depth %d, expanded %d, misses %d, tries %d)",
                            trail.length() == 0 ? "" : " ", row + 1, (extended ? Math.max(budget, retryNanos) : budget) / 1e9,
                            last == null ? "-" : last.status().name().toLowerCase(Locale.ROOT), last == null ? 0 : last.depth(),
                            last == null ? 0L : last.expanded(), last == null ? 0 : last.nearMisses().size(), l.tries()));
                    if (foundRows == null) note = "no route: " + trail;
                }
                l.close();
                lander = null;
            }
        }

        private synchronized void found(int row, Checkpoint cp, List<InputRow> hit, String how) {
            if (foundRows != null) return;
            source = how.startsWith("front") ? "retry " + how : "probe";
            foundRows = hit;
            note = String.format(Locale.ROOT, "tick %d: %d ticks by %s after %s", row + 1, hit.size(), how, trail);
            System.nanoTime();
            RetryRow at = retryStart(row);
            if (at != null) lookAround(at.start, goal.region(), searchPatches, row, f -> foundFast = f);
        }
    }

    private int probeWorkers() {
        return Math.max(1, workerCount() / 2);
    }

    private int mainWorkers() {
        int n = probing ? Math.max(1, workerCount() - probeWorkers()) : workerCount();
        return Math.max(1, n - stagedShare - frontShare);
    }

    private void dropCarried() {
        carriedRows.set(null);
    }

    private boolean restsForChain() {
        return engineFirst && !portfolioStopped;
    }

    static void affect(FastPlayer player, InputRow row) {
        if (row != null) {
            player.speed = row.getSpeedAmplifier();
            player.jumpBoost = row.getJumpBoostAmplifier();
            player.slowness = row.getSlownessAmplifier();
        }
    }

    private void stopFront() {
        stopFront(false);
    }

    private void stopFront(boolean keepHop) {
        frontShare = 0;
        synchronized (frontSearches) {
            for (RouteSearch m : frontSearches) m.cancel();
        }
    }

    private String liveFrontNote() {
        return "not started";
    }

    private void stopStaged() {
        stagedShare = 0;
    }

    private String liveStagedNote() {
        return "off";
    }

    private void startAt(int row, Checkpoint cp, long deadline, FastRoute seen) {
        forgetExact();
        searchStart = cp;
        searchEnd = row;
        replaced = endAt - row + spanRows;
        findDeadline = deadline;
        deadlineHit = false;
        fast = seen;
        if (fastModel && seen == null) {
            final RouteSearch.Patches p = searchPatches;
            final AABB region = goal.region();
            long snapshotStart = System.nanoTime();
            String was = SimTrace.enter("snapshot");
            fast = mc.runOnServerThread(() -> FastRoute.build(mc, simulator, cp, region, p, row, MAX_TICKS));
            SimTrace.enter(was);
            stage("snapshot", snapshotStart, 0, 0);
        }
        if (fast != null && !fastPlaysLikeTheGame()) fast = null;
        beamStage = 0;
        baseExpanded = expanded;
        baseElapsed = elapsedNanos;
        launch();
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
        final Checkpoint cp;
        final FastRoute.Start start;
        final InputRow template;
        final boolean air;

        RetryRow(int row, Checkpoint cp, FastRoute.Start start, InputRow template, boolean air) {
            this.row = row;
            this.cp = cp;
            this.start = start;
            this.template = template;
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
                return new RetryRow(row, cp, start, template, inAir(RouteProbe.read(simulator)));
            }));
        }
        retryStarts = out;
    }

    private RetryRow retryStart(int row) {
        List<RetryRow> known = retryStarts;
        if (known == null) return null;
        for (RetryRow r : known) if (r.row == row) return r;
        return null;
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
            startsInAir = inAir(from);
            startAt(row, cp, row == endAt ? Long.MAX_VALUE : System.nanoTime() + retryNanos, null);
            return true;
        }
        return false;
    }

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
        if (remote != null) remote.stop();
        stopPress();
        stopSearches();
        if (!calmGoesOn) feed.stop(true);
        if (!calmGoesOn && joining != null) joining.cancel();
        if (phase == Phase.RUNNING && mode == Mode.ROUTE && search != null) search.cancel();
        RouteShortener sh = shortener;
        if (sh != null) sh.cancel();
        RouteCompressor rcx = compressor;
        if (rcx != null) rcx.cancel();
    }

    public void onWorldChange() {
        onDocumentReplaced();
        ahead.close();
        if (warmupStarted) endWarmup();
        fast = null;
        field = null;
        searchStart = null;
        joinStart = null;
        written.clear();
        searchPatches = null;
    }

    public void onDocumentReplaced() {
        wake();
        if (before != null) before.drop();
        stopPortfolio();
        if (search != null) search.cancel();
        RouteShortener sh = shortener;
        if (sh != null) sh.cancel();
        RouteCompressor rcx = compressor;
        if (rcx != null) rcx.cancel();
        search = null;
        lastSearch = null;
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
        settleRemote();
        keepRoute();
        lookBefore();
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
            else own.takeTurns(gainsGrowRare() ? TURNS : 0);
            if (mostThreads > 0 && !limits()) own.limit(mostThreads);
            if (now >= haltAt) own.halt();
            if (stoppedAt != 0L && own.halted() && now - haltAt > SLOW_STOP_NANOS) tellSlowStop(own);
            return;
        }
        own.takeTurns(0);
        holdOthers(own, NOBODY);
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

    private boolean planAlone(RunGroup own, long now) {
        double alone = begunBefore ? Math.max(PLAN_ALONE, FEW_PLAN_ALONE) : PLAN_ALONE;
        return false;
    }

    private String[] held = NOBODY;

    private void holdOthers(RunGroup own, String[] lanes) {
        if (lanes == held) return;
        for (String lane : held) own.hold(lane, false);
        for (String lane : lanes) own.hold(lane, true);
        held = lanes;
    }

    private void share(RunGroup own) {
        holdOthers(own, planAlone(own, System.nanoTime()) ? WAIT_FOR_PLAN : onlyExactIsLeft() ? WAIT_FOR_EXACT : NOBODY);
        if (feed.ticks() != markedTicks) {
            markedTicks = feed.ticks();
            if (markedTicks > 0) own.ledger().mark();
        }
        boolean none = feed.ticks() == 0;
        boolean rare = !onlyCalm && gainsGrowRare();
        long pressedFor = System.nanoTime() - Math.max(searchStartedNanos, freedAt);
        boolean fresh = none ? pressedFor < FIRST_LIMIT_NANOS : feed.ticks() < CALM_TAKES_LONG && feed.quietNanos() < GAINS_COME_NANOS;
        boolean pressed = none && pressedAt >= 0;
        limit(own, onlyCalm ? Math.min(SEARCH_LIMIT, feed.ticks() < CALM_TAKES_LONG ? CALM_LIMIT : LONG_CALM_LIMIT) : pressed ? Math.max(Math.min(2, LIMIT), LIMIT / 2) : fresh ? FIRST_LIMIT : none ? SEARCH_LIMIT
                : chainAlone() && limits() ? Math.min(LIMIT > 0 ? SEARCH_LIMIT : SMALL_LONG_LIMIT, longWorking() + calmBeside(true))
                : Math.min(SEARCH_LIMIT, (working(rare)) + calmBeside(rare)));
        Map<String, Double> shares = pressed ? SHARES_PRESSED : none ? SHARES_BEFORE : chainAlone() ? exactLeads() ? SHARES_LONG_QUIET : SHARES_LONG : rare ? planQuiet() > 0L ? SHARES_LATE : SHARES_QUIET : SHARES_AFTER;
        if (shares != shared) for (Map.Entry<String, Double> e : shares.entrySet()) own.weigh(e.getKey(), e.getValue());
        if (shares != shared && shares.containsKey("plan")) {
            own.weigh(ENGINE_TASK, shares.get("plan"));
            own.weigh(ENGINE_HELPS, shares.get("plan"));
        }
        Double plain = shares.get(SWAP_LANE);
        double swap = plain == null ? 0.0 : shares == SHARES_LATE && swapOwed() ? Math.max(plain, SWAP_OWED_WEIGHT)
                : (shares == SHARES_AFTER || shares == SHARES_QUIET) && feed.lately("swap", SWAP_LATELY) ? plain * SWAP_LEADS : plain;
        if (plain != null && (shares != shared || swap != swapWeight)) own.weigh(SWAP_LANE, swap);
        shared = shares;
        swapWeight = swap;
    }

    private volatile boolean engineFirst;

    private int calmBeside(boolean rare) {
        return !feed.calming() ? 0 : RouteSmoothing.ON ? RouteSmoothing.THREADS : rare ? CALM_LIMIT / 2 : CALM_BESIDE;
    }

    private boolean exactLeads() {
        return feed.quietNanos() >= EXACT_AFTER_NANOS || feed.lately("exact", 1);
    }

    private boolean swapOwed() {
        WaveRoute swaps = swapping;
        return LIMIT > 0 && swaps != null && !swaps.swapRests() && crew.sinceGain(SWAP_LANE) < SWAP_OWED;
    }

    private int longWorking() {
        return LONG_LIMIT;
    }

    private int working(boolean rare) {
        int turns = slower(rare);
        return turns == 1 ? SEARCH_LIMIT : Math.max(Math.min(2, LIMIT), LIMIT / turns) + (turns > 2 && swapOwed() ? 1 : 0);
    }

    private int slower(boolean rare) {
        if (rare && planQuiet() > 0L) return Math.max(1, TURNS);
        return rare || feed.ticks() < CALM_TAKES_LONG && feed.quietNanos() > HALF_AFTER_NANOS ? Math.min(2, Math.max(1, TURNS)) : 1;
    }

    private boolean gainsGrowRare() {
        int ticks = feed.ticks();
        return ticks > 0 && ticks < CALM_TAKES_LONG && (LIMIT > 0 || !smallCrew()) && feed.quietNanos() > TURNS_AFTER_NANOS;
    }

    private void tellSlowStop(RunGroup group) {
        if (slowStopTold == group) return;
        slowStopTold = group;
        if (!quiet) System.out.println("[PKC-ROUTE] threads that do not stop: " + group.busy(8));
    }

    public void shortenSpan(int first, int last) {
        trimKeepsLater = true;
        shorten(first, last);
        trimKeepsLater = false;
        freesMiddle = phase == Phase.RUNNING;
        if (freesMiddle) rememberAfter(first, last + 1, searchPatches);
    }

    private void letGo() {
        spent = false;
        worker = null;
        if (!searchKept) lastSearch = null;
        planned = null;
        wave = null;
        swapping = null;
        shortener = null;
        compressor = null;
        synchronized (laneLock) {
            rivals.clear();
        }
    }

    private void watchHeap() {
        long now = System.nanoTime();
        if (now - heapReadAt < HEAP_POLL_NANOS) return;
        heapReadAt = now;
        PlanSearch.letIdleGo();
        double share = heapShare.getAsDouble();
        WaveRoute swaps = swapping;
        if (share > HEAP_SWAP_SHARE && swaps != null) swaps.cancel();
        if (share > HEAP_SWAP_SHARE && share != shareAtStart && !beamsTooBig && chainLanes.get() > 0 && feed.ticks() == 0) {
            stopBeams();
            stopsFarPlan(now, share);
            beamsStoppedAt = now;
            shareAtStart = share;
        }
        if (beamsTooBig && now - beamsStoppedAt < HEAP_SETTLE_NANOS && share <= HEAP_STOP_SHARE) shareAtStart = share;
        if (share > HEAP_CHAIN_SHARE && share != shareAtStart && !chainTooBig && chainLanes.get() > 0) {
            chainTooBig = true;
            shareAtStart = share;
        }
        if ((beamsTooBig || chainTooBig) && share == shareAtStart) return;
        if (share > HEAP_STOP_SHARE && !userStopped) {
            stopRun(true);
            heapStopped = true;
        }
    }

    private boolean stopsFarPlan(long now, double share) {
        return false;
    }

    private void stopBeams() {
        beamsTooBig = true;
        synchronized (frontSearches) {
            for (RouteSearch m : frontSearches) m.cancel();
        }
        RouteSearch p = search;
        if (p != null) p.cancel();
    }

    String runLine() {
        String result = phase == Phase.FOUND ? "found " + foundTicks + " ticks"
                : phase == Phase.FAILED ? "failed: " + failure : String.valueOf(phase).toLowerCase(Locale.ROOT);
        return String.format(Locale.ROOT, "[PKC-ROUTE] %s from tick %d, end tick %d, %s, stops %d%s, %.1fs | stages: %s| first by: %s | final by: %s | front: %s | lander: %s | probe: %s | staged: %s | %s | %s | calm: %s | choice: %s | gains: %s | exact: %s | %s | work: %s",
                mode == Mode.SHORTEN ? "shorten" : "route", searchEnd + 1, endAt + 1, result, stops, heapStopped ? " (memory full)" : "",
                (System.nanoTime() - searchStartedNanos) / 1e9, stageTimeline(), firstSource.isEmpty() ? "-" : firstSource, liveSource.isEmpty() ? "-" : liveSource, liveFrontNote(), liveLanderNote(), liveProbeNote(), liveStagedNote(), warmupNote, p0Note, feed.note() + calmNote + aheadNote, choiceNote, feed.ledger(), exactNote(), frames.note(), crew.ledger());
    }

    private void pollRun() {
        settleAfter();
        if (phase == Phase.RUNNING && remote == null) watchHeap();
        if (phase == Phase.RUNNING && mode == Mode.SHORTEN && remote == null) {
            pollTrim();
            return;
        }
        if (remote != null) {
            pollRemote();
            return;
        }
        if (phase == Phase.RUNNING && pollField()) return;
        if (phase != Phase.RUNNING || search == null) return;
        boolean changed = tasSignature() != rowsSignature || (liveTicks == 0 && startIndex() != endAt);
        if (changed) {
            stopPortfolio();
            search.cancel();
            RouteShortener sh = shortener;
            if (sh != null) sh.cancel();
            RouteCompressor rcx = compressor;
            if (rcx != null) rcx.cancel();
            stopPress();
        }
        if (!changed && gameRefuses() && searchesInTheGame()) return;
        boolean pressing = pressing(changed);
        final RouteSearch s = search;
        if (fast == null) {
            if (!changed && s.status() == RouteSearch.Status.RUNNING && System.nanoTime() > findDeadline) {
                deadlineHit = true;
                s.cancel();
            }
            mc.runOnServerThread(() -> s.step(sliceNanos));
        } else if (worker != null && worker.isAlive()) {
            progress(s);
            if (!changed) publishRoute();
            return;
        }
        if (fast != null && !changed) publishRoute();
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
            search = null;
            compressor = null;
            shortener = null;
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
        WaveRoute w = wave;
        if (w != null) w.cancel();
        dropCarried();
        stopProbe();
        stopStaged();
        stopFront();
        WaveRoute sw = swapping;
        if (sw != null) sw.cancel();
    }

    private boolean smallCrew() {
        return workerCount() < GIVE_WAY_SMALL;
    }

    private long giveWay(long worked) {
        long since = System.nanoTime();
        long after = smallCrew() ? GIVE_WAY_SMALL_NANOS : GIVE_WAY_AFTER_NANOS;
        if (LIMIT > 0 || workerCount() >= GIVE_WAY_BELOW || since - searchStartedNanos < after) return 0L;
        long until = since + worked * GIVE_WAY;
        while (System.nanoTime() < until && false && feed.ticks() == 0 && !portfolioStopped) {
            try {
                Thread.sleep(LANE_POLL_MILLIS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return System.nanoTime() - since;
    }

    private boolean submit(List<InputRow> rows, String source) {
        if (rows == null || rows.isEmpty()) return false;
        synchronized (laneLock) {
            for (List<InputRow> r : refusedRows) if (r == rows) return false;
            offerRival(rows, source);
            if (!"splice".equals(source) && !"improve".equals(source) && (!"window".equals(source) && !"swap".equals(source)) && (plainBest == null || rows.size() < plainBest.size())) {
                plainBest = rows;
                System.nanoTime();
            }
            if (laneBest != null && rows.size() >= laneBest.size()) return false;
            laneBest = rows;
            rows.size();
            feed.found(rows, source);
            return true;
        }
    }

    private void openLanes(List<InputRow> first, String source) {
        synchronized (laneLock) {
            laneBest = first;
            first.size();
            plainBest = first;
            System.nanoTime();
            basins.clear();
            basinsSeen.clear();
            basinsSeen.add(first);
            feed.found(first, source);
        }
    }

    private static final int SWAP_SHARE = 4;

    private boolean limits() {
        return LIMIT > 0 || SMALL_LONG_LIMIT > 0 && feed.ticks() >= CALM_TAKES_LONG;
    }

    private boolean chainAlone() {
        return chainLanes.get() > 0 && feed.ticks() >= CALM_TAKES_LONG;
    }

    private long planQuiet() {
        return Long.MAX_VALUE;
    }

    static long earlyQuiet(double gainSeconds) {
        double most = EARLY_QUIET_NANOS / 1.0e9;
        double early = Math.min(most, EARLY_LEAST_SECONDS + EARLY_PER_SECOND * gainSeconds);
        return (long) (Math.max(early, Math.min(gainSeconds, EARLY_MOST_SECONDS)) * 1.0e9);
    }

    private boolean onlyExactIsLeft() {
        int ticks = feed.ticks();
        return false;
    }

    private String liveLanderNote() {
        return landerNote;
    }

    private long tasSignature() {
        return tasSignature(goalRow());
    }

    private long tasSignature(int goalAt) {
        long h = inputData.rowSignatureHash();
        BlockOverrides overrides = inputData.getBlockOverrides();
        h = h * 31 + (overrides == null ? 0 : overrides.modCount());
        Vec3dCore at = simulator.getStartPosition();
        Vec3dCore speed = simulator.getStartVelocity();
        h = h * 31 + java.util.Arrays.hashCode(new double[] {at.x, at.y, at.z, speed.x, speed.y, speed.z, simulator.getStartYaw()});
        TickConstraints tc = solverState.tickConstraintsOrNull(goalAt);
        if (tc == null) return h;
        for (Constraint c : tc.getConstraints()) {
            if (!ConstraintGoal.counts(c)) continue;
            h = h * 31 + java.util.Arrays.hashCode(new double[] {c.getField().ordinal(), c.getOp().ordinal(), c.getValue(),
                    c.getLo(), c.getHi(), c.isLoInclusive() ? 1 : 0, c.isHiInclusive() ? 1 : 0});
        }
        return h;
    }

    private int goalRow() {
        if (mode == Mode.SHORTEN) return trimFirst + (liveTicks > 0 ? liveTicks : trimFrom);
        return liveTicks > 0 ? searchEnd + liveTicks : spanFirst >= 0 ? spanFirst + spanRows : endIndex();
    }

    private RouteSearch.Patches frozenPatches() {
        return frozenPatches(live -> live);
    }

    private RouteSearch.Patches frozenPatches(UnaryOperator<List<BlockOverride>> timing) {
        BlockOverrides live = inputData.getBlockOverrides();
        final BlockOverrides overrides = new BlockOverrides();
        if (live != null) overrides.replaceAll(timing.apply(new ArrayList<BlockOverride>(live.all())));
        return new RouteSearch.Patches() {
            @Override
            public List<BlockPatch> at(int row) {
                return overrides.isEmpty() ? Collections.<BlockPatch>emptyList() : overrides.patchesAtRow(row);
            }
        };
    }

    private void launch() {
        final RouteSearchConfig config = baseConfig();
        launchWith(config);
    }

    private RouteSearchConfig baseConfig() {
        final RouteSearchConfig config = new RouteSearchConfig();
        config.maxTicks = MAX_TICKS;
        config.beamWidth = beamWidth();
        config.reference = reference;
        config.field = field;
        config.rests = this::restsForChain;
        if (fast != null) {
            config.randomContinuations = FAST_RANDOM;
            config.holdTicks = FAST_HOLDS.clone();
            config.groupMargin = FAST_GROUP_MARGIN;
            config.nearMisses = NEAR_MISSES;
            config.nearMissRadius = NEAR_MISS_RADIUS;
            if (beamStage > 0) {
                config.archive = true;
                config.archiveMaxEntries = (int) Math.min(Integer.MAX_VALUE,
                        Math.min(ARCHIVE_MOST_BYTES, Runtime.getRuntime().maxMemory() / 3) / ARCHIVE_BYTES_PER_ENTRY);
            }
        }
        if (tuning != null) tuning.accept(config);
        return config;
    }

    private void launchWith(final RouteSearchConfig config) {
        final int index = searchEnd;
        shortener = null;
        wave = null;
        calmNote = "";
        choiceNote = "";
        synchronized (laneLock) {
            rivals.clear();
        }
        final InputRow template = templateAt(index);
        feedTemplate = template;
        feedCame = turnBefore(index);
        final RouteSearch.Patches patches = searchPatches;
        final ConstraintGoal g = goal;
        if (fast != null) {
            final RouteSearch s = new RouteSearch(fast.sim, fast.start, index, template, g, config, patches);
            s.setWorkers(fast.workers(mainWorkers()));
            search = s;
            lastSearch = s;
            workerError = null;
            portfolioStopped = false;
            portfolioExpanded = 0;
            portfolioNanos = 0;
            worker = crew.thread("pkc-route-search", () -> routeWorker(s, template, g));
            worker.start();
            return;
        }
        engineFirst = false;
        final Checkpoint cp = searchStart;
        search = mc.runOnServerThread(() -> new RouteSearch(simulator, cp, index, template, g, config, patches));
        lastSearch = search;
    }

    private List<InputRow> waveRoute(InputRow template, List<InputRow> lead, long nanos) throws Exception {
        return waveRoute(template, lead, nanos, workerCount());
    }

    private List<InputRow> waveRoute(InputRow template, List<InputRow> lead, long nanos, int threads) throws Exception {
        if (nanos <= 0L) return null;
        WaveRoute w = waveOn(template);
        waveStarted = System.nanoTime();
        wave = w;
        try {
            if (portfolioStopped) return null;
            return w.guided(lead, threads, nanos);
        } finally {
            wave = null;
            lastGuideNote = w.guideNote;
            portfolioNanos += System.nanoTime() - waveStarted;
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

    private static final class Rival {
        final List<InputRow> rows;

        Rival(List<InputRow> rows, String source) {
            this.rows = rows;
        }
    }

    void offerRival(List<InputRow> rows, String source) {
        if (rows == null || rows.isEmpty()) return;
        synchronized (laneLock) {
            for (Rival r : rivals) if (r.rows == rows || r.rows.size() < rows.size()) return;
            if (rivals.size() >= RIVAL_POOL && rivals.get(0).rows.size() == rows.size()) return;
            for (java.util.Iterator<Rival> it = rivals.iterator(); it.hasNext(); ) if (it.next().rows.size() > rows.size()) it.remove();
            rivals.add(new Rival(rows, source));
        }
    }

    private List<InputRow> fewerTurns(List<InputRow> rows) {
        return null;
    }

    private void resetOffers(int ceiling) {
        forgetExact();
        forgetRemote();
        pathChoice = null;
        longerJob = null;
        feed.stop(false);
        crew.running().halt();
        crew = new RouteCrew();
        shared = null;
        markedTicks = 0;
        onlyCalm = false;
        engineFirst = false;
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
        if (fast == null) throw new java.util.concurrent.CancellationException("the run is over");
        return waveOn(feedTemplate).rank(rows);
    }

    private int bound(int fallback) {
        int o = feed.ticks();
        return o > 0 ? o : fallback;
    }

    private List<InputRow> improve(InputRow template, List<InputRow> rows, long waveNanos) {
        List<InputRow> best = rows;
        if (!portfolioStopped && waveNanos > 0L) {
            try {
                long tw = System.nanoTime();
                List<InputRow> waved = waveRoute(template, rows, waveNanos);
                stage("wave [" + lastGuideNote + "]", tw, rows.size(), size(waved));
                if (waved != null && waved.size() < best.size()) best = waved;
            } catch (Throwable ignored) {
                wave = null;
            }
        }
        if (!portfolioStopped || userStopped) feed.found(best, "wave");
        return best;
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

    List<InputRow> firstPassing(RouteFeed.Candidate c, java.util.function.Function<List<InputRow>, String> check) {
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

    private void place(List<InputRow> rows, String source) {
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

    void setBusy(java.util.function.BooleanSupplier busy) {
        this.busy = busy;
    }

    private long aheadSignature() {
        int e = endIndex();
        return 1L + (31L * tasSignature(e) + e & Long.MAX_VALUE - 1L);
    }

    private static FastPlayer planStart(FastRoute f, InputRow template) {
        FastPlayer start = ((FastSimulator.State) f.start).player.copy();
        affect(start, template);
        return start;
    }

    private void refusedUnseen(RouteFeed.Candidate c) {
        if (feed.refuse(c, null, "")) return;
        List<InputRow> first = firstRaw;
        if (first == null || first == c.plain || feed.best() != c.plain) return;
        synchronized (laneLock) {
            refusedRows.add(c.plain);
            if (laneBest == c.plain) {
                laneBest = first;
                first.size();
            }
            if (plainBest == c.plain) {
                plainBest = first;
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
                liveRows.size();
            }
            if (plainBest == c.plain) {
                plainBest = liveRows;
            }
        }
    }

    private void publishTrim() {
        RouteFeed.Candidate c = taken();
        if (c == null || (portfolioStopped && !userStopped)) return;
        int current = liveTicks > 0 ? liveTicks : trimFrom;
        if (calmsOwn && liveTicks == 0 ? !calmerOwn(c) : c.same ? c.plain.size() > current : c.plain.size() >= current) return;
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
        if (remote != null) return phase == Phase.RUNNING && userStopped && remote.state().calming;
        return phase == Phase.RUNNING && userStopped && (feed.calming() || joining != null);
    }

    public int improvingTicks() {
        return phase == Phase.RUNNING ? liveTicks : 0;
    }

    String liveSource() {
        return liveSource;
    }

    double firstInsertSeconds() {
        long f = firstInsertNanos;
        return f == 0L ? Double.NaN : (f - searchStartedNanos) / 1.0e9;
    }

    private void routeWorker(RouteSearch s, InputRow template, ConstraintGoal g) {
        final FastRoute f = fast;
        SimTrace.enter("engine");
        try {
            s.cancel();
            s.run(1_000_000L);
            FastWorld[] timeline = f.timeline(searchPatches, searchEnd, MAX_TICKS);
            FastWorld base = timeline != null ? timeline[0] : f.world;
            final WaveRoute build = new WaveRoute(base, f.start, g, field, template).timeline(timeline);
            final List<InputRow> near = planHint;
            planHint = null;
            if (near != null && build.lands(near)) huntShows(near);
            new RouteHunt(base, timeline, planStart(f, template), g, Math.max(2, workerCount()), () -> portfolioStopped,
                    work -> crew.thread("hunt", "pkc-route-hunt", work), (keys, yaws) -> huntLands(build, keys, yaws)).run();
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

    private void trimWorker(List<InputRow> human, FastRoute f, int index, RouteSearch.Patches patches, ConstraintGoal g,
                            InputRow template, final Vec3dCore from) {
        List<InputRow> best = human;
        try {
            field = mc.runOnServerThread(() -> DistanceField.build(worldGrid(), from, g.region(), FIELD_MARGIN, FIELD_BELOW,
                    new DistanceField.Costs()));
            if (!portfolioStopped && planTrim(template, human, f)) return;
            if (feed.best() != null) best = feed.best();
            if (provenEnough(best) || trimSettled(best.size())) return;
            long deadline = System.nanoTime() + TRIM_NANOS;
            long left = deadline - System.nanoTime();
            if (!portfolioStopped && left > 0) {
                List<InputRow> r = improve(template, best, Math.min(WAVE_NANOS, left));
                if (r.size() < best.size()) best = r;
            }
            left = deadline - System.nanoTime();
            if (!portfolioStopped && left > 0) {
                RouteShortener sh = shortener(template, 0).stall(TRIM_STALL_NANOS);
                shortener = sh;
                long ts = System.nanoTime();
                List<InputRow> r = sh.shorten(best, Math.min(TRIM_STAGE_NANOS, left));
                shortener = null;
                stage("shorten", ts, best.size(), size(r));
                if (r != null && r.size() < bound(best.size())) {
                    long wl = Math.min(TRIM_STAGE_NANOS, deadline - System.nanoTime());
                    best = improve(template, r, wl);
                }
            }
            left = deadline - System.nanoTime();
            if (!portfolioStopped && left > 0) {
                RouteCompressor rc = new RouteCompressor(f.workers(workerCount()), f.start, index, patches, g)
                        .template(template).stall(TRIM_STALL_NANOS);
                compressor = rc;
                long tc = System.nanoTime();
                List<InputRow> r = rc.compress(best, left);
                stage("compress", tc, best.size(), size(r));
                if (r.size() < bound(best.size())) {
                    long wl = Math.min(TRIM_STAGE_NANOS, deadline - System.nanoTime());
                    improve(template, r, wl);
                }
            }
        } catch (Throwable t) {
            if (feed.ticks() > 0) {
                calmNote += " | improvement stopped: " + t;
            } else {
                workerError = failure(t);
            }
        } finally {
            if (calmsRest && feed.ticks() == 0 && workerError == null && !portfolioStopped) {
                calmsOwn = true;
                feed.calms(human, "yours");
            }
            if (feed.ticks() > 0) feed.finish();
        }
    }

    private boolean calmerOwn(RouteFeed.Candidate c) {
        return calmsOwn && liveTicks == 0 && c.same && c.plain.size() == trimFrom && (rowsBack == null && afterJob == null || backFit != null);
    }

    private static Throwable failure(Throwable t) {
        for (Throwable at = t; at != null; at = at.getCause()) {
            if (at instanceof java.util.concurrent.CancellationException || at instanceof InterruptedException) return null;
        }
        return t;
    }

    private boolean trimSettled(int ticks) {
        return (trimChained || trimCovered && ticks < CALM_TAKES_LONG);
    }

    private boolean trimGainsAreOver() {
        return feed.ticks() > 0 && feed.ticks() < CALM_TAKES_LONG && feed.planLanded() && feed.gainSeconds() <= EARLY_MOST_SECONDS
                && feed.quietNanos() > earlyQuiet(feed.gainSeconds());
    }

    private boolean trimTimeIsUp(long until, long longUntil) {
        if (!RowsPlan.tooLong(feed.ticks())) return System.nanoTime() > until;
        return System.nanoTime() > longUntil || feed.quietNanos() > Math.max(TRIM_LONG_QUIET_NANOS, (long) (feed.gainSeconds() * 1.0e9));
    }

    private boolean provenEnough(List<InputRow> rows) {
        return shortestPossible(rows.size());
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
        c.cancelled = () -> portfolioStopped || trimTimeIsUp(until, longUntil) || provenEnough(feed.best() == null ? old : feed.best()) || trimGainsAreOver();
        c.onRoute = rows -> feed.found(rows, "plan");
        c.thread = crew::thread;
        RowsPlan plan = new RowsPlan(timeline != null ? timeline[0] : f.world, timeline, planStart(f, template), goal, waveOn(template), c);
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
            while (!plan.shortest() && !provenEnough(feed.best() == null ? old : feed.best()) && !portfolioStopped && beside.isAlive() && System.nanoTime() < until && !trimGainsAreOver()
                    && System.nanoTime() - planOver < TRIM_SWAP_NANOS) {
                beside.join(20L);
            }
        } finally {
            swaps.cancel();
            beside.join();
            swapping = null;
            SimTrace.enter(null);
        }
        trimCovered = plan.covered();
        trimChained = plan.chained() && feed.ticks() > 0;
        stage("shorten plan [" + plan.note() + "] swap [" + swaps.swapNote() + "]", began, old.size(), bound(old.size()));
        return plan.shortest();
    }

    private WaveRoute waveOn(InputRow template) {
        String was = SimTrace.enter("worlds");
        try {
            FastRoute f = fast;
            if (f == null) throw new java.util.concurrent.CancellationException("the run is over");
            FastWorld[] timeline = f.timeline(searchPatches, searchEnd, MAX_TICKS);
            FastWorld base = timeline != null ? timeline[0] : f.world;
            return new WaveRoute(base, f.start, goal, field, template).timeline(timeline).planned(planned).came(feedCame);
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

    private List<InputRow> settled(List<InputRow> rows) {
        List<List<InputRow>> choices = new ArrayList<List<InputRow>>();
        try {
            List<InputRow> tidy = waveOn(feedTemplate).tidy(rows);
            if (tidy != null && tidy.size() == rows.size()) choices.add(tidy);
        } catch (Throwable t) {
            calmNote += " | tidy threw " + t;
        }
        List<InputRow> picked = firstPassing(new RouteFeed.Candidate(choices, rows, false), this::verify);
        return picked == null ? rows : picked;
    }

    public static RouteSearchConfig memberConfig(RouteSearchConfig base, int member) {
        RouteSearchConfig c = new RouteSearchConfig();
        c.maxTicks = base.maxTicks;
        c.beamWidth = base.beamWidth;
        c.reference = base.reference;
        c.field = base.field;
        c.randomContinuations = base.randomContinuations;
        c.holdTicks = base.holdTicks.clone();
        c.groupMargin = base.groupMargin;
        c.nearMisses = base.nearMisses;
        c.nearMissRadius = base.nearMissRadius;
        c.rests = base.rests;
        c.momentumWeight = PORTFOLIO[member][0];
        c.phaseShare = PORTFOLIO[member][1];
        return c;
    }

    private RouteShortener shortener(InputRow template, final int member) {
        return shortener(template, member, workerCount());
    }

    private RouteShortener shortener(InputRow template, final int member, final int workers) {
        final FastRoute f = fast;
        final ConstraintGoal g = goal;
        final RouteSearch.Patches patches = searchPatches;
        return new RouteShortener(f.sim, f.start, searchEnd, patches, () -> {
            RouteSearchConfig c = new RouteSearchConfig();
            c.beamWidth = fastBeam;
            c.field = field;
            c.randomContinuations = FAST_RANDOM;
            c.holdTicks = FAST_HOLDS.clone();
            c.groupMargin = FAST_GROUP_MARGIN;
            if (tuning != null) tuning.accept(c);
            c.momentumWeight = PORTFOLIO[member][0];
            c.phaseShare = PORTFOLIO[member][1];
            c.spreadCell = SHORTEN_SPREAD;
            return c;
        }, (cp, row, c) -> {
            RouteSearch rs = new RouteSearch(f.sim, cp, row, template, g, c, patches);
            rs.setWorkers(f.workers(workers));
            return rs;
        }).variant(c -> {
        });
    }

    private void progress(RouteSearch s) {
        RouteShortener sh = shortener;
        long extraExpanded = (sh == null ? 0L : sh.expanded()) + portfolioExpanded;
        long extraNanos = (sh == null ? 0L : sh.elapsedNanos()) + portfolioNanos;
        expanded = baseExpanded + s.expanded() + extraExpanded;
        elapsedNanos = baseElapsed + s.elapsedNanos() + extraNanos;
        RouteSearch live = sh == null ? null : sh.current();
        depth = live != null ? live.depth() : s.depth();
        WaveRoute w = wave;
        if (w != null) {
            elapsedNanos += System.nanoTime() - waveStarted;
            depth = w.depth();
        }
        elapsedNanos = Math.max(elapsedNanos, System.nanoTime() - searchStartedNanos);
        deepest = Math.max(deepest, depth);
    }

    static String searchedNote(int shortest, int longest, int deepest) {
        String planned = longest <= 0 ? "" : shortest == longest
                ? String.format(Locale.ROOT, " Planned routes of %d ticks were tried.", longest)
                : String.format(Locale.ROOT, " Planned routes of %d to %d ticks were tried.", shortest, longest);
        String free = deepest <= 0 ? "" : String.format(Locale.ROOT, " The free search got %d ticks far.", deepest);
        return "No route found." + planned + free;
    }

    private void settle() {
        RouteSearch s = search;
        progress(s);
        RouteSearch.Status st = s.status();
        if (st == RouteSearch.Status.RUNNING) {
            if (fast == null || worker.isAlive()) return;
            s.cancel();
            s.run(1_000_000L);
            st = RouteSearch.Status.CANCELLED;
        }
        boolean refusedAll = fast != null && refusedSince != 0L && st != RouteSearch.Status.FOUND
                && (st == RouteSearch.Status.CANCELLED || beamStage + 1 >= BEAMS.length);
        if (refusedAll && tasSignature() == rowsSignature && startIndex() == endAt && searchesInTheGame()) return;
        boolean noRoute = workerError == null && (st == RouteSearch.Status.EXHAUSTED
                || (st == RouteSearch.Status.CANCELLED && deadlineHit && !userStopped));
        if (wideStart != 0L && st != RouteSearch.Status.FOUND) {
            stage("wide " + beamWidth(), wideStart, 0, 0);
            wideStart = 0L;
        }
        if (noRoute && (findDeadline != Long.MAX_VALUE || beamStage + 1 >= BEAMS.length) && retryEarlier()) return;
        if (spanCap < Integer.MAX_VALUE && feed.ticks() > 0 && st != RouteSearch.Status.FOUND && workerError == null && !userStopped
                && tasSignature() == rowsSignature) {
            search = null;
            fail(oldRowsStay());
            return;
        }
        if (st == RouteSearch.Status.EXHAUSTED && beamStage + 1 < BEAMS.length) {
            beamStage++;
            wideStart = System.nanoTime();
            baseExpanded = expanded;
            baseElapsed = elapsedNanos;
            launch();
            return;
        }
        search = null;
        if (workerError != null) {
            fail("Route search failed: " + workerError);
            return;
        }
        if (st == RouteSearch.Status.FOUND) {
            List<InputRow> rows = s.rows();
            if (fast != null) {
                if (tasSignature() != rowsSignature || startIndex() != endAt) {
                    fail("Stopped: the TAS changed");
                    return;
                }
                compressor = null;
                shortener = null;
                shortenedFrom = rows.size();
                String parted = verify(rows);
                if (parted != null) {
                    search = s;
                    if (searchesInTheGame()) return;
                    search = null;
                    fail(parted);
                    return;
                }
                insert(settled(rows));
                return;
            }
            insert(rows);
            return;
        }
        boolean ownStop = (deadlineHit || beamsTooBig && tasSignature() == rowsSignature && startIndex() == endAt) && !userStopped;
        if (st == RouteSearch.Status.CANCELLED && !ownStop) {
            fail(tasSignature() != rowsSignature || startIndex() != endAt
                    ? "Stopped: the TAS changed" : spanCap < Integer.MAX_VALUE && !userStopped ? oldRowsStay() : "Stopped");
            return;
        }
        if (retries != null) {
            fail(String.format(Locale.ROOT, "No route found from tick %d, nor from the %d rows before it", endAt + 1,
                    retryRange().size()));
            return;
        }
        if (spanCap < Integer.MAX_VALUE) {
            fail(oldRowsStay());
            return;
        }
        if (RouteChunks.gapOnTheWay(mc, startPosition(searchStart), goal.region())) {
            fail(RouteChunks.BETWEEN);
            return;
        }
        fail(startsInAir
                ? String.format(Locale.ROOT, "No route found. The search starts in the air at tick %d, check the row before it",
                        searchEnd + 1)
                : searchedNote(0, 0, deepest));
    }

    private boolean fastPlaysLikeTheGame() {
        final FastRoute f = fast;
        final Checkpoint cp = searchStart;
        final int index = searchEnd;
        final RouteSearch.Patches p = searchPatches;
        final InputRow template = templateAt(index);
        long started = System.nanoTime();
        boolean same = mc.runOnServerThread(() -> f.playsLikeTheGame(simulator, cp, template, p, index));
        if (!same) stage("the game moves differently", started, 0, 0);
        return same;
    }

    private boolean searchesInTheGame() {
        if (userStopped || liveTicks > 0 || spanCap < Integer.MAX_VALUE) return false;
        if (fast.world.rules() == MovementRules.V1_8_9 && !walksApart()) return false;
        stopPortfolio();
        search.cancel();
        crew.running().halt();
        refusedSince = 0L;
        fast = null;
        beamStage = 0;
        launch();
        return true;
    }

    private boolean walksApart() {
        if (walkedAfterRefusal) return false;
        walkedAfterRefusal = true;
        final FastRoute f = fast;
        final Checkpoint cp = searchStart;
        final int index = searchEnd;
        final RouteSearch.Patches p = searchPatches;
        final InputRow template = templateAt(index);
        long started = System.nanoTime();
        boolean apart = mc.runOnServerThread(() -> !f.walksLikeTheGame(simulator, cp, template, p, index));
        stage(apart ? "the game moves differently" : "the game walks like the model", started, 0, 0);
        return apart;
    }

    private boolean gameRefuses() {
        return fast != null && refusedSince != 0L && liveTicks == 0 && System.nanoTime() - refusedSince > REFUSED_NANOS;
    }

    private String refusal(String why) {
        if (refusalNoted) return "verify-failed";
        refusalNoted = true;
        return "verify-failed [" + why + "]";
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
        final RouteSearch.Patches p = searchPatches;
        final ConstraintGoal g = goal;
        long tv = System.nanoTime();
        String was = SimTrace.enter("verify");
        String failed = mc.runOnServerThread(() -> f.verify(simulator, cp, rows, p, index, g));
        SimTrace.enter(was);
        stage(failed == null ? "verify" : refusal(failed), tv, rows.size(), failed == null ? rows.size() : 0);
        return failed;
    }

    private void insert(List<InputRow> found) {
        int e = searchEnd;
        if (found.isEmpty()) {
            fail("Your path already stands on the goal");
            return;
        }
        if (found.size() > spanCap) {
            fail(oldRowsStay());
            return;
        }
        List<InputRow> copies = new ArrayList<InputRow>(found.size());
        for (InputRow r : found) copies.add(r.copy());
        double pitchSum = spanFirst >= 0 ? pitchMoved(e, spanCurrent, copies) : 0.0;
        putFirst(e, copies);
        insertedAt = e;
        keepAfterSpan(e, copies, pitchSum);
        phase = Phase.FOUND;
        foundTicks = copies.size();
        failure = null;
        onUserChange.accept(e);
    }

    private void putFirst(int e, List<InputRow> copies) {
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

    private void dropReplaced() {
        int rows = replaced + (joint == null ? 0 : 1);
        if (rows <= 0) return;
        List<Integer> drop = new ArrayList<Integer>(rows);
        for (int i = searchEnd + rows - 1; i >= searchEnd; i--) drop.add(i);
        inputData.removeRows(drop);
        solverState.onRowsRemoved(drop);
    }

    private Vec3dCore startPosition(Checkpoint cp) {
        return mc.runOnServerThread(() -> {
            simulator.restoreCheckpoint(cp);
            return simulator.getCurrentPosition();
        });
    }

    private boolean inAir(RouteProbe p) {
        if (p.onGround || p.medium != Medium.NONE) return false;
        Vec3dCore at = p.position;
        return !mc.isClimbable((int) Math.floor(at.x), (int) Math.floor(at.y), (int) Math.floor(at.z));
    }

    private BlockGrid worldGrid() {
        return new BlockGrid() {
            @Override
            public Kind kind(int x, int y, int z) {
                String state = mc.describeBlockState(x, y, z);
                if ("minecraft:air".equals(state)) return Kind.OPEN;
                if (mc.isClimbable(x, y, z)) return Kind.CLIMB;
                if (state == null || state.contains("lava")) return Kind.SOLID;
                List<AABB> shape = mc.getBlockCollisionBoxes(x, y, z);
                if (shape != null && !shape.isEmpty()) return BlockGrid.classify(shape, x, y, z);
                if (state.contains("water")) return Kind.WATER;
                return Kind.OPEN;
            }

            @Override
            public List<AABB> boxes(int x, int y, int z) {
                return mc.getBlockCollisionBoxes(x, y, z);
            }
        };
    }

    private double surfaceHint(AABB region, double startY) {
        if (Double.isInfinite(region.min.x) || Double.isInfinite(region.max.x)
                || Double.isInfinite(region.min.z) || Double.isInfinite(region.max.z)) return Double.NaN;
        if (region.max.x - region.min.x > HINT_SPAN || region.max.z - region.min.z > HINT_SPAN) return Double.NaN;
        double cx = (region.min.x + region.max.x) * 0.5;
        double cz = (region.min.z + region.max.z) * 0.5;
        int y0 = (int) Math.floor(startY) - HINT_DEPTH;
        int y1 = (int) Math.floor(startY) + HINT_DEPTH;
        List<AABB> boxes = mc.getCollisionBoxes((int) Math.floor(cx), y0, (int) Math.floor(cz),
                (int) Math.floor(cx), y1, (int) Math.floor(cz));
        double best = Double.NaN;
        for (AABB top : boxes) {
            if (!containsXz(top, cx, cz)) continue;
            double t = top.max.y;
            boolean open = true;
            for (AABB other : boxes) {
                if (containsXz(other, cx, cz) && other.min.y < t + BODY_HEIGHT - 1.0e-6 && other.max.y > t + 1.0e-6) {
                    open = false;
                    break;
                }
            }
            if (open && (Double.isNaN(best) || Math.abs(t - startY) < Math.abs(best - startY))) best = t;
        }
        return best;
    }

    private static boolean containsXz(AABB b, double x, double z) {
        return b.min.x <= x && x <= b.max.x && b.min.z <= z && z <= b.max.z;
    }

    private void fail(String reason) {
        failure = heapStopped && reason.equals("Stopped") ? HEAP_FULL : reason;
        refused = phase != Phase.RUNNING;
        phase = Phase.FAILED;
        resultNoted = false;
    }

    private static InputRow blankLike(InputRow template) {
        InputRow row = new InputRow();
        row.copyEffectsFrom(template);
        row.setHotbarSlot(template.getHotbarSlot());
        return row;
    }
}
