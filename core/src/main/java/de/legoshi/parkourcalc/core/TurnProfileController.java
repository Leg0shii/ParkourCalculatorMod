package de.legoshi.parkourcalc.core;

import de.legoshi.parkourcalc.core.anglesolver.AngleSolverEngine;
import de.legoshi.parkourcalc.core.anglesolver.AngleSolverState;
import de.legoshi.parkourcalc.core.anglesolver.Constraint;
import de.legoshi.parkourcalc.core.anglesolver.ConstraintText;
import de.legoshi.parkourcalc.core.anglesolver.TickConstraints;
import de.legoshi.parkourcalc.core.anglesolver.profile.AttemptSampler;
import de.legoshi.parkourcalc.core.anglesolver.profile.TurnProfile;
import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.anglesolver.solver.ExactJumpModel;
import de.legoshi.parkourcalc.core.anglesolver.solver.ForwardModel;
import de.legoshi.parkourcalc.core.anglesolver.solver.ForwardPath;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpPhysicsInputs;
import de.legoshi.parkourcalc.core.io.WriterThread;
import de.legoshi.parkourcalc.core.render.ConstraintShapes;
import de.legoshi.parkourcalc.core.sim.TickState;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;
import java.util.function.Supplier;

public final class TurnProfileController {

    public static final class Current {
        public final int startTick;
        public final int tasFirstTick;
        public final int n;
        public final double[] facing;
        public final int[] keys;
        public final boolean[] checkKeys;
        public final int[] optionalKeys;
        public final boolean[] checkYaw;
        public final boolean[] still;
        public final boolean[] jumpTicks;
        public final int[][] effects;
        public final int[] leadKeys;
        public final TurnReference.Landing landing;
        public final Boolean modelLands;
        public final AttemptSampler.Stats attempts;
        public final double pixelDeg;
        final AngleSolverEngine.PathSnapshot snapshot;

        Current(int startTick, int tasFirstTick, double[] facing, int[] keys, boolean[] checkKeys, int[] optionalKeys,
                boolean[] checkYaw, boolean[] still, boolean[] jumpTicks, int[][] effects,
                int[] leadKeys, TurnReference.Landing landing, Boolean modelLands, AttemptSampler.Stats attempts,
                double pixelDeg, AngleSolverEngine.PathSnapshot snapshot) {
            this.startTick = startTick;
            this.tasFirstTick = tasFirstTick;
            this.n = facing.length;
            this.facing = facing;
            this.keys = keys;
            this.checkKeys = checkKeys;
            this.optionalKeys = optionalKeys;
            this.checkYaw = checkYaw;
            this.still = still;
            this.jumpTicks = jumpTicks;
            this.effects = effects;
            this.leadKeys = leadKeys;
            this.landing = landing;
            this.modelLands = modelLands;
            this.attempts = attempts;
            this.pixelDeg = pixelDeg;
            this.snapshot = snapshot;
        }

        Current withAttempts(AttemptSampler.Stats stats, double pixelDeg) {
            return new Current(startTick, tasFirstTick, facing, keys, checkKeys, optionalKeys, checkYaw, still,
                    jumpTicks, effects, leadKeys, landing, modelLands, stats, pixelDeg, snapshot);
        }

        public boolean canRate() {
            return snapshot != null && modelLands != null && modelLands;
        }

        public boolean pathLands() {
            return modelLands == null || modelLands;
        }

        public int lastTick() {
            return Math.max(startTick + n - 1, landing == null ? -1 : landing.tick);
        }

        public int tasTick(int t) {
            return (tasFirstTick < 0 ? startTick : tasFirstTick) + t;
        }
    }

    private static final class Built {
        final TurnReference ref = new TurnReference();
        AngleSolverEngine.PathSnapshot snapshot;
    }

    public static final class SetupCheck {
        public static final class Item {
            public final String label;
            public final boolean ok;
            public final String detail;

            Item(String label, boolean ok, String detail) {
                this.label = label;
                this.ok = ok;
                this.detail = detail;
            }
        }

        public final List<Item> items;
        public final boolean ok;

        SetupCheck(List<Item> items) {
            this.items = java.util.Collections.unmodifiableList(items);
            boolean all = true;
            for (Item i : items) all &= i.ok;
            this.ok = all;
        }
    }

    public static final double MODEL_AGREEMENT = 1e-6;
    public static final int BACKFILL_LIMIT = 500;

    private final AngleSolverEngine engine;
    private final AngleSolverState state;
    private final InputData inputs;
    private final BooleanSupplier enabled;
    private final Supplier<Float> sensitivity;
    private final Supplier<Integer> sampleCount;
    private final Supplier<Integer> spreadAttempts;
    private final TurnProfileStore store;
    private final Supplier<String> tasName;
    private final IntFunction<TickState> tickState;
    private final Supplier<String> tasSignature;
    private java.util.function.BiConsumer<Integer, Integer> surfaceApplier = (from, to) -> { };
    private volatile SetupCheck lastCheck;
    private volatile String lastCheckSignature;
    private volatile String checkedSignature;
    private volatile String currentSignature;
    private long constraintSignature = Long.MIN_VALUE;
    private static final long ASYNC_LOAD_BYTES = 256L * 1024L;

    private static final class DeepResult {
        final int gen;
        final TurnAttempt attempt;
        final double[] offset;

        DeepResult(int gen, TurnAttempt attempt, double[] offset) {
            this.gen = gen;
            this.attempt = attempt;
            this.offset = offset;
        }
    }

    private static final class PendingLoad {
        final int gen;
        final TurnProfileStore.LoadedData data;

        PendingLoad(int gen, TurnProfileStore.LoadedData data) {
            this.gen = gen;
            this.data = data;
        }
    }

    private final TurnProfileDocument document = new TurnProfileDocument();
    private volatile ExecutorService worker;
    private volatile ExecutorService io;
    private volatile ExecutorService deep;
    private final Set<TurnAttempt> deepQueue = java.util.Collections.newSetFromMap(new ConcurrentHashMap<TurnAttempt, Boolean>());
    private final Set<TurnAttempt> deepDone = java.util.Collections.newSetFromMap(new ConcurrentHashMap<TurnAttempt, Boolean>());
    private final ConcurrentLinkedQueue<DeepResult> deepResults = new ConcurrentLinkedQueue<DeepResult>();
    private volatile boolean appendNeedsFullSave;
    private volatile boolean deepDirty;
    private final AtomicInteger generation = new AtomicInteger();
    private final AtomicInteger deepGeneration = new AtomicInteger();
    private volatile AtomicBoolean deepCancel = new AtomicBoolean(false);
    private final AtomicInteger loadGeneration = new AtomicInteger();
    private volatile boolean loading;
    private volatile PendingLoad pendingLoad;
    private volatile AtomicBoolean cancelToken = new AtomicBoolean(false);
    private final AtomicReference<Current> current = new AtomicReference<Current>();
    private final Object rateLock = new Object();
    private volatile boolean rating;
    private int ratedVersion = -1;
    private int ratedSpreadSetting = -1;
    private int ratedChunkSetting = -1;
    private volatile int ratedSpread;
    private volatile double[][] ratePool;
    private static final int RATE_TARGET_LANDINGS = 100;
    private static final long RATE_MAX_SAMPLES = 5_000_000L;
    private boolean loaded;
    private boolean adopted;
    private boolean carryAllowed;
    private boolean wasEnabled;
    private String loadedName;
    private String lastError;
    private volatile String storeError;
    private volatile int selectedNumber = -1;
    private TurnAttempt cachedSelected;

    private ExecutorService worker() {
        ExecutorService e = worker;
        if (e != null) return e;
        synchronized (this) {
            if (worker == null) worker = newDaemonExecutor("pkc-turn-profile");
            return worker;
        }
    }

    private ExecutorService io() {
        ExecutorService e = io;
        if (e != null) return e;
        synchronized (this) {
            if (io == null) io = WriterThread.create("pkc-onejump-io", "pkc-onejump-flush");
            return io;
        }
    }

    private ExecutorService deep() {
        ExecutorService e = deep;
        if (e != null) return e;
        synchronized (this) {
            if (deep == null) deep = newDaemonExecutor("pkc-onejump-deep");
            return deep;
        }
    }

    private static ExecutorService newDaemonExecutor(final String name) {
        return Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        });
    }

    public TurnProfileController(AngleSolverEngine engine, AngleSolverState state, InputData inputs,
                                 BooleanSupplier enabled, Supplier<Float> sensitivity,
                                 Supplier<Integer> sampleCount, Supplier<Integer> spreadAttempts,
                                 TurnProfileStore store, Supplier<String> tasName) {
        this(engine, state, inputs, enabled, sensitivity, sampleCount, spreadAttempts, store, tasName, t -> null,
                () -> "");
    }

    public TurnProfileController(AngleSolverEngine engine, AngleSolverState state, InputData inputs,
                                 BooleanSupplier enabled, Supplier<Float> sensitivity,
                                 Supplier<Integer> sampleCount, Supplier<Integer> spreadAttempts,
                                 TurnProfileStore store, Supplier<String> tasName, IntFunction<TickState> tickState,
                                 Supplier<String> tasSignature) {
        this.tickState = tickState;
        this.tasSignature = tasSignature;
        this.engine = engine;
        this.state = state;
        this.inputs = inputs;
        this.enabled = enabled;
        this.sensitivity = sensitivity;
        this.sampleCount = sampleCount;
        this.spreadAttempts = spreadAttempts;
        this.store = store;
        this.tasName = tasName;
    }

    public TurnProfileDocument document() {
        ensureLoaded();
        return document;
    }

    public String name() {
        return loadedName;
    }

    public String lastError() {
        return lastError;
    }

    public String storeError() {
        return storeError;
    }

    public boolean isLoading() {
        return loading;
    }

    public TurnProfileDocument.Stats stats() {
        return document.stats();
    }

    public void tick() {
        boolean on = enabled.getAsBoolean();
        if (on) currentSignature = tasSignature.get();
        if (on && (!wasEnabled || constraintSignature() != constraintSignature)) refresh();
        wasEnabled = on;
        if (!on && !loading && pendingLoad == null && !appendNeedsFullSave && !document.hasPending()
                && !document.isReferenceDirty() && !deepDirty && deepResults.isEmpty()) return;
        sync();
        if (loading) return;
        autoRate();
        requestDeepChecks();
    }

    private void sync() {
        ensureLoaded();
        if (loading) return;
        DeepResult dr;
        int curDeepGen = deepGeneration.get();
        while ((dr = deepResults.poll()) != null) {
            if (dr.gen == curDeepGen) {
                document.recordSolvedOffset(dr.attempt, dr.offset);
            }
        }
        if (appendNeedsFullSave) {
            appendNeedsFullSave = false;
            document.markDirty();
        }
        if (deepDirty && deepQueue.isEmpty()) {
            deepDirty = false;
            document.recountFailed();
            document.markDirty();
        }
        if (store == null || loadedName == null || storeError != null) return;
        final String name = loadedName;
        final int gen = loadGeneration.get();
        boolean needsFull = document.isFullSaveRequired();
        if (!needsFull && (document.hasPending() || document.hasPendingDeltas())) {
            Path target = store.fileFor(name);
            if (target == null || !Files.exists(target)) {
                needsFull = true;
            }
        }
        if (needsFull) {
            final TurnReference ref = document.reference().copy();
            final List<TurnAttempt> all = new ArrayList<TurnAttempt>(document.attempts());
            document.markClean();
            io().submit(() -> {
                if (!store.save(name, ref, all)) storeError = writeError();
            });
        } else if (document.hasPending() || document.hasPendingDeltas()) {
            final List<TurnAttempt> added = document.drainPending();
            final List<TurnProfileStore.Delta> deltas = document.drainPendingDeltas();
            io().submit(() -> {
                if (!added.isEmpty() && !store.append(name, added)) {
                    if (gen == loadGeneration.get()) appendNeedsFullSave = true;
                    return;
                }
                if (!deltas.isEmpty() && !store.appendDeltas(name, deltas)) {
                    if (gen == loadGeneration.get()) appendNeedsFullSave = true;
                }
            });
        }
    }

    private String writeError() {
        String e = store.lastError();
        return e == null ? "write failed" : e;
    }

    public void onTasSaved(String name) {
        carryAllowed = name != null && !name.isEmpty() && !Objects.equals(name, loadedName);
    }

    public void onTasReplaced() {
        carryAllowed = false;
        adopted = false;
        loaded = false;
        loading = false;
        pendingLoad = null;
        appendNeedsFullSave = false;
        loadGeneration.incrementAndGet();
        selectedNumber = -1;
        cachedSelected = null;
        clearCheck();
    }

    private void clearCheck() {
        lastCheck = null;
        lastCheckSignature = null;
        checkedSignature = null;
    }

    public boolean lastCheckCurrent() {
        String at = lastCheckSignature;
        return lastCheck != null && at != null && at.equals(currentSignature);
    }

    public void onTasDeleted(String name) {
        if (store != null) store.moveToTrash(name);
        if (Objects.equals(name, loadedName)) onTasReplaced();
    }

    private void ensureLoaded() {
        PendingLoad pl = pendingLoad;
        if (pl != null) {
            pendingLoad = null;
            if (pl.gen == loadGeneration.get()) {
                loading = false;
                adopted = false;
                if (!pl.data.exists || pl.data.error != null) {
                    document.reset();
                    if (pl.data.error != null) storeError = pl.data.error;
                } else {
                    document.load(pl.data.reference, pl.data.attempts);
                    if (pl.data.skippedLines > 0) document.markDirty();
                }
                cachedSelected = null;
                refresh();
            }
        }
        String name = tasName.get();
        if (name != null && name.isEmpty()) name = null;
        if (loaded && Objects.equals(name, loadedName)) return;
        boolean carry = carryAllowed && loaded && name != null && store != null && !Objects.equals(name, loadedName);
        boolean wasLoading = loading;
        String prevName = loadedName;
        carryAllowed = false;
        loaded = true;
        adopted = false;
        loadedName = name;
        storeError = null;
        appendNeedsFullSave = false;
        clearCheck();
        deepDirty = false;
        deepResults.clear();
        selectedNumber = -1;
        cachedSelected = null;
        loading = false;
        pendingLoad = null;
        int gen = loadGeneration.incrementAndGet();
        invalidateDeepChecks();
        if (carry) {
            if (wasLoading && prevName != null) {
                TurnProfileStore.LoadedData prevData = store.loadData(prevName);
                if (prevData.exists && prevData.error == null) {
                    document.load(prevData.reference, prevData.attempts);
                }
            }
            document.touch();
        } else if (store != null && name != null) {
            store.migrateLegacyFolder();
            Path p = store.fileFor(name);
            long size = 0L;
            try {
                if (p != null && Files.exists(p)) size = Files.size(p);
            } catch (Exception ignored) {
                size = 0L;
            }
            if (size > ASYNC_LOAD_BYTES) {
                document.reset();
                loading = true;
                final String targetName = name;
                io().submit(() -> {
                    TurnProfileStore.LoadedData data = store.loadData(targetName);
                    if (gen == loadGeneration.get()) {
                        pendingLoad = new PendingLoad(gen, data);
                    }
                });
            } else {
                boolean ok = store.load(name, document);
                if (!ok && store.lastError() != null) storeError = store.lastError();
                else if (ok && store.skippedLines() > 0) document.markDirty();
            }
        } else {
            document.reset();
        }
        refresh();
    }

    private long constraintSignature() {
        long h = 17;
        for (int tick : sortedConstraintTicks()) {
            TickConstraints tc = state.tickConstraintsOrNull(tick);
            if (tc == null) continue;
            h = h * 31 + tick;
            for (Constraint c : tc.getConstraints()) {
                h = h * 31 + c.getField().ordinal();
                h = h * 31 + c.getOp().ordinal();
                h = h * 31 + (c.isEnabled() ? 1 : 0);
                h = h * 31 + (c.getRefTick() == null ? -1 : c.getRefTick().intValue());
                h = h * 31 + (c.isLoInclusive() ? 1 : 0);
                h = h * 31 + (c.isHiInclusive() ? 1 : 0);
                h = h * 31 + (c.isVsOther() ? 1 : 0);
                h = h * 31 + Double.doubleToLongBits(c.isRange() ? c.getLo() : c.getValue());
                h = h * 31 + Double.doubleToLongBits(c.isRange() ? c.getHi() : 0.0);
            }
        }
        return h;
    }

    public boolean isChecked() {
        String checked = checkedSignature;
        return checked != null && checked.equals(currentSignature);
    }

    public SetupCheck lastCheck() {
        return lastCheck;
    }

    public void setSurfaceApplier(java.util.function.BiConsumer<Integer, Integer> applier) {
        surfaceApplier = applier != null ? applier : (from, to) -> { };
    }

    public SetupCheck check() {
        refresh();
        int[] span = flaggedSpan();
        int first = span[0];
        int last = span[1];
        boolean flagged = first >= 0;
        TurnReference ref = document.reference();
        TurnReference.Landing stored = flagged ? ref.landing() : null;
        if (stored != null) {
            surfaceApplier.accept(first, ref.tasFirstTick() + stored.tick);
            refresh();
        }
        currentSignature = tasSignature.get();
        List<SetupCheck.Item> items = new ArrayList<SetupCheck.Item>();
        items.add(new SetupCheck.Item("Keys and Turn ticks are flagged", flagged,
                flagged ? "ticks " + (first + 1) + " to " + (last + 1) : "flag them in the Keys and Turn columns of the input table"));
        Current cur = current.get();
        boolean built = flagged && cur != null && cur.n >= last - first + 1 && cur.tasFirstTick == first;
        items.add(new SetupCheck.Item("The TAS path covers the flagged ticks", built,
                built ? cur.n + " ticks" : lastError != null ? lastError : "the rows from the first to the last flagged tick could not be read as a path"));
        TurnReference.Landing landing = built ? ref.landing() : null;
        int landingTick = landing == null ? -1 : ref.tasFirstTick() + landing.tick;
        int lb = landRow();
        items.add(new SetupCheck.Item("A landing constraint is set", landing != null,
                landing != null ? landing.label(ref.tasFirstTick()) + (lb >= 0 ? " (LB)" : "")
                        : lb >= 0 ? "tick " + (lb + 1) + " is marked LB but has no X or Z constraint, look at the landing block and press B"
                        : "mark LB on the landing tick, look at the landing block and press B"));
        TickState landState = landingTick >= 0 ? tickState.apply(landingTick) : null;
        items.add(new SetupCheck.Item("The rows reach the landing tick", landState != null,
                landState != null ? "tick " + (landingTick + 1) : landingTick < 0 ? "no landing tick"
                        : "add rows up to tick " + (landingTick + 1)));
        String violated = built && landingTick >= 0 ? simulationViolation(first, landingTick) : "no path";
        items.add(new SetupCheck.Item("The simulation meets every constraint", violated == null,
                violated == null ? "every constraint from tick " + (first + 2) + " to tick " + (landingTick + 1) : violated));
        boolean modelLands = built && cur.modelLands != null && cur.modelLands;
        items.add(new SetupCheck.Item("The solver lands the TAS too", modelLands,
                modelLands ? "the solver replays the rows with its own physics and meets the landing constraint"
                        : !built || cur.modelLands == null ? "the solver could not replay the rows"
                        : "the solver replays the rows with its own physics and misses the landing constraint, check the path and solve again"));
        String disagree = built && cur.snapshot != null ? modelDisagreement(cur) : "the solver could not replay the rows";
        items.add(new SetupCheck.Item("The solver's replay matches the simulation", disagree == null,
                disagree == null ? "same position on every flagged tick" : disagree));
        SetupCheck result = new SetupCheck(items);
        lastCheck = result;
        lastCheckSignature = currentSignature;
        checkedSignature = result.ok ? currentSignature : null;
        if (result.ok) {
            final List<TurnAttempt> attempts = new ArrayList<TurnAttempt>(document.attempts());
            worker().submit(() -> backfillForecasts(attempts));
        }
        return result;
    }

    public int backfillForecasts() {
        return backfillForecasts(new ArrayList<TurnAttempt>(document.attempts()));
    }

    private int backfillForecasts(List<TurnAttempt> all) {
        Current cur = current.get();
        if (cur == null || cur.snapshot == null || cur.landing == null) return 0;
        LandingForecast forecast = LandingForecast.of(engine.forwardModel(), cur);
        if (forecast == null) return 0;
        int done = 0;
        for (int i = all.size() - 1; i >= 0 && done < BACKFILL_LIMIT; i--) {
            TurnAttempt a = all.get(i);
            if (a.isMacro() || a.hasForecast() || !a.hasState() || !a.alignedTo(cur) || a.firstTick != cur.startTick) continue;
            TurnAttempt.Forecast f = a.forecast;
            int n = Math.min(cur.n, Math.min(a.recorded, f.x.length));
            double[] held = nans(cur.n);
            double[] best = nans(cur.n);
            double[] offset = nans(cur.n);
            int failed = -1;
            for (int t = 0; t < n; t++) {
                if (!forecast.covers(t) || Double.isNaN(f.x[t]) || Double.isNaN(f.vx[t]) || t >= a.yaws.length
                        || Double.isNaN(a.yaws[t])) continue;
                LandingForecast.Result r = forecast.at(t, f.x[t], f.z[t], f.vx[t], f.vz[t], (float) a.yaws[t], f.ground[t]);
                if (r == null || r.offStructure) continue;
                held[t] = r.held;
                best[t] = r.best;
                offset[t] = r.bestOffsetDeg;
                if (!r.landable() && failed < 0) failed = cur.startTick + t;
            }
            a.forecast = new TurnAttempt.Forecast(held, best, offset, failed, f.x, f.z, f.vx, f.vz, f.ground);
            done++;
        }
        if (done > 0) deepDirty = true;
        return done;
    }

    private static double[] nans(int n) {
        double[] v = new double[n];
        java.util.Arrays.fill(v, Double.NaN);
        return v;
    }

    private String simulationViolation(int from, int to) {
        for (int tick : sortedConstraintTicks()) {
            if (tick <= from || tick > to) continue;
            TickConstraints tc = state.tickConstraintsOrNull(tick);
            if (tc == null) continue;
            TickState st = tickState.apply(tick);
            if (st == null) return "no simulated state at tick " + (tick + 1);
            for (Constraint c : tc.getConstraints()) {
                if (!c.isEnabled()) continue;
                if (c.getField() != Constraint.Field.X && c.getField() != Constraint.Field.Z) continue;
                Constraint r = c;
                if (c.isRelative()) {
                    TickState refState = tickState.apply(c.getRefTick());
                    if (refState == null) return "tick " + (tick + 1) + ": relative constraint without a simulated reference tick";
                    r = c.resolvedAgainst(c.getField() == Constraint.Field.X ? refState.position.x : refState.position.z);
                }
                if (!ConstraintShapes.satisfied(r, st.position)) {
                    double v = c.getField() == Constraint.Field.X ? st.position.x : st.position.z;
                    return "tick " + (tick + 1) + ": " + c.getField().label + " is " + ConstraintText.fixedStat(v)
                            + ", wanted " + bounds(r);
                }
            }
        }
        return null;
    }

    private static String bounds(Constraint c) {
        if (c.isRange()) return ConstraintText.fixedStat(c.getLo()) + " to " + ConstraintText.fixedStat(c.getHi());
        return c.getOp().name() + " " + ConstraintText.fixedStat(c.getValue());
    }

    private String modelDisagreement(Current cur) {
        JumpPhysicsInputs sc = cur.snapshot.spec.asScenario();
        ForwardPath p = engine.forwardModel().forward(sc, sc.toGameFacings(cur.facing.clone()));
        double worst = 0.0;
        int worstTick = -1;
        for (int k = 0; k < p.posX.length; k++) {
            int tick = cur.tasFirstTick + k;
            TickState st = tickState.apply(tick);
            if (st == null) return "no simulated state at tick " + (tick + 1);
            double d = Math.max(Math.abs(p.posX[k] - st.position.x), Math.abs(p.posZ[k] - st.position.z));
            if (d > worst) {
                worst = d;
                worstTick = tick;
            }
        }
        if (worst <= MODEL_AGREEMENT) return null;
        return "they differ by " + ConstraintText.fixedStat(worst) + " at tick " + (worstTick + 1)
                + ", check the path";
    }

    public void refresh() {
        if (!enabled.getAsBoolean()) return;
        constraintSignature = constraintSignature();
        ensureLoaded();
        cancelToken.set(true);
        cancelToken = new AtomicBoolean(false);
        generation.incrementAndGet();
        rating = false;
        ratedVersion = -1;
        if (loading) {
            current.set(null);
            return;
        }
        TurnReference ref = document.reference();
        if (!adopted) {
            adopted = true;
            if (!ref.isEmpty() && ref.tasFirstTick() >= 0 && !anyFlagged()) adoptFlags(ref);
        }
        Built built = buildReference();
        if (built.ref.isEmpty() && !ref.isEmpty()) {
            if (lastError == null) {
                lastError = ref.tasFirstTick() < 0
                        ? "the onejump file predates tick alignment, flag the Keys and Turn ticks again"
                        : "no Keys or Turn ticks flagged, the stored onejump is kept";
            }
            current.set(null);
            return;
        }
        if (!ref.sameAs(built.ref)) {
            boolean spanMoved = !ref.isEmpty() && (ref.tasFirstTick() != built.ref.tasFirstTick()
                    || !TurnReference.sameLanding(ref.landing(), built.ref.landing()));
            ref.copyFrom(built.ref);
            if (spanMoved) {
                for (TurnAttempt a : document.attempts()) a.solvedOffset = null;
                invalidateDeepChecks();
            }
            document.touch();
        }
        if (ref.isEmpty()) {
            current.set(null);
            return;
        }
        int n = ref.size();
        double[] facing = Angles.wrapAll(ref.facings());
        int[] keys = new int[n];
        boolean[] checkKeys = new boolean[n];
        int[] optional = new int[n];
        boolean[] checkYaw = new boolean[n];
        boolean[] still = new boolean[n];
        boolean[] jumps = new boolean[n];
        int[][] effects = new int[n][];
        AngleSolverEngine.PathSnapshot snap = built.snapshot;
        JumpPhysicsInputs sc = snap == null ? null : snap.spec.asScenario();
        for (int k = 0; k < n; k++) {
            InputRow r = ref.row(k);
            keys[k] = TurnReference.mask(r);
            checkKeys[k] = ref.checkKeys(r);
            optional[k] = ref.optionalKeys(r);
            checkYaw[k] = ref.checkYaw(r);
            still[k] = ref.still(r);
            jumps[k] = (keys[k] & TurnReference.KEY_JUMP) != 0 && (sc == null || !Double.isNaN(sc.slipAt(k)));
            effects[k] = built.ref.row(k).getEffectLevels();
        }
        Boolean modelLands = snap == null ? null : TurnProfile.lands(engine.forwardModel(), snap.spec, facing);
        current.set(new Current(0, ref.tasFirstTick(), facing, keys, checkKeys, optional, checkYaw, still, jumps,
                effects, leadKeys(ref.tasFirstTick()), ref.landing(), modelLands, null,
                TurnProfile.pixelDeg(sensitivity.get()), snap));
    }

    private int[] leadKeys(int first) {
        List<InputRow> rows = inputs.getRows();
        int firstKeyed = -1;
        for (int t = 0; t < first && t < rows.size(); t++) {
            if ((TurnReference.mask(rows.get(t)) & ~TurnReference.KEY_SPRINT) != 0) {
                firstKeyed = t;
                break;
            }
        }
        int[] lead = new int[firstKeyed < 0 ? 0 : first - firstKeyed];
        for (int i = 0; i < lead.length; i++) lead[i] = TurnReference.mask(rows.get(firstKeyed + i));
        return lead;
    }

    private void invalidateDeepChecks() {
        deepGeneration.incrementAndGet();
        deepCancel.set(true);
        deepCancel = new AtomicBoolean(false);
        deepDone.clear();
    }

    private boolean anyFlagged() {
        for (InputRow r : inputs.getRows()) if (r.isOnejumpFlagged()) return true;
        return false;
    }

    private void adoptFlags(TurnReference ref) {
        List<InputRow> rows = inputs.getRows();
        for (int k = 0; k < ref.size(); k++) {
            int t = ref.tasFirstTick() + k;
            if (t >= rows.size()) break;
            InputRow src = ref.row(k);
            InputRow row = rows.get(t);
            row.setOnejumpKeys(src.isOnejumpKeys());
            row.setOnejumpFace(src.getOnejumpFace());
            TurnReference.applyOptional(row, TurnReference.optionalMask(src));
        }
    }

    private Built buildReference() {
        Built built = new Built();
        TurnReference ref = built.ref;
        List<InputRow> rows = inputs.getRows();
        int[] span = flaggedSpan();
        int first = span[0];
        int last = span[1];
        if (first < 0) {
            lastError = null;
            return built;
        }
        int lb = landRow();
        TurnReference.Landing landing = landingFor(first);
        int landingTick = lb >= 0 ? lb : landing == null ? -1 : landing.tick;
        int end = Math.max(last + 1, landingTick);
        if (end > rows.size()) {
            lastError = "add rows up to tick " + end;
            return built;
        }
        AngleSolverEngine.PathSnapshot snap = engine.snapshotPath(first, end);
        if (snap == null || snap.yaws.length != end - first) {
            lastError = "no path for ticks " + (first + 1) + " to " + end + " in the TAS";
            return built;
        }
        built.snapshot = snap;
        int n = end - first;
        List<InputRow> next = new ArrayList<InputRow>();
        double[] facings = new double[n];
        for (int k = 0; k < n; k++) {
            InputRow r = rows.get(first + k).copy();
            r.setYawLocked(false);
            next.add(r);
            facings[k] = Angles.wrap(snap.yaws[k]);
        }
        ref.replace(next, facings);
        ref.setTasFirstTick(first);
        if (landing != null) {
            ref.setLanding(new TurnReference.Landing(landing.tick - first, landing.xLo, landing.xHi, landing.zLo, landing.zHi));
        }
        lastError = null;
        return built;
    }

    public int landRow() {
        List<InputRow> rows = inputs.getRows();
        for (int t = 0; t < rows.size(); t++) if (rows.get(t).isOnejumpLand()) return t;
        return -1;
    }

    public TurnReference.Landing tasLanding() {
        return landingFor(Math.max(0, flaggedSpan()[0]));
    }

    private int[] flaggedSpan() {
        List<InputRow> rows = inputs.getRows();
        int first = -1;
        int last = -1;
        for (int t = 0; t < rows.size(); t++) {
            if (!rows.get(t).isOnejumpFlagged()) continue;
            if (first < 0) first = t;
            last = t;
        }
        return new int[] {first, last};
    }

    private List<Integer> sortedConstraintTicks() {
        List<Integer> ticks = new ArrayList<Integer>(state.populatedTicks());
        java.util.Collections.sort(ticks);
        return ticks;
    }

    private TurnReference.Landing landingFor(int first) {
        int lb = landRow();
        if (lb >= 0) {
            List<TurnReference.Landing> at = solverLandings(lb, lb);
            return at.isEmpty() ? null : at.get(0);
        }
        List<TurnReference.Landing> all = solverLandings(first, inputs.getRows().size());
        return all.isEmpty() ? null : all.get(all.size() - 1);
    }

    private List<TurnReference.Landing> solverLandings(int from, int to) {
        List<TurnReference.Landing> out = new ArrayList<TurnReference.Landing>();
        for (int tick : sortedConstraintTicks()) {
            if (tick < from || tick > to) continue;
            TickConstraints tc = state.tickConstraintsOrNull(tick);
            if (tc == null) continue;
            double xLo = Double.NaN, xHi = Double.NaN, zLo = Double.NaN, zHi = Double.NaN;
            for (Constraint c : tc.getConstraints()) {
                if (!c.isEnabled() || c.isRelative()) continue;
                boolean x = c.getField() == Constraint.Field.X;
                if (!x && c.getField() != Constraint.Field.Z) continue;
                double lo = Double.NaN, hi = Double.NaN;
                switch (c.getOp()) {
                    case GE: case GT: lo = c.getValue(); break;
                    case LE: case LT: hi = c.getValue(); break;
                    case IN: lo = c.getLo(); hi = c.getHi(); break;
                    default: continue;
                }
                if (x) {
                    if (!Double.isNaN(lo)) xLo = Double.isNaN(xLo) ? lo : Math.max(xLo, lo);
                    if (!Double.isNaN(hi)) xHi = Double.isNaN(xHi) ? hi : Math.min(xHi, hi);
                } else {
                    if (!Double.isNaN(lo)) zLo = Double.isNaN(zLo) ? lo : Math.max(zLo, lo);
                    if (!Double.isNaN(hi)) zHi = Double.isNaN(zHi) ? hi : Math.min(zHi, hi);
                }
            }
            TurnReference.Landing l = new TurnReference.Landing(tick, xLo, xHi, zLo, zHi);
            if (!l.isEmpty()) out.add(l);
        }
        return out;
    }

    public void clearAttempts() {
        document.clearAttempts();
        selectedNumber = -1;
        cachedSelected = null;
        invalidateDeepChecks();
    }

    public void rate() {
        Current cur = current.get();
        if (cur == null || !cur.canRate()) return;
        int spreadLimit = spreadLimit();
        int chunk = chunkSize();
        ratePool = spread(cur, spreadLimit);
        ratedVersion = document.version();
        ratedSpreadSetting = spreadLimit;
        ratedChunkSetting = chunk;
        synchronized (rateLock) {
            if (rating) return;
            rating = true;
        }
        double pixelDeg = TurnProfile.pixelDeg(sensitivity.get());
        ForwardModel model = engine.forwardModel();
        AtomicBoolean cancel = cancelToken;
        int gen = generation.get();
        worker().submit(() -> {
            AttemptSampler.Stats total = null;
            long seed = AttemptSampler.SEED;
            Current published = cur;
            while (!cancel.get() && gen == generation.get()) {
                AttemptSampler.Stats part = AttemptSampler.sample(model, cur.snapshot.spec, cur.facing, ratePool, chunk, seed, cancel);
                if (cancel.get() || gen != generation.get()) return;
                seed += part.attempts;
                total = AttemptSampler.merge(total, part);
                Current next = cur.withAttempts(total, pixelDeg);
                if (!current.compareAndSet(published, next)) return;
                published = next;
                boolean enough = total.landings >= RATE_TARGET_LANDINGS || total.attempts >= RATE_MAX_SAMPLES;
                if (!enough) continue;
                synchronized (rateLock) {
                    rating = false;
                    return;
                }
            }
            synchronized (rateLock) {
                if (gen == generation.get()) rating = false;
            }
        });
    }

    private int spreadLimit() {
        return Math.max(1, spreadAttempts.get());
    }

    private int chunkSize() {
        return Math.max(1000, sampleCount.get());
    }

    public void autoRate() {
        Current cur = current.get();
        if (rating || cur == null || !cur.canRate() || !isChecked()) return;
        if (ratedVersion == document.version() && ratedSpreadSetting == spreadLimit() && ratedChunkSetting == chunkSize()) return;
        rate();
    }

    private double[][] spread(Current cur, int limit) {
        List<TurnAttempt> all = document.attempts();
        int n = cur.n;
        int initCap = Math.min(limit, 64);
        double[][] buf = new double[n][];
        int[] counts = new int[n];
        for (int t = 0; t < n; t++) buf[t] = new double[initCap];
        int used = 0;
        for (int i = all.size() - 1; i >= 0 && used < limit; i--) {
            TurnAttempt a = all.get(i);
            if (a.isMacro() || a.recorded <= 0 || a.yaws == null || !a.alignedTo(cur)) continue;
            used++;
            for (int t = 0; t < n; t++) {
                double err = a.errorAt(cur, cur.startTick + t);
                if (!Double.isNaN(err)) {
                    int c = counts[t];
                    double[] arr = buf[t];
                    if (c == arr.length) {
                        arr = Arrays.copyOf(arr, Math.max(8, arr.length << 1));
                        buf[t] = arr;
                    }
                    arr[c] = err;
                    counts[t] = c + 1;
                }
            }
        }
        ratedSpread = used;
        double[][] errors = new double[n][];
        for (int t = 0; t < n; t++) {
            errors[t] = Arrays.copyOf(buf[t], counts[t]);
        }
        return errors;
    }

    public int ratedSpread() {
        return ratedSpread;
    }

    public void requestDeepChecks() {
        Current cur = current.get();
        ExactJumpModel exact = engine.exactModel();
        if (cur == null || cur.snapshot == null || exact == null || !isChecked()) return;
        List<TurnAttempt> candidates = new ArrayList<TurnAttempt>(document.top());
        candidates.addAll(document.favourites());
        int gen = deepGeneration.get();
        AtomicBoolean cancel = deepCancel;
        for (TurnAttempt a : candidates) {
            if (a.solved() || !a.hasState() || !a.alignedTo(cur) || deepDone.contains(a) || !deepQueue.add(a)) continue;
            deep().submit(() -> {
                try {
                    if (gen != deepGeneration.get()) return;
                    double[] result = DeepCheck.solve(exact, cur, a, DeepCheck.BUDGET_NANOS, cancel);
                    if (gen != deepGeneration.get()) return;
                    if (result != null) {
                        deepResults.add(new DeepResult(gen, a, result));
                    } else {
                        deepDone.add(a);
                    }
                } catch (RuntimeException e) {
                    deepDone.add(a);
                } finally {
                    deepQueue.remove(a);
                }
            });
        }
    }

    public boolean isDeepChecking(TurnAttempt a) {
        return deepQueue.contains(a);
    }

    public boolean isRating() {
        return rating;
    }

    public void select(int number) {
        selectedNumber = number;
        if (number <= 0) cachedSelected = null;
        else if (cachedSelected != null && cachedSelected.number != number) cachedSelected = null;
    }

    public int selectedNumber() {
        return selectedNumber;
    }

    public TurnAttempt selectedAttempt() {
        int number = selectedNumber;
        if (number <= 0) return null;
        TurnAttempt cached = cachedSelected;
        if (cached != null && cached.number == number) return cached;
        List<TurnAttempt> all = document.attempts();
        int n = all.size();
        if (number <= n) {
            TurnAttempt direct = all.get(number - 1);
            if (direct.number == number) {
                cachedSelected = direct;
                return direct;
            }
        }
        int lo = 0;
        int hi = n - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            TurnAttempt m = all.get(mid);
            if (m.number == number) {
                cachedSelected = m;
                return m;
            }
            if (m.number < number) lo = mid + 1;
            else hi = mid - 1;
        }
        for (int i = 0; i < n; i++) {
            TurnAttempt a = all.get(i);
            if (a.number == number) {
                cachedSelected = a;
                return a;
            }
        }
        return null;
    }

    public ForwardModel forwardModel() {
        return engine.forwardModel();
    }

    public Current current() {
        return current.get();
    }
}
