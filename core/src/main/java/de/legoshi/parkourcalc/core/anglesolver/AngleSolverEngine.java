package de.legoshi.parkourcalc.core.anglesolver;

import de.legoshi.parkourcalc.core.sim.ServerTickSample;
import de.legoshi.parkourcalc.core.sim.TickState;
import de.legoshi.parkourcalc.core.sim.Vec3dCore;
import de.legoshi.parkourcalc.core.ui.BoxController;
import de.legoshi.parkourcalc.core.ui.InputData;
import de.legoshi.parkourcalc.core.ui.InputRow;
import de.legoshi.parkourcalc.core.ui.MovementEffect;
import de.legoshi.parkourcalc.core.anglesolver.graph.Candidate;
import de.legoshi.parkourcalc.core.anglesolver.graph.GraphContext;
import de.legoshi.parkourcalc.core.anglesolver.graph.BuiltinGraphs;
import de.legoshi.parkourcalc.core.anglesolver.graph.GraphFactory;
import de.legoshi.parkourcalc.core.anglesolver.graph.GraphRunState;
import de.legoshi.parkourcalc.core.anglesolver.graph.GraphRunner;
import de.legoshi.parkourcalc.core.anglesolver.graph.Scoring;
import de.legoshi.parkourcalc.core.anglesolver.graph.SolveRunLog;
import de.legoshi.parkourcalc.core.anglesolver.graph.InputOutcome;
import de.legoshi.parkourcalc.core.anglesolver.graph.SmoothOutcome;
import de.legoshi.parkourcalc.core.anglesolver.graph.SolveRunRecord;
import de.legoshi.parkourcalc.core.anglesolver.graph.SolverGraph;
import de.legoshi.parkourcalc.core.anglesolver.solver.Angles;
import de.legoshi.parkourcalc.core.anglesolver.solver.ExactJumpModel;
import de.legoshi.parkourcalc.core.anglesolver.solver.FacingPrefold;
import de.legoshi.parkourcalc.core.anglesolver.solver.FacingLattice;
import de.legoshi.parkourcalc.core.anglesolver.solver.LongRunSolver;
import de.legoshi.parkourcalc.core.anglesolver.solver.GoalWall;
import de.legoshi.parkourcalc.core.anglesolver.solver.ForwardModel;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpConstraint;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpConstraintCompiler;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpLinearModel;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpSpec;
import de.legoshi.parkourcalc.core.anglesolver.solver.Objective;
import de.legoshi.parkourcalc.core.anglesolver.solver.ForwardPath;
import de.legoshi.parkourcalc.core.anglesolver.solver.JumpPhysicsInputs;
import de.legoshi.parkourcalc.core.anglesolver.solver.SolveClock;
import de.legoshi.parkourcalc.core.anglesolver.solver.SolveProgress;
import de.legoshi.parkourcalc.core.anglesolver.solver.SolverTrace;
import de.legoshi.parkourcalc.core.anglesolver.solver.StartBox;
import de.legoshi.parkourcalc.core.anglesolver.solver.InputSmooth;
import de.legoshi.parkourcalc.core.anglesolver.solver.StrafeSideRealization;
import de.legoshi.parkourcalc.core.anglesolver.solver.TickInputs;
import de.legoshi.parkourcalc.core.anglesolver.solver.SurfaceKind;
import de.legoshi.parkourcalc.core.concurrent.SolverThreads;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntUnaryOperator;

/** Bridges the Angle Solver UI to the byte-exact jump model and back into the live TAS.
 *
 * <p>Threading: {@link #solve()} snapshots the whole problem on the caller (main) thread into an
 * immutable {@link Job}, then runs the solve on a daemon thread so the game never stalls.
 * The worker touches only the snapshot, never live state. {@link #poll()} (called each frame on the
 * main thread) publishes a finished result into {@link AngleSolverState}. {@link #apply()} folds the
 * solved facings back into the rows and retriggers the sim.
 *
 * <p>The model (ExactJumpModel) reproduces MC movement to the bit, so the reported path equals what
 * the sim runs after Apply; the live SimulatorEntity remains the source of truth once applied. */
public final class AngleSolverEngine {

    // Byte-exact model: "X <= wall" holds to the bit, so no cushion is needed. Require strictly-feasible
    // solutions (0 = never accept a clip) and let the player hug each wall as close as the facing lattice
    // allows on the safe side. The achievable hug is bounded by the ~1e-6-spaced sine buckets, not by this.
    private static final double FEAS_TOL = 0.0;
    /** EQ corridor half-width and met-reporting slack (docs/research/angle-solver.md 3.1). */
    private static final double MET_TOL = 1.0e-4;

    static long deadlineNanosFor(AngleSolverState state) {
        return deadlineNanosFor(state, state.getEffort());
    }

    static long deadlineNanosFor(AngleSolverState state, AngleSolverState.Effort effort) {
        switch (effort) {
            case THOROUGH: return state.getBudgetMs() * 1_000_000L;
            case CUSTOM: {
                String preset = state.getGraphPresetName();
                if (BuiltinGraphs.FAST_PRESET.equals(preset) || BuiltinGraphs.MULTI_START_PRESET.equals(preset)) return 0L;
                return state.getBudgetMs() * 1_000_000L;
            }
            default: return 0L;
        }
    }

    static LongRunSolver.LongRunConfig longRunConfigFor(AngleSolverState state) {
        return longRunConfigFor(state, state.getEffort());
    }

    static LongRunSolver.LongRunConfig longRunConfigFor(AngleSolverState state, AngleSolverState.Effort effort) {
        if (effort != AngleSolverState.Effort.CUSTOM) return LongRunSolver.LongRunConfig.defaults();
        AngleSolverState.SolveBudget b = state.getSolveBudget();
        return LongRunSolver.LongRunConfig.of(b.getWindow(), b.getCommit());
    }

    static boolean useWindowSolverFor(AngleSolverState state) {
        return useWindowSolverFor(state, state.getEffort());
    }

    static boolean useWindowSolverFor(AngleSolverState state, AngleSolverState.Effort effort) {
        if (effort != AngleSolverState.Effort.CUSTOM) return true;
        return state.getSolveBudget().getUseWindowSolver();
    }

    static boolean ilsExhaustiveFor(AngleSolverState state) {
        return ilsExhaustiveFor(state, state.getEffort());
    }

    static boolean ilsExhaustiveFor(AngleSolverState state, AngleSolverState.Effort effort) {
        switch (effort) {
            case THOROUGH: return true;
            case CUSTOM: return state.getSolveBudget().isIlsExhaustive();
            default: return false;
        }
    }

    static boolean stopOnFeasibleFor(AngleSolverState state) {
        return stopOnFeasibleFor(state, state.getEffort());
    }

    static boolean stopOnFeasibleFor(AngleSolverState state, AngleSolverState.Effort effort) {
        switch (effort) {
            case FAST: return true;
            case THOROUGH: return false;
            default: return state.isStopOnFeasible();
        }
    }

    private final AngleSolverState state;
    private final BoxController boxes;
    private final InputData inputs;
    private final IntConsumer onApplied;

    private Consumer<Vec3dCore> onStartMoved = pos -> { };

    public void setOnStartMoved(Consumer<Vec3dCore> onStartMoved) {
        this.onStartMoved = onStartMoved != null ? onStartMoved : pos -> { };
    }

    private IntUnaryOperator sprintTapAt = tick -> -1;

    public void setSprintTapLookup(IntUnaryOperator lookup) {
        this.sprintTapAt = lookup != null ? lookup : tick -> -1;
    }

    private Consumer<Float> onStartYawChanged = yaw -> { };

    public void setOnStartYawChanged(Consumer<Float> onStartYawChanged) {
        this.onStartYawChanged = onStartYawChanged != null ? onStartYawChanged : yaw -> { };
    }

    /** Byte-exact forward, configured for the loader's MC inertia rule (see ExactJumpModel.forMcVersion).
     *  Stateless/immutable, so a single instance is shared read-only across the restart threads. */
    private final ForwardModel model;
    private final boolean modernCollision;
    private BooleanSupplier ultrawarm = () -> false;

    private Plan lastPlan;
    private Plan smoothBase;

    // Background-solve handoff. `pending` is the single volatile publish point: the worker fully
    // builds the Outcome, then assigns it here; poll() reads it on the main thread.
    /** Test-only: the last JumpSpec handed to the solver, so tests can replay it on alternative models. */
    private volatile de.legoshi.parkourcalc.core.anglesolver.solver.JumpSpec lastSpecDebug;

    public de.legoshi.parkourcalc.core.anglesolver.solver.JumpSpec lastSpecDebug() {
        return lastSpecDebug;
    }

    private volatile boolean[] lastForce45MaskDebug;
    private volatile boolean[] lastStrafeMaskDebug;

    public boolean[] lastForce45MaskDebug() {
        return lastForce45MaskDebug;
    }

    public boolean[] lastStrafeMaskDebug() {
        return lastStrafeMaskDebug;
    }

    private volatile boolean sequentialSolve;
    private volatile boolean lastSolveOverran;
    private volatile String lastSolveWork;
    private volatile long lastSolveWorkNanos;

    public String lastSolveWork() {
        return lastSolveWork;
    }

    public long lastSolveWorkNanos() {
        return lastSolveWorkNanos;
    }

    public boolean lastSolveOverran() {
        return lastSolveOverran;
    }

    public void setSequentialSolve(boolean sequential) {
        this.sequentialSolve = sequential;
    }

    private volatile boolean solving;
    private volatile long startNanos;
    private volatile Outcome pending;
    private volatile AtomicBoolean cancel;
    private volatile SolveProgress currentProgress;
    private volatile Job currentJob;
    private static final long LIVE_RESULT_INTERVAL_NANOS = 150_000_000L;

    private SolveResult liveResult;
    private int liveVersion = -1;
    private long lastLiveResultNanos;
    private volatile SolveRunLog runLog;
    private volatile RunRecording recording;
    private volatile SolveRunRecord lastRunRecord;

    public void setRunLog(SolveRunLog log) {
        this.runLog = log;
    }

    public SolveRunRecord lastRunRecord() {
        return lastRunRecord;
    }

    public Vec3dCore lastPlanStart() {
        return lastPlan == null ? null : lastPlan.start;
    }

    public Float lastPlanStartYaw() {
        return lastPlan == null ? null : lastPlan.startYaw;
    }

    private static final class RunRecording {
        final SolveRunRecord.Config config;
        final SolveRunRecord.Problem problem;
        final SolveProgress progress;
        final long startNanos;
        volatile GraphContext ctx;
        volatile SolveRunRecord.Race race;
        final AtomicBoolean written = new AtomicBoolean(false);

        RunRecording(SolveRunRecord.Config config, SolveRunRecord.Problem problem, SolveProgress progress, long startNanos) {
            this.config = config;
            this.problem = problem;
            this.progress = progress;
            this.startNanos = startNanos;
        }
    }

    private void finishRecord(RunRecording rec, String status, Double objective, Double violation,
                              Boolean feasible, String chain, double[] yaws) {
        if (rec == null || !rec.written.compareAndSet(false, true)) return;
        SolveRunRecord r = new SolveRunRecord();
        r.config = rec.config;
        r.problem = rec.problem;
        SolveRunRecord.Outcome out = new SolveRunRecord.Outcome();
        out.status = status;
        out.wallNanos = System.nanoTime() - rec.startNanos;
        if (objective != null) {
            out.objective = objective;
            out.violation = violation;
            out.feasible = feasible != null && feasible;
        } else if (rec.progress.haveBest()) {
            out.objective = rec.progress.bestObjective();
            out.violation = rec.progress.bestViolation();
            out.feasible = rec.progress.isBestFeasible();
        }
        SolveRunRecord.smoothnessOf(out, yaws != null ? yaws : rec.progress.bestYaws());
        GraphContext ctx = rec.ctx;
        out.chain = chain != null ? chain : (ctx != null ? ctx.chain() : null);
        r.outcome = out;
        r.trajectory = SolveRunRecord.samplesOf(rec.progress.samples());
        r.race = rec.race;
        if (ctx != null) {
            r.nodes = SolveRunRecord.nodeRunsOf(ctx.runState.statuses());
            r.steps = SolveRunRecord.stepRunsOf(ctx.runState.steps());
            SolveRunRecord.Counters counters = new SolveRunRecord.Counters();
            counters.smoothingEvals = ctx.smoothingEvals.get();
            r.counters = counters;
        }
        r.model = model.getClass().getSimpleName();
        lastRunRecord = r;
        SolveRunLog log = runLog;
        if (log != null) log.appendAsync(r);
    }

    public AngleSolverEngine(AngleSolverState state, BoxController boxes, InputData inputs, IntConsumer onApplied, ForwardModel model) {
        this.state = state;
        this.boxes = boxes;
        this.inputs = inputs;
        this.onApplied = onApplied;
        this.model = model;
        this.modernCollision = model instanceof ExactJumpModel && ((ExactJumpModel) model).modern();
    }

    public void setUltrawarm(BooleanSupplier ultrawarm) {
        this.ultrawarm = ultrawarm == null ? () -> false : ultrawarm;
    }

    private static final class Plan {
        final int startTick;
        final double[] yaws;
        final double[] solverYaws;
        final boolean[] strafeMask;
        // Ticks solved under Force 45, snapshotted at solve time (not re-read at Apply time).
        final boolean[] force45Mask;
        final int strafeSign;
        final int[] strafeSigns;
        // The model's predicted trajectory; Apply checks the resim against it (see checkApplyDeviation).
        final ForwardPath path;
        final Vec3dCore start;
        final boolean lockYaws;
        final boolean freeStartYaw;
        final float startYaw;
        final boolean startTurnFree;
        final TickInputs[] inputs;
        final int[] sprintKeyTicks;

        Plan(int startTick, double[] yaws, double[] solverYaws, boolean[] strafeMask, boolean[] force45Mask,
             int strafeSign, int[] strafeSigns, ForwardPath path, Vec3dCore start, boolean lockYaws,
             boolean freeStartYaw, float startYaw, boolean startTurnFree, TickInputs[] inputs, int[] sprintKeyTicks) {
            this.startTick = startTick;
            this.yaws = yaws;
            this.solverYaws = solverYaws;
            this.strafeMask = strafeMask;
            this.force45Mask = force45Mask;
            this.strafeSign = strafeSign;
            this.strafeSigns = strafeSigns;
            this.path = path;
            this.start = start;
            this.lockYaws = lockYaws;
            this.freeStartYaw = freeStartYaw;
            this.startYaw = startYaw;
            this.startTurnFree = startTurnFree;
            this.inputs = inputs;
            this.sprintKeyTicks = sprintKeyTicks;
        }

        TickInputs inputsAt(int k) {
            return inputs == null || k >= inputs.length ? null : inputs[k];
        }

        int strafeSignAt(int k) {
            return strafeSigns == null || k >= strafeSigns.length ? strafeSign : strafeSigns[k];
        }
    }

    /** One in-segment UI constraint, snapshotted (copied) so the worker reads no live state. */
    private static final class ConstraintAt {
        final int absTick;
        final int segTick;
        final Constraint c;

        ConstraintAt(int absTick, int segTick, Constraint c) {
            this.absTick = absTick;
            this.segTick = segTick;
            this.c = c;
        }
    }

    /** Immutable problem snapshot handed to the worker thread. */
    private static final class Job {
        final JumpSpec spec;
        final Objective.Sense sense;
        final int startTick;
        final int landingTick;
        final int numTicks;
        final boolean[] strafeMask;
        final boolean[] force45Mask;
        final List<ConstraintAt> uiConstraints;
        final long deadlineNanos;
        final LongRunSolver.LongRunConfig longRun;
        final boolean useWindowSolver;
        final boolean stopOnFeasible;
        final boolean ilsExhaustive;
        final JumpConstraint legalGoal;
        final SolverGraph graph;
        final boolean freeStartYaw;
        final boolean bothStrafeSides;
        double[] incumbentYaws;
        Vec3dCore incumbentStart;
        Float incumbentStartYaw;
        Job legalFallback;

        Job withDeadline(long deadlineNanos) {
            return new Job(spec, sense, startTick, landingTick, numTicks, strafeMask, force45Mask, uiConstraints,
                    deadlineNanos, longRun, useWindowSolver, stopOnFeasible, ilsExhaustive, legalGoal, graph,
                    freeStartYaw, bothStrafeSides);
        }

        Job withSpec(JumpSpec spec) {
            return new Job(spec, sense, startTick, landingTick, numTicks, strafeMask, force45Mask, uiConstraints,
                    deadlineNanos, longRun, useWindowSolver, stopOnFeasible, ilsExhaustive, legalGoal, graph,
                    freeStartYaw, bothStrafeSides);
        }

        Job(JumpSpec spec, Objective.Sense sense, int startTick, int landingTick,
            int numTicks, boolean[] strafeMask, boolean[] force45Mask, List<ConstraintAt> uiConstraints,
            long deadlineNanos, LongRunSolver.LongRunConfig longRun, boolean useWindowSolver,
            boolean stopOnFeasible, boolean ilsExhaustive, JumpConstraint legalGoal, SolverGraph graph,
            boolean freeStartYaw, boolean bothStrafeSides
        ) {
            this.spec = spec;
            this.sense = sense;
            this.startTick = startTick;
            this.landingTick = landingTick;
            this.numTicks = numTicks;
            this.strafeMask = strafeMask;
            this.force45Mask = force45Mask;
            this.uiConstraints = uiConstraints;
            this.deadlineNanos = deadlineNanos;
            this.longRun = longRun;
            this.useWindowSolver = useWindowSolver;
            this.stopOnFeasible = stopOnFeasible;
            this.ilsExhaustive = ilsExhaustive;
            this.legalGoal = legalGoal;
            this.graph = graph;
            this.freeStartYaw = freeStartYaw;
            this.bothStrafeSides = bothStrafeSides;
        }
    }

    private static final class Outcome {
        final SolveResult result;
        final Plan plan;

        Outcome(SolveResult result, Plan plan) {
            this.result = result;
            this.plan = plan;
        }
    }

    // ---- solve (kick off on the main thread) ----------------------------------

    /** Build the immutable problem snapshot from the current UI state, on the caller (main) thread.
     *  Returns null and publishes a no-solution result when the tick range is invalid. Shared by
     *  {@link #solve()} and exposed (via {@link #debugBuildSpec()}) so tests can obtain the exact compiled
     *  spec without spawning the worker / triggering the slow fallback. */
    private Job buildJob(AngleSolverState.Effort effort) {
        return buildJob(effort, null);
    }

    private Job buildJob(AngleSolverState.Effort effort, SolverGraph graphOverride) {
        return buildJob(effort, graphOverride, true);
    }

    private Job buildJob(AngleSolverState.Effort effort, SolverGraph graphOverride, boolean publishFailure) {
        return buildJob(effort, graphOverride, publishFailure, state.getStartTick(), state.getLandingTick());
    }

    private Job buildJob(AngleSolverState.Effort effort, SolverGraph graphOverride, boolean publishFailure,
                         int startTick, int landingTick) {
        List<InputRow> rows = inputs.getRows();
        int numTicks = landingTick - startTick;
        List<ConstraintAt> uiCons = collectUiConstraints(startTick, numTicks);
        int total = uiCons.size();
        if (numTicks <= 0 || startTick < 0 || startTick >= boxes.size()
                || landingTick > rows.size() || startTick >= rows.size()) {
            if (publishFailure) state.setResult(new SolveResult(false, 0, total, startTick + 1, landingTick + 1));
            return null;
        }

        Phys ph = buildPhys(startTick, numTicks);
        lastForce45MaskDebug = ph.force45Mask;
        lastStrafeMaskDebug = ph.strafeMask;
        String conflict = firstConflict(uiCons);
        if (conflict != null) {
            SolveResult r = new SolveResult(false, 0, total, startTick + 1, landingTick + 1);
            r.markCertifiedInfeasible();
            r.setNoticeLabel(INFEASIBLE_LABEL);
            r.setNotice(conflict);
            if (publishFailure) state.setResult(r);
            return null;
        }

        Set<Constraint> consumed = new HashSet<>();
        if (startTick == 0 && model instanceof ExactJumpModel) {
            StartBox freeBox = deriveFreeStartBox(uiCons, ph.inputs, consumed);
            if (freeBox != null) ph.inputs.startBox = freeBox;
        }
        boolean freeStartYaw = consumeFirstTickZeroTurn(uiCons, consumed);
        if (freeStartYaw) {
            ph.inputs.yawLockedPerTick[0] = true;
            ph.inputs.freeStartYaw = true;
        }

        List<JumpConstraint> constraints = new ArrayList<>();
        int objectiveTick = objectiveSegTick(startTick, numTicks);
        Objective objective = state.isCustomAngle()
                ? new Objective(state.getCustomAngleDeg(),
                state.getCustomAngleType() == AngleSolverState.CustomAngleType.MOTION
                        ? Objective.Type.MOTION : Objective.Type.POSITION,
                objectiveTick, state.getSmoothLambda())
                : new Objective(axis(state.getAxis()), sense(state.getGoal()), objectiveTick,
                state.getSmoothLambda());
        for (ConstraintAt ca : uiCons) {
            if (consumed.contains(ca.c)) continue;
            addMapped(constraints, ca.c, ca.absTick, ca.segTick, numTicks, ph.inputs.startYaw, ph.inputs);
        }

        JumpConstraint legalGoal = null;
        if (state.isLegalMode()) {
            String[] whyNot = new String[1];
            legalGoal = selectLegalGoalWall(constraints, objective, whyNot);
            if (legalGoal == null) {
                if (publishFailure) {
                    SolveResult r = new SolveResult(false, 0, total, startTick + 1, landingTick + 1);
                    r.setSolver("legal mode");
                    r.addDetail("Legal mode", whyNot[0]);
                    state.setResult(r);
                }
                return null;
            }
        }

        ph.inputs.startTurnFree = state.isFullTurnStart() && startTick == 0
                && startTurnFree(ph.inputs, freeStartYaw, constraints);
        boolean stopOnFeasible = stopOnFeasibleFor(state, effort);
        boolean legalWallHard = legalGoal != null && stopOnFeasible;
        if (legalGoal != null && !legalWallHard) constraints.remove(legalGoal);
        SolverGraph graph = graphOverride != null ? graphOverride : GraphFactory.forState(state, effort);
        JumpSpec spec = new JumpSpec(ph.inputs, constraints, objective);
        boolean bothStrafeSides = state.getStrafeSide() == AngleSolverState.StrafeSide.BOTH;
        Job job = new Job(spec, objective.sense, startTick, landingTick, numTicks, ph.strafeMask,
                ph.force45Mask, uiCons,
                deadlineNanosFor(state, effort), longRunConfigFor(state, effort), useWindowSolverFor(state, effort),
                stopOnFeasible, ilsExhaustiveFor(state, effort), legalGoal, graph, freeStartYaw, bothStrafeSides);
        if (legalWallHard) {
            List<JumpConstraint> reduced = new ArrayList<>(constraints);
            reduced.remove(legalGoal);
            JumpSpec fallbackSpec = new JumpSpec(ph.inputs.copy(), reduced, objective);
            job.legalFallback = job.withSpec(fallbackSpec);
        }
        return job;
    }

    public String legalGoalWallLabel() {
        if (state.isCustomAngle()) return null;
        int startTick = state.getStartTick();
        int landingTick = state.getLandingTick();
        int numTicks = landingTick - startTick;
        if (numTicks <= 0) return null;
        List<ConstraintAt> uiCons = collectUiConstraints(startTick, numTicks);
        List<JumpConstraint> constraints = new ArrayList<>();
        TickState seamSeed = boxes.getState(startTick);
        float seamSeedYaw = seamSeed != null ? seamSeed.yaw : 0f;
        Set<Constraint> consumed = new HashSet<>();
        consumeFirstTickZeroTurn(uiCons, consumed);
        for (ConstraintAt ca : uiCons) {
            if (consumed.contains(ca.c)) continue;
            addMapped(constraints, ca.c, ca.absTick, ca.segTick, numTicks, seamSeedYaw, null);
        }
        Objective objective = new Objective(axis(state.getAxis()), sense(state.getGoal()),
                objectiveSegTick(startTick, numTicks));
        String[] whyNot = new String[1];
        JumpConstraint goal = selectLegalGoalWall(constraints, objective, whyNot);
        return goal != null ? goal.name : null;
    }

    private int objectiveSegTick(int startTick, int numTicks) {
        int seg = state.effectiveObjectiveTick() - startTick;
        return Math.max(1, Math.min(numTicks, seg));
    }

    public static JumpConstraint tightestGoalWall(List<JumpConstraint> constraints, Objective objective) {
        return GoalWall.tightest(constraints, objective);
    }

    public static JumpConstraint selectLegalGoalWall(List<JumpConstraint> constraints, Objective objective, String[] whyNot) {
        return GoalWall.selectLegal(constraints, objective, whyNot);
    }

    /** Test-only: the compiled spec for the current UI state, built synchronously (no worker thread). */
    public JumpSpec debugBuildSpec() {
        Job job = buildJob(state.getEffort());
        return job == null ? null : job.spec;
    }

    public boolean debugFreeStartYaw() {
        Job job = buildJob(state.getEffort());
        return job != null && job.freeStartYaw;
    }

    public void solve() {
        solve(state.getEffort());
    }

    public void solve(AngleSolverState.Effort effort) {
        solve(effort, null);
    }

    public void solve(AngleSolverState.Effort effort, SolverGraph graphOverride) {
        if (solving) return;
        Job job = buildJob(effort, graphOverride);
        if (job == null) return; // invalid range: buildJob already published the failure result
        offerIncumbent(job, effort);
        start(job, effort);
    }

    public boolean canSmooth() {
        Plan base = smoothBase;
        if (solving || !(model instanceof ExactJumpModel)) return false;
        if (base == null || base.lockYaws) return false;
        return base.startTick == state.getStartTick()
                && base.yaws.length == state.getLandingTick() - state.getStartTick();
    }

    public void smooth() {
        if (!canSmooth()) return;
        Plan base = smoothBase;
        AngleSolverState.Effort effort = state.getEffort();
        boolean inputsToo = state.getSmoothMode() == AngleSolverState.SmoothMode.INPUTS;
        AngleSolverState.StrafeSide side = state.getStrafeSide();
        SolverGraph graph = inputsToo
                ? BuiltinGraphs.smoothInputs(state.getSmoothGiveBack(), side != AngleSolverState.StrafeSide.D,
                        side != AngleSolverState.StrafeSide.A, state.isSmoothKeepSprint())
                : BuiltinGraphs.smooth(state.getSmoothGiveBack());
        Job job = buildJob(effort, graph);
        if (job == null) return;
        job = job.withDeadline(smoothBudgetNanos());
        JumpPhysicsInputs sc = job.spec.asScenario();
        if (base.strafeSigns != null) sc.strafeSignPerTick = base.strafeSigns.clone();
        double[] incumbent = base.strafeSigns != null ? base.yaws.clone() : base.solverYaws.clone();
        Vec3dCore incumbentStart = base.start;
        float tasStartYaw = sc.startYaw;
        if (sc.startTurnFree) {
            sc.startYaw = sc.startYawAtTurns(Angles.wholeTurns(base.startYaw));
        }
        if (!verifiesOnScenario(job, sc, incumbent, base.start)) {
            sc.startYaw = tasStartYaw;
            if (!sc.startTurnFree) {
                homeStartFacing(sc);
            }
            double[] current = currentRowYaws(job.startTick, job.numTicks);
            if (current == null || !verifiesOnScenario(job, sc, current, null)) {
                SolveResult stale = new SolveResult(false, 0, job.uiConstraints.size(), job.startTick + 1, job.landingTick + 1);
                stale.setNoticeLabel(STALE_SMOOTH_LABEL);
                stale.setNotice("The last solve no longer lands on the TAS as it is now. Solve again, then smooth.");
                state.setResult(stale);
                return;
            }
            incumbent = current;
            incumbentStart = null;
        }
        job.incumbentYaws = incumbent;
        job.incumbentStart = incumbentStart;
        job.incumbentStartYaw = incumbentStart == null ? tasStartYaw : base.startYaw;
        start(job, effort);
    }

    public static final String STALE_SMOOTH_LABEL = "Nothing to smooth";

    private boolean verifiesOnScenario(Job job, JumpPhysicsInputs sc, double[] yaws, Vec3dCore solvedStart) {
        if (yaws == null || yaws.length != sc.numTicks) return false;
        double px = sc.startPos.x;
        double pz = sc.startPos.z;
        StartBox box = sc.startBox != null && sc.startBox.startFree() ? sc.startBox : null;
        if (box != null && solvedStart != null && solvedStart.x >= box.pxLo && solvedStart.x <= box.pxHi
                && solvedStart.z >= box.pzLo && solvedStart.z <= box.pzHi) {
            px = solvedStart.x;
            pz = solvedStart.z;
        }
        return !Double.isNaN(Scoring.verifiedObjectiveAt(model, sc, job.spec, yaws, px, pz, FEAS_TOL));
    }

    private static boolean isSmoothJob(Job job) {
        return job != null && job.graph != null && BuiltinGraphs.isSmoothPreset(job.graph.name);
    }

    public long smoothBudgetNanos() {
        long budget = deadlineNanosFor(state);
        long plain = budget > 0 ? budget : SMOOTH_BUTTON_BUDGET_NANOS;
        return state.getSmoothMode() == AngleSolverState.SmoothMode.INPUTS ? SMOOTH_INPUTS_FACTOR * plain : plain;
    }

    private static final long SMOOTH_BUTTON_BUDGET_NANOS = 6_000_000_000L;
    private static final long REPEATABLE_WALL_FACTOR = 6L;
    private static final long REPEATABLE_WALL_FLOOR_NANOS = 30_000_000_000L;
    public static final long SMOOTH_INPUTS_FACTOR = 3L;
    public static final String WATCH_SCORE_DETAIL = "Watch score";
    public static final String DRIVE_CHANGES_DETAIL = "Forward key changes";

    private void start(Job job, AngleSolverState.Effort effort) {
        long t0 = System.nanoTime();
        homeStartFacing(job.spec.asScenario());
        if (job.legalFallback != null) homeStartFacing(job.legalFallback.spec.asScenario());
        // Show the spinner instead of a stale result.
        state.clearResult();
        lastPlan = null;
        if (!isSmoothJob(job)) smoothBase = null;
        pending = null;
        startNanos = t0;
        AtomicBoolean token = new AtomicBoolean(false);
        cancel = token;
        SolveProgress progress = new SolveProgress(job.sense == Objective.Sense.MAX, job.stopOnFeasible,
                job.spec.objective.smoothLambda, job.spec.asScenario().startYaw);
        currentProgress = progress;
        currentJob = job;
        liveResult = null;
        liveVersion = -1;
        String presetName = effort == AngleSolverState.Effort.CUSTOM ? state.getGraphPresetName() : null;
        RunRecording rec = new RunRecording(
                SolveRunRecord.configOf(job.graph, presetName, effort.name(), FEAS_TOL, job.spec.objective),
                SolveRunRecord.problemOf(job.spec, Scoring.countJumps(job.spec.asScenario())),
                progress, t0);
        recording = rec;
        solving = true;
        boolean repeatable = state.isRepeatable() && !isSmoothJob(job);
        long seed = state.getSeed();
        Thread worker = SolverThreads.newDaemonThread(() -> {
            SolveClock clock = repeatable
                    ? SolveClock.install(token,
                            REPEATABLE_WALL_FACTOR * Math.max(job.deadlineNanos, REPEATABLE_WALL_FLOOR_NANOS), seed)
                    : null;
            try {
                Outcome o;
                try {
                    long firstStart = SolveClock.nanoTime();
                    o = runJob(job, token, progress, rec);
                    if (o != null && !token.get() && job.legalFallback != null && !o.result.isSuccess()) {
                        long remaining = job.deadlineNanos > 0 ? job.deadlineNanos - (SolveClock.nanoTime() - firstStart) : 0L;
                        if (job.deadlineNanos <= 0 || remaining > 0) {
                            o = runLegalFallback(job.legalFallback.withDeadline(remaining), token, progress, rec);
                        }
                    }
                } finally {
                    if (clock != null) {
                        lastSolveOverran = clock.overran();
                        lastSolveWork = clock.describe();
                        lastSolveWorkNanos = clock.elapsedNanos();
                        clock.uninstall();
                    }
                }
                if (o != null && !token.get()) pending = o;
            } catch (Throwable t) {
                t.printStackTrace();
                if (!token.get()) {
                    finishRecord(rec, SolveRunRecord.STATUS_FAILED, null, null, null, null, null);
                    SolveResult fail = new SolveResult(false, 0, job.uiConstraints.size(),
                            job.startTick + 1, job.landingTick + 1);
                    pending = new Outcome(fail, null);
                }
            }
        }, "angle-solver");
        worker.start();
    }

    private static void homeStartFacing(JumpPhysicsInputs sc) {
        if (sc.startTurnFree || sc.freeStartYaw) sc.startYaw = sc.startYawAtTurns(0.0);
    }

    private void offerIncumbent(Job job, AngleSolverState.Effort effort) {
        if (effort == AngleSolverState.Effort.FAST || BuiltinGraphs.FAST_PRESET.equals(job.graph.name)) return;
        if (state.isRepeatable()) return;
        Plan prev = lastPlan;
        SolveResult prevResult = state.getResult();
        if (prev == null || prevResult == null || !prevResult.isSuccess() || prev.lockYaws) return;
        if (prev.startTick != job.startTick || prev.yaws.length != job.numTicks) return;
        job.incumbentYaws = prev.solverYaws.clone();
        job.incumbentStart = prev.start;
        job.incumbentStartYaw = prev.startYaw;
    }

    private Candidate adoptIncumbent(Job job, JumpPhysicsInputs sc, JumpSpec spec, StartBox freeBox, GraphContext ctx) {
        if (job.incumbentYaws == null) return null;
        double px = sc.startPos.x;
        double pz = sc.startPos.z;
        Vec3dCore s = job.incumbentStart;
        if (freeBox != null && s != null
                && s.x >= freeBox.pxLo && s.x <= freeBox.pxHi && s.z >= freeBox.pzLo && s.z <= freeBox.pzHi) {
            px = s.x;
            pz = s.z;
        }
        float startYaw = sc.startYaw;
        if (sc.startTurnFree && job.incumbentStartYaw != null) {
            sc.startYaw = sc.startYawAtTurns(Angles.wholeTurns(job.incumbentStartYaw));
        }
        double obj = Scoring.verifiedObjectiveAt(model, sc, spec, job.incumbentYaws, px, pz, FEAS_TOL);
        if (Double.isNaN(obj)) {
            sc.startYaw = startYaw;
            return null;
        }
        Scoring.adoptPinnedStart(sc, px, pz);
        ctx.chainAppend("incumbent");
        if (SolverTrace.on()) {
            SolverTrace.log("ENGINE", "incumbent adopted obj=%.9f start=(%.5f,%.5f)", obj, px, pz);
        }
        return Candidate.of(ctx, job.incumbentYaws);
    }

    /** Per-tick physics snapshot shared by solve() and the block solver. */
    private static final class Phys {
        final JumpPhysicsInputs inputs;
        final boolean[] strafeMask;
        final boolean[] force45Mask;
        final int jumpTickRel;

        Phys(JumpPhysicsInputs inputs, boolean[] strafeMask, boolean[] force45Mask, int jumpTickRel) {
            this.inputs = inputs;
            this.strafeMask = strafeMask;
            this.force45Mask = force45Mask;
            this.jumpTickRel = jumpTickRel;
        }
    }

    private Vec3dCore normalizeSeedVelocity(Vec3dCore v) {
        return model instanceof ExactJumpModel ? ((ExactJumpModel) model).zeroSubThresholdVelocity(v) : v;
    }

    private Phys buildPhys(int startTick, int numTicks) {
        List<InputRow> rows = inputs.getRows();
        TickState seed = boxes.getState(startTick);
        int jumpTickRel = firstJumpTick(rows, startTick, numTicks);
        boolean[] strafeMask = new boolean[numTicks];
        boolean[] force45Mask = new boolean[numTicks];
        boolean[] jumpMask = new boolean[numTicks];
        boolean[] yawLocked = new boolean[numTicks];
        int[] speedAmp = new int[numTicks];
        int[] slowAmp = new int[numTicks];
        double[] slipPerTick = new double[numTicks];
        SurfaceKind[] surfacePerTick = new SurfaceKind[numTicks];
        int[] soulsandCellsPerTick = new int[numTicks];
        FlowVector[] flowPerTick = new FlowVector[numTicks];
        FlowVector[] endFlowPerTick = new FlowVector[numTicks];
        boolean modernWaterSprint = exactModel() != null && exactModel().modern();
        boolean[] sneakPerTick = new boolean[numTicks];
        boolean[] dolphinsGrace = new boolean[numTicks];
        boolean[] weaving = new boolean[numTicks];
        float[] forwardIn = new float[numTicks];
        float[] strafeIn = new float[numTicks];
        boolean[] sprintArr = new boolean[numTicks];
        boolean[] sprintKey = new boolean[numTicks];
        boolean[] damage = new boolean[numTicks];
        boolean[] serverJump = new boolean[numTicks];
        double[] packetY = new double[numTicks];
        boolean anyDamage = false;
        boolean anyServerJumpFlag = false;
        boolean deriveAny = false;
        for (int k = 0; k < numTicks; k++) {
            int t = startTick + k;
            InputRow row = rows.get(t);
            damage[k] = effDamage(t);
            anyDamage |= damage[k];
            TickState next = boxes.getState(t + 1);
            ServerTickSample server = next != null ? next.server : null;
            anyServerJumpFlag |= server != null && server.hasJumpFlag();
            serverJump[k] = server != null && server.jumped();
            packetY[k] = server != null && server.packet != null ? server.packet.y : Double.NaN;
            boolean deriveSprint = effSprint(t) == AngleSolverState.SprintMode.DERIVE;
            deriveAny |= deriveSprint;
            boolean jumpRow = row.isKeyActive(InputRow.Key.JUMP);
            // Ground/air is hand-defined per tick via slipperiness: a ground value (< 1.0) is grounded, AIR
            // (the default) is airborne. No dynamic fallback to a recorded trajectory.
            double slip = effSlipperiness(t).slip;
            boolean ground = slip < 1.0;
            slipPerTick[k] = ground ? slip : Double.NaN;
            surfacePerTick[k] = effMedium(t).kind;
            soulsandCellsPerTick[k] = effSoulsandCells(t);
            flowPerTick[k] = effFlow(t);
            endFlowPerTick[k] = effEndFlow(t);
            sneakPerTick[k] = row.isKeyActive(InputRow.Key.SNEAK);
            dolphinsGrace[k] = row.getEffectLevel(MovementEffect.DOLPHINS_GRACE) > 0;
            weaving[k] = row.getEffectLevel(MovementEffect.WEAVING) > 0;
            jumpMask[k] = jumpRow;
            force45Mask[k] = effInputs(t) == AngleSolverState.InputMode.FORCE_45;
            // W-only only on a real (grounded) jump, so the 0.2 sprintjump boost stays aligned with travel.
            strafeMask[k] = force45Mask[k] && !(jumpRow && ground);
            if (force45Mask[k]) {
                // Force 45 assumes W + sprint held (+A via the mask).
                forwardIn[k] = 1.0F * 0.98F;
                strafeIn[k] = 0.0F;
                sprintArr[k] = true;
            } else {
                // Keep ticks run what the sim actually ran: the post-tick movement sample carries the
                // version-exact moveFlying inputs (sneak scaling included) and, under Sprint: Derive, the
                // sprint flag (gh-120). Tick t's run is sampled into state t+1, same indexing as constraints.
                TickState sampled = boxes.getState(t + 1);
                if (sampled != null && sampled.hasMovementSample()) {
                    forwardIn[k] = sampled.moveForward;
                    strafeIn[k] = sampled.moveStrafe;
                    sprintArr[k] = !deriveSprint || sampled.sprinting;
                } else {
                    // No recorded run to sample: the rows' keys (gh-102) and the legacy sprint assumption.
                    forwardIn[k] = 0.98F * ((row.isKeyActive(InputRow.Key.W) ? 1 : 0) - (row.isKeyActive(InputRow.Key.S) ? 1 : 0));
                    strafeIn[k] = 0.98F * ((row.isKeyActive(InputRow.Key.A) ? 1 : 0) - (row.isKeyActive(InputRow.Key.D) ? 1 : 0));
                    sprintArr[k] = true;
                }
            }
            if (modernWaterSprint && surfacePerTick[k] == SurfaceKind.WATER && !deriveSprint) {
                TickState waterSample = boxes.getState(t + 1);
                sprintArr[k] = waterSample != null && waterSample.hasMovementSample() && waterSample.sprinting;
            }
            sprintKey[k] = force45Mask[k] || row.isKeyActive(InputRow.Key.SPRINT);
            yawLocked[k] = row.isYawLocked();
            speedAmp[k] = effSpeedLevel(t, rows);
            slowAmp[k] = effSlownessLevel(t, rows);
        }
        if (deriveAny) healWallHitSprint(startTick, numTicks, sprintArr, forwardIn);
        JumpPhysicsInputs phys = new JumpPhysicsInputs(numTicks);
        phys.startPos = seed.position;
        phys.startYaw = seed.yaw;
        Vec3dCore vel = normalizeSeedVelocity(seed.velocity);
        phys.initialVelocity = vel;
        phys.startBox = StartBox.pinned(seed.position.x, seed.position.z, vel.x, vel.z);
        phys.jumpTick = jumpTickRel;
        phys.jumpPerTick = jumpMask;
        phys.strafePerTick = strafeMask;
        phys.strafeSign = state.getStrafeSide() == AngleSolverState.StrafeSide.D ? -1 : 1;
        phys.speedAmplifier = speedAmp;
        phys.slownessAmplifier = slowAmp;
        phys.slipPerTick = slipPerTick;
        phys.surfacePerTick = surfacePerTick;
        phys.soulsandCellsPerTick = soulsandCellsPerTick;
        phys.flowPerTick = flowPerTick;
        phys.endFlowPerTick = endFlowPerTick;
        phys.ultrawarm = ultrawarm.getAsBoolean();
        phys.sneakPerTick = sneakPerTick;
        phys.dolphinsGracePerTick = dolphinsGrace;
        phys.weavingPerTick = weaving;
        phys.yawLockedPerTick = yawLocked;
        phys.forwardInputPerTick = forwardIn;
        phys.strafeInputPerTick = strafeIn;
        phys.sprintPerTick = sprintArr;
        phys.sprintKeyPerTick = sprintKey;
        phys.damagePerTick = anyDamage ? damage : null;
        phys.incomingServerVelocity = seed.server != null ? seed.server.velocity : null;
        phys.serverJumpPerTick = anyServerJumpFlag ? serverJump : null;
        phys.packetYPerTick = anyServerJumpFlag ? packetY : null;
        phys.liveMovementFactor = modernCollision;
        phys.variant = model.variant();
        phys.incomingSprint = effSprint(startTick) == AngleSolverState.SprintMode.DERIVE
                ? (seed.hasMovementSample() ? seed.sprinting : Boolean.TRUE)
                : Boolean.TRUE;
        phys.incomingSprintTap = sprintTapAt.applyAsInt(startTick);
        phys.incomingForward = seed.hasMovementSample() ? Boolean.valueOf(seed.moveForward > 1.0e-5F) : null;
        phys.incomingAmp = startTick > 0 ? effSpeedLevel(startTick - 1, rows) : effSpeedLevel(startTick, rows);
        phys.incomingSlowness = startTick > 0 ? effSlownessLevel(startTick - 1, rows) : effSlownessLevel(startTick, rows);
        return new Phys(phys, strafeMask, force45Mask, jumpTickRel);
    }

    /** Sampled-forward floor that still sustains sprint: full/diagonal W passes, sneak-scaled W and released W stop. */
    private static final float SPRINT_SUSTAIN_F = 0.6F;

    /** Sprint lost to an in-window wall hit is healed while the inputs sustain it: the solve exists to route
     *  around that wall, so the broken run's post-hit sprint=false samples would doom the remaining jumps. */
    private void healWallHitSprint(int startTick, int numTicks, boolean[] sprint, float[] forwardIn) {
        boolean healing = false;
        for (int k = 1; k < numTicks; k++) {
            if (sprint[k]) { healing = false; continue; }
            if (!healing) {
                TickState hit = boxes.getState(startTick + k);
                healing = sprint[k - 1] && hit != null && hit.wallCollision && !hit.softCollision;
            }
            if (!healing) continue;
            if (forwardIn[k] < SPRINT_SUSTAIN_F) return;
            sprint[k] = true;
        }
    }

    private static boolean startTurnFree(JumpPhysicsInputs sc, boolean freeStartYaw, List<JumpConstraint> constraints) {
        if (sc.yawLockedPerTick != null) {
            for (int t = freeStartYaw ? 1 : 0; t < sc.yawLockedPerTick.length; t++) {
                if (sc.yawLockedPerTick[t]) return false;
            }
        }
        for (JumpConstraint c : constraints) {
            if (c.mode == JumpConstraint.Mode.F && c.t2 == null) return false;
        }
        return true;
    }

    private static boolean consumeFirstTickZeroTurn(List<ConstraintAt> uiCons, Set<Constraint> consumed) {
        boolean any = false;
        for (ConstraintAt ca : uiCons) {
            if (ca.absTick != 0 || ca.c.getField() != Constraint.Field.DF
                    || ca.c.getOp() != Constraint.Op.EQ || ca.c.getValue() != 0.0) continue;
            consumed.add(ca.c);
            any = true;
        }
        return any;
    }

    private List<ConstraintAt> collectUiConstraints(int startTick, int numTicks) {
        List<ConstraintAt> uiCons = new ArrayList<>();
        for (Integer tickKey : state.populatedTicks()) {
            int absTick = tickKey;
            int segTick = absTick - startTick;
            if (segTick < 0 || segTick > numTicks) continue;
            TickConstraints tc = state.tickConstraintsOrNull(absTick);
            if (tc == null) continue;
            for (Constraint c : tc.getConstraints()) {
                if (!c.isEnabled() || c.getField() == Constraint.Field.RT) continue;
                uiCons.add(new ConstraintAt(absTick, segTick, c.copy()));
            }
        }
        return uiCons;
    }

    private StartBox deriveFreeStartBox(List<ConstraintAt> uiCons, JumpPhysicsInputs phys, Set<Constraint> consumed) {
        double seedX = phys.startPos.x;
        double seedZ = phys.startPos.z;
        double[] xIv = firstTickInterval(uiCons, Constraint.Field.X);
        double[] zIv = firstTickInterval(uiCons, Constraint.Field.Z);
        boolean freeX = xIv != null && xIv[1] > xIv[0];
        boolean freeZ = zIv != null && zIv[1] > zIv[0];
        if (!freeX && !freeZ) return null;

        for (ConstraintAt ca : uiCons) {
            if (ca.segTick != 0 || ca.c.isRelative()) continue;
            if (freeX && ca.c.getField() == Constraint.Field.X) consumed.add(ca.c);
            if (freeZ && ca.c.getField() == Constraint.Field.Z) consumed.add(ca.c);
        }

        double pxLo = freeX ? xIv[0] : seedX;
        double pxHi = freeX ? xIv[1] : seedX;
        double pzLo = freeZ ? zIv[0] : seedZ;
        double pzHi = freeZ ? zIv[1] : seedZ;
        double vx = phys.initialVelocity.x;
        double vz = phys.initialVelocity.z;
        double refX = Math.max(pxLo, Math.min(pxHi, seedX));
        double refZ = Math.max(pzLo, Math.min(pzHi, seedZ));
        return new StartBox(refX, refZ, vx, vz, pxLo, pxHi, pzLo, pzHi, vx, vx, vz, vz);
    }

    private static double[] firstTickInterval(List<ConstraintAt> uiCons, Constraint.Field field) {
        boolean hasRange = false;
        double lo = Double.NEGATIVE_INFINITY;
        double hi = Double.POSITIVE_INFINITY;
        for (ConstraintAt ca : uiCons) {
            if (ca.segTick != 0) continue;
            Constraint c = ca.c;
            if (c.getField() != field || c.isRelative()) continue;
            if (c.isRange()) {
                hasRange = true;
                lo = Math.max(lo, c.getLo());
                hi = Math.min(hi, c.getHi());
            } else {
                switch (c.getOp()) {
                    case GT:
                    case GE:
                        lo = Math.max(lo, c.getValue());
                        break;
                    case LT:
                    case LE:
                        hi = Math.min(hi, c.getValue());
                        break;
                    case EQ:
                        lo = Math.max(lo, c.getValue());
                        hi = Math.min(hi, c.getValue());
                        break;
                    default:
                        break;
                }
            }
        }
        if (!hasRange) return null;
        return new double[] {lo, hi};
    }

    public void cancel() {
        if (!solving) return;
        AtomicBoolean token = cancel;
        if (token != null) token.set(true);
        finishRecord(recording, SolveRunRecord.STATUS_CANCELLED, null, null, null, null, null);
        recording = null;
        pending = null;
        solving = false;
        currentProgress = null;
        currentJob = null;
        liveResult = null;
        liveVersion = -1;
    }

    public void stopAndUseBest() {
        if (!solving) return;
        if (pending != null) return;
        SolveProgress prog = currentProgress;
        Job job = currentJob;
        AtomicBoolean token = cancel;
        if (token != null) token.set(true);
        currentProgress = null;
        currentJob = null;
        liveResult = null;
        liveVersion = -1;
        if (prog != null && job != null && prog.haveBest()) {
            finishRecord(recording, SolveRunRecord.STATUS_STOPPED_BEST, null, null, null, prog.bestSolver(), null);
            pending = finalizeBest(job, prog.bestYaws(), prog.bestSolver());
        } else {
            finishRecord(recording, SolveRunRecord.STATUS_CANCELLED, null, null, null, null, null);
            pending = null;
            solving = false;
        }
        recording = null;
    }

    public SolveResult liveBestResult() {
        SolveProgress p = currentProgress;
        Job job = currentJob;
        if (p == null || job == null || !p.haveBest()) return null;
        int v = p.version();
        if (liveResult == null || v != liveVersion) {
            long now = System.nanoTime();
            if (liveResult != null && now - lastLiveResultNanos < LIVE_RESULT_INTERVAL_NANOS) {
                return liveResult;
            }
            double[] yaws = p.bestYaws();
            if (yaws == null) return liveResult;
            liveResult = buildLiveResult(job, yaws, scenarioAtBestStart(job, p));
            liveVersion = v;
            lastLiveResultNanos = now;
        }
        return liveResult;
    }

    /** The problem was replaced under us (load/new session): kill the in-flight solve and drop the
     *  applied plan, or the old run's outcome lands on the new rows via poll()/apply(). */
    public void onProblemReplaced() {
        cancel();
        lastPlan = null;
        smoothBase = null;
    }

    /** Publish a finished background solve. Call every frame on the main thread. */
    public void poll() {
        Outcome o = pending;
        if (o == null) return;
        pending = null;
        if (o.plan != null && rangeMovedSince(o.plan)) {
            SolveResult moved = new SolveResult(false, 0, o.result.getTotal(), state.getStartTick() + 1,
                    state.getLandingTick() + 1);
            moved.setNotice(RANGE_MOVED_NOTICE);
            o = new Outcome(moved, null);
        }
        state.setResult(o.result);
        lastPlan = o.plan;
        if (!isSmoothJob(currentJob) && o.plan != null && o.result.isSuccess()) smoothBase = o.plan;
        solving = false;
        currentProgress = null;
        currentJob = null;
        liveResult = null;
        liveVersion = -1;
        recording = null;
    }

    private boolean rangeMovedSince(Plan plan) {
        return plan.startTick != state.getStartTick()
                || plan.yaws.length != state.getLandingTick() - state.getStartTick();
    }

    public boolean isSolving() {
        return solving;
    }

    public double elapsedSeconds() {
        return solving ? (System.nanoTime() - startNanos) / 1.0e9 : 0.0;
    }

    private volatile GraphContext currentGraphContext;
    private volatile GraphRunState lastRunState;
    private LiveTrajectory liveTraj;
    private int liveTrajVersion = -1;
    private long liveTrajSeq;

    public GraphRunState graphRunState() {
        GraphContext c = currentGraphContext;
        return c != null ? c.runState : lastRunState;
    }

    public boolean isGraphSolving() {
        return currentGraphContext != null;
    }

    public double liveClosestMissViolation() {
        GraphContext c = currentGraphContext;
        return c == null ? Double.POSITIVE_INFINITY : c.closestMiss().violation();
    }

    public long liveOverallDeadlineNanos() {
        GraphContext c = currentGraphContext;
        return c == null ? 0L : c.overallDeadline();
    }

    public SolveProgress liveProgress() {
        return currentProgress;
    }

    public LiveTrajectory liveTrajectory() {
        SolveProgress p = currentProgress;
        Job job = currentJob;
        if (p == null || job == null || !p.haveBest()) {
            liveTraj = null;
            liveTrajVersion = -1;
            return null;
        }
        int v = p.version();
        if (liveTraj == null || v != liveTrajVersion) {
            double[] yaws = p.bestYaws();
            if (yaws == null) return liveTraj;
            JumpPhysicsInputs sc = scenarioAtBestStart(job, p);
            ForwardPath path = model.forward(sc, sc.toGameFacings(yaws));
            liveTraj = new LiveTrajectory(++liveTrajSeq, job.startTick, path.posX, path.posZ, p.isBestFeasible());
            liveTrajVersion = v;
        }
        return liveTraj;
    }

    private Outcome runLegalFallback(Job fallback, AtomicBoolean cancel, SolveProgress progress, RunRecording rec) {
        RunRecording fallbackRec = new RunRecording(rec.config,
                SolveRunRecord.problemOf(fallback.spec, Scoring.countJumps(fallback.spec.asScenario())), progress, rec.startNanos);
        if (cancel.get()) return null;
        currentJob = fallback;
        recording = fallbackRec;
        return runJob(fallback, cancel, progress, fallbackRec);
    }

    private Outcome runJob(Job job, AtomicBoolean cancel, SolveProgress progress, RunRecording rec) {
        if (cancel.get()) return null;
        JumpSpec spec = job.spec;
        lastSpecDebug = spec;
        JumpPhysicsInputs sc = spec.asScenario();

        boolean freeStart = model instanceof ExactJumpModel && sc.startBox != null && sc.startBox.startFree();
        StartBox freeBox = null;
        if (freeStart) {
            freeBox = sc.startBox;
            double refX = Math.max(freeBox.pxLo, Math.min(freeBox.pxHi, sc.startPos.x));
            double refZ = Math.max(freeBox.pzLo, Math.min(freeBox.pzHi, sc.startPos.z));
            if (refX != sc.startPos.x || refZ != sc.startPos.z) {
                if (SolverTrace.on()) {
                    SolverTrace.log("ENGINE", "free start seed (%.4f,%.4f) outside box, re-referenced to (%.4f,%.4f)",
                            sc.startPos.x, sc.startPos.z, refX, refZ);
                }
                sc.startPos = new Vec3dCore(refX, sc.startPos.y, refZ);
            }
            sc.startBox = StartBox.pinned(sc.startPos.x, sc.startPos.z, sc.initialVelocity.x, sc.initialVelocity.z);
        }

        long solveStart = System.nanoTime();
        if (SolverTrace.on()) {
            SolverTrace.solveStart(String.format(
                    "n=%d m=%d jumps=%d budgetS=%d window=%s exhaustive=%s stopOnFeasible=%s",
                    sc.numTicks, spec.constraints.size(), Scoring.countJumps(sc),
                    job.deadlineNanos / 1_000_000_000L, job.useWindowSolver, job.ilsExhaustive, job.stopOnFeasible));
        }
        GraphContext ctx = new GraphContext(spec, model, freeBox, job.legalFallback != null ? null : job.legalGoal,
                FEAS_TOL, cancel, progress, sequentialSolve, job.longRun);
        if (job.deadlineNanos > 0) ctx.setOverallDeadline(SolveClock.nanoTime() + job.deadlineNanos);
        if (rec != null) rec.ctx = ctx;
        lastRunState = ctx.runState;
        currentGraphContext = ctx;
        progress.setStartSource(() -> new double[] {sc.startPos.x, sc.startPos.z});
        Candidate initial = adoptIncumbent(job, sc, spec, freeBox, ctx);
        FacingPrefold chainPrefold = FacingPrefold.chainPrefold(spec, sc);
        double[] pinnedYaws = chainPrefold == null ? null : chainPrefold.pinnedYaws();
        boolean singleHeading = FacingPrefold.singleHeadingChain(spec, sc, chainPrefold);
        Candidate cand;
        try {
            if (pinnedYaws != null && freeBox == null) {
                ctx.closestMiss().offer(pinnedYaws, ctx.violationOf(pinnedYaws));
                Candidate pinned = Candidate.of(ctx, pinnedYaws);
                ctx.chainAppend("pinned chain");
                cand = pinned.feasible ? pinned : null;
            } else {
                cand = GraphRunner.run(job.graph, ctx, initial);
            }
        } finally {
            if (currentGraphContext == ctx) currentGraphContext = null;
        }
        if (cancel.get()) return null;
        String proof = ctx.infeasibilityProof();
        if (proof != null && cand != null && cand.yaws != null && cand.feasible) {
            if (SolverTrace.on()) SolverTrace.log("ENGINE", "byte-exact witness overrules the certificate: %s", proof);
            proof = null;
        }
        if (cand == null || cand.yaws == null || proof != null) {
            finishRecord(rec, proof != null ? SolveRunRecord.STATUS_INFEASIBLE : SolveRunRecord.STATUS_FAILED,
                    null, null, null, ctx.chain(), null);
            SolveResult fail = failureResult(job, sc, ctx, System.nanoTime() - solveStart);
            if (ctx.chain() != null) fail.setSolver(ctx.chain());
            if (proof != null) fail.markCertifiedInfeasible();
            if (proof != null && pinnedYaws == null && !singleHeading) {
                fail.setNoticeLabel(CERTIFIED_INFEASIBLE_LABEL);
                fail.setNotice(proof);
            } else if (pinnedYaws != null) {
                fail.setNoticeLabel(OVERCONSTRAINED_LABEL);
                fail.setNotice(pinnedChainNotice(sc, ctx.violationOf(pinnedYaws), freeBox != null));
            } else if (singleHeading) {
                fail.setNoticeLabel(OVERCONSTRAINED_LABEL);
                fail.setNotice(singleHeadingNotice(sc, ctx.closestMiss().violation(), freeBox != null));
            }
            return new Outcome(fail, null);
        }
        double[] yaws = cand.yaws;
        String solverName = ctx.chain();
        boolean stageLocked = ctx.stageLocked();
        double dualGap = Double.isNaN(ctx.reachBound()) ? Double.NaN : cand.dualGap;
        if (Double.isNaN(dualGap) && ctx.dualGapRequested() && !Double.isNaN(ctx.reachBound()) && cand.feasible) {
            double bound = ctx.reachBound();
            dualGap = Math.max(0.0, ctx.maximize() ? bound - cand.objective : cand.objective - bound);
        }
        double proven = ctx.provenBound();
        if (!Double.isNaN(proven) && cand.feasible) {
            double provenGap = Math.max(0.0, ctx.maximize() ? proven - cand.objective : cand.objective - proven);
            if (Double.isNaN(dualGap) || provenGap < dualGap) dualGap = provenGap;
        }
        long solveNanos = System.nanoTime() - solveStart;
        if (SolverTrace.on()) {
            double doneViol = stageLocked
                    ? JumpConstraintCompiler.compile(spec).maxViolation(sc.toGameFacings(yaws),
                            model.forward(sc, sc.toGameFacings(yaws)))
                    : violationOf(sc, spec, yaws);
            SolverTrace.log("ENGINE", "done solver=\"%s\" obj=%.9f viol=%.3e ms=%d",
                    solverName, exactObjective(sc, spec, yaws), doneViol, solveNanos / 1_000_000L);
        }

        if (job.legalGoal != null) {
            solverName = solverName == null ? "legal mode" : solverName + " (legal)";
        }
        double[] solverFacings = sc.toGameFacings(yaws);
        ForwardPath solverPath = model.forward(sc, solverFacings);
        StrafeSideRealization sides = realizeStrafeSides(job, spec, yaws, solverFacings, solverPath);
        boolean realized = sides != null && sides.verified;
        double[] gameFacings = realized ? sides.gameFacings : solverFacings;
        ForwardPath path = realized ? sides.path : solverPath;
        SolveResult result = assembleResult(job, yaws, gameFacings, path, solverName, solveNanos, dualGap);
        addSmoothingDetails(result, job, ctx.smoothOutcome());
        addInputDetails(result, ctx.inputOutcome(), sc, job.startTick);
        addStrafeSideDetails(result, sides, sc);
        if (job.legalGoal != null) {
            double achieved = spec.objective.evaluate(path);
            double shortfall = spec.objective.sense == Objective.Sense.MAX
                    ? job.legalGoal.rhs - achieved : achieved - job.legalGoal.rhs;
            result.addDetail("Legal shortfall", String.format(java.util.Locale.ROOT,
                    "%.9e short of %s", shortfall, job.legalGoal.name));
        }
        if (ctx.smoothingEvals.get() > 0) result.addDetail("Smoothing evals", Long.toString(ctx.smoothingEvals.get()));
        double finalObjective = spec.objective.evaluate(path);
        double finalViolation = JumpConstraintCompiler.compile(spec).maxViolation(gameFacings, path);
        if (finalViolation <= FEAS_TOL && JumpLinearModel.hasFacingWall(spec.constraints)) {
            result.setNoticeLabel(DF_DIRECTION_LABEL);
            result.setNotice(DF_DIRECTION_NOTICE);
        }
        finishRecord(rec, SolveRunRecord.STATUS_SOLVED, finalObjective, finalViolation,
                finalViolation <= FEAS_TOL, solverName, yaws);
        return new Outcome(result, planOf(job, yaws, sides, path, sc, stageLocked, ctx.inputOutcome()));
    }

    private StrafeSideRealization realizeStrafeSides(Job job, JumpSpec spec, double[] yaws, double[] gameFacings,
                                                     ForwardPath path) {
        if (!job.bothStrafeSides || isSmoothJob(job)) return null;
        if (JumpConstraintCompiler.compile(spec).maxViolation(gameFacings, path) > FEAS_TOL) return null;
        return StrafeSideRealization.realize(model, spec, yaws, path, job.freeStartYaw, FEAS_TOL, !job.stopOnFeasible);
    }

    private static void addStrafeSideDetails(SolveResult result, StrafeSideRealization sides, JumpPhysicsInputs sc) {
        int[] framed = sc.strafeSignPerTick;
        if (sides == null && framed != null) {
            int other = 0;
            for (int side : framed) {
                if (side != sc.strafeSign) other++;
            }
            String baseKey = sc.strafeSign > 0 ? "A" : "D";
            String otherKey = sc.strafeSign > 0 ? "D" : "A";
            result.setStrafeSides(framed.clone());
            result.addDetail("Strafe sides", otherKey + " on " + other + " of " + framed.length + " ticks, "
                    + baseKey + " on " + (framed.length - other) + " (kept from the solve)");
            return;
        }
        if (sides == null) return;
        if (!sides.verified) {
            result.addDetail("Strafe sides", "one side (the other side missed the byte-exact check)");
            return;
        }
        int total = sides.sides.length;
        String baseKey = sides.base > 0 ? "A" : "D";
        String otherKey = sides.base > 0 ? "D" : "A";
        result.setStrafeSides(sides.sides);
        result.addDetail("Strafe sides", otherKey + " on " + sides.flipped + " of " + total + " ticks, "
                + baseKey + " on " + (total - sides.flipped)
                + (sides.dropped > 0 ? " (" + sides.dropped + " kept on " + baseKey + " to stay byte-exact)" : ""));
        result.addDetail("Yaw jerk realized", Math.round(sides.wiggleAfter) + " deg (one side: "
                + Math.round(sides.wiggleBefore) + " deg)");
    }

    private static void addSmoothingDetails(SolveResult result, Job job, SmoothOutcome smooth) {
        if (smooth == null) return;
        String stop = smooth.stop.label;
        result.addDetail("Smoothing", ConstraintText.duration(smooth.nanos) + " · " + stop
                + (smooth.changed() ? "" : " · nothing to improve"));
        if (smooth.changed()) {
            SolveRunRecord.Outcome before = new SolveRunRecord.Outcome();
            SolveRunRecord.smoothnessOf(before, smooth.before);
            if (before.yawTravelDeg != null) {
                result.addDetail("Yaw travel before", Math.round(before.yawTravelDeg) + " deg");
                result.addDetail("Yaw reversals before", Integer.toString(before.yawDirChanges));
            }
        }
        if (job.graph != null && BuiltinGraphs.isSmoothPreset(job.graph.name)) {
            result.setSmoothing(stop, smooth.nanos);
        }
    }

    private static void addInputDetails(SolveResult result, InputOutcome io, JumpPhysicsInputs sc, int startTick) {
        if (io == null) return;
        if (io.changed == 0) {
            result.addDetail("Inputs changed", "none (" + io.tried + " tried)");
            return;
        }
        result.addDetail("Inputs changed", io.changed + (io.changed == 1 ? " tick" : " ticks") + " (" + io.tried + " tried)");
        result.addDetail(WATCH_SCORE_DETAIL, String.format(java.util.Locale.ROOT, "%.2f (Turn only %.2f)", io.watchCost,
                io.plainWatchCost));
        result.addDetail(DRIVE_CHANGES_DETAIL, io.driveChanges + " (was " + io.plainDriveChanges + ")");
        result.setInputChanges(io.inputs.clone());
        for (int k = 0; k < io.inputs.length; k++) {
            TickInputs after = io.inputs[k];
            if (after == null) continue;
            TickInputs before = io.before[k];
            result.addDetail("T" + (startTick + k + 1), after.label() + (before == null ? "" : " (was " + before.label() + ")"));
        }
        int[] keyTicks = InputSmooth.sprintKeyTicks(sc);
        if (keyTicks.length > 0) {
            StringBuilder sb = new StringBuilder();
            for (int t : keyTicks) sb.append(sb.length() == 0 ? "T" : ", T").append(startTick + t + 1);
            result.addDetail("Sprint key pressed", sb.toString());
        }
    }

    private static Plan planOf(Job job, double[] yaws, StrafeSideRealization sides, ForwardPath path,
                               JumpPhysicsInputs sc, boolean lockYaws) {
        return planOf(job, yaws, sides, path, sc, lockYaws, null);
    }

    private static Plan planOf(Job job, double[] yaws, StrafeSideRealization sides, ForwardPath path,
                               JumpPhysicsInputs sc, boolean lockYaws, InputOutcome io) {
        boolean realized = sides != null && sides.verified;
        int[] framed = sc.strafeSignPerTick;
        TickInputs[] inputs = io != null && io.changed > 0 ? io.inputs : null;
        int[] keyTicks = inputs != null ? InputSmooth.sprintKeyTicks(sc) : null;
        if (!realized && framed != null) {
            return new Plan(job.startTick, yaws, StrafeSideRealization.solverYaws(yaws, framed, sc.strafeSign),
                    job.strafeMask, job.force45Mask, sc.strafeSign, framed, path, sc.startPos, lockYaws,
                    job.freeStartYaw, sc.startYaw, sc.startTurnFree, inputs, keyTicks);
        }
        return new Plan(job.startTick, realized ? sides.yaws : yaws, yaws, job.strafeMask, job.force45Mask,
                sc.strafeSign, realized ? sides.sides : null, realized ? sides.path : path, sc.startPos, lockYaws,
                job.freeStartYaw, sc.startYaw, sc.startTurnFree, inputs, keyTicks);
    }


    private static String firstConflict(List<ConstraintAt> uiCons) {
        Map<Integer, List<Constraint>> byTick = new TreeMap<>();
        for (ConstraintAt ca : uiCons) {
            byTick.computeIfAbsent(ca.absTick, k -> new ArrayList<>()).add(ca.c);
        }
        for (Map.Entry<Integer, List<Constraint>> e : byTick.entrySet()) {
            String why = ConstraintConflict.describe(e.getKey(), e.getValue());
            if (why != null) return why;
        }
        return null;
    }

    public static final String OVERCONSTRAINED_LABEL = "Overconstrained";
    public static final String INFEASIBLE_LABEL = "Infeasible constraints";
    public static final String CERTIFIED_INFEASIBLE_LABEL = "Certified infeasible";

    private static String singleHeadingNotice(JumpPhysicsInputs sc, double violation, boolean freeStart) {
        String head = "dF = 0 on every tick ties all " + sc.numTicks + " ticks to one heading, so only that"
                + " one angle could be searched.";
        String miss = Double.isNaN(violation) || Double.isInfinite(violation) ? ""
                : " Best heading misses by " + ConstraintText.fixedStat(violation) + ".";
        String tail = freeStart
                ? " No start inside the free start box helps."
                : " Clear the dF = 0 on the tick where the turn should happen.";
        return head + miss + tail;
    }

    private static String pinnedChainNotice(JumpPhysicsInputs sc, double violation, boolean freeStart) {
        String head = "Facing and dF = 0 constraints pin every one of the " + sc.numTicks + " ticks, so there"
                + " is nothing left to search.";
        String miss = Double.isNaN(violation) || Double.isInfinite(violation) ? ""
                : " That path misses by " + ConstraintText.fixedStat(violation) + ".";
        String tail = freeStart
                ? " No start inside the free start box helps."
                : " Clear the dF = 0 on the tick where the turn should happen.";
        return head + miss + tail;
    }

    public static final String RANGE_MOVED_NOTICE =
            "Rows or the solve range changed while the solve ran, so its result no longer fits the rows."
            + " Solve again.";

    public static final String DF_DIRECTION_LABEL = "Direction unverified";

    public static final String DF_DIRECTION_NOTICE =
            "This jump has a delta-facing (dF) constraint. Landing does not depend on the Solve For"
            + " direction, but optimizing toward it is not guaranteed here: the deterministic"
            + " direction-optimizer only runs without dF constraints, so this result comes from the"
            + " general search (the SLP and the certified B&B carry dF >= and dF <= exactly) and may"
            + " not be the exact directional optimum. Ordinary keep-out walls are position"
            + " constraints and are not affected.";

    /** The byte-exact objective value the given facings realize (for comparing two feasible candidates). */
    private double exactObjective(JumpPhysicsInputs sc, JumpSpec spec, double[] yawsAbsWrapped) {
        return Scoring.exactObjective(model, sc, spec, yawsAbsWrapped);
    }

    private double violationOf(JumpPhysicsInputs sc, JumpSpec spec, double[] yawsAbsWrapped) {
        return Scoring.violationOf(model, sc, spec, yawsAbsWrapped);
    }

    private static JumpPhysicsInputs scenarioAtBestStart(Job job, SolveProgress p) {
        JumpPhysicsInputs base = job.spec.asScenario();
        if (!p.hasBestStart()) return base;
        double startX = p.bestStartX();
        double startZ = p.bestStartZ();
        if (Double.isNaN(startX) || Double.isNaN(startZ)
                || (startX == base.startPos.x && startZ == base.startPos.z)) {
            return base;
        }
        JumpPhysicsInputs sc = base.copy();
        sc.startPos = new Vec3dCore(startX, base.startPos.y, startZ);
        return sc;
    }

    private SolveResult buildLiveResult(Job job, double[] yaws, JumpPhysicsInputs sc) {
        double[] gameFacings = sc.toGameFacings(yaws);
        return buildResultWithObjective(job, yaws, gameFacings, model.forward(sc, gameFacings));
    }

    private Outcome finalizeBest(Job job, double[] yaws, String solver) {
        JumpPhysicsInputs sc = job.spec.asScenario();
        double[] gameFacings = sc.toGameFacings(yaws);
        ForwardPath path = model.forward(sc, gameFacings);
        String name = solver == null || solver.isEmpty() ? "stopped early" : solver;
        StrafeSideRealization sides = realizeStrafeSides(job, job.spec, yaws, gameFacings, path);
        boolean realized = sides != null && sides.verified;
        SolveResult result = assembleResult(job, yaws, realized ? sides.gameFacings : gameFacings,
                realized ? sides.path : path, name, System.nanoTime() - startNanos, Double.NaN);
        result.addDetail("Stopped early", "kept best found");
        addStrafeSideDetails(result, sides, sc);
        return new Outcome(result, planOf(job, yaws, sides, path, sc, false));
    }

    private SolveResult buildResultWithObjective(Job job, double[] yaws, double[] gameFacings, ForwardPath path) {
        return buildResultWithObjective(job, yaws, gameFacings, path, true);
    }

    private SolveResult buildResultWithObjective(Job job, double[] yaws, double[] gameFacings, ForwardPath path,
                                                 boolean feasible) {
        SolveResult result = buildResult(job, yaws, gameFacings, path, feasible);
        result.setObjective(job.spec.objective.evaluate(path));
        result.getOutcomes().add(0, objectiveOutcome(result, job.spec.objective, job.startTick));
        return result;
    }

    private SolveResult assembleResult(Job job, double[] yaws, double[] gameFacings, ForwardPath path,
                                       String solver, long solveNanos, double dualGap) {
        JumpPhysicsInputs sc = job.spec.asScenario();
        SolveResult result = buildResultWithObjective(job, yaws, gameFacings, path);
        result.setDurationNanos(solveNanos);
        result.setDurationMs(solveNanos / 1_000_000L);
        result.setFinishedAt(formatClock());
        result.setSolver(solver);
        addBaseDetails(result, solveNanos);
        if (!Double.isNaN(dualGap)) result.addDetail("Dual bound gap", ConstraintText.fixedStat(dualGap));
        result.addDetail("Jumps", Integer.toString(Scoring.countJumps(sc)));
        if (Scoring.countJumps(sc) > 1 && job.useWindowSolver) {
            result.addDetail("Window", Integer.toString(job.longRun.window()));
            result.addDetail("Commit", Integer.toString(job.longRun.commit()));
        }
        int locked = 0;
        if (sc.yawLockedPerTick != null) {
            for (int t = job.freeStartYaw ? 1 : 0; t < sc.yawLockedPerTick.length; t++) {
                if (sc.yawLockedPerTick[t]) locked++;
            }
        }
        if (locked > 0) result.addDetail("Locked yaws", Integer.toString(locked));
        double startTurn = sc.startTurnFree ? Angles.wholeTurns(sc.startYaw) : 0.0;
        if (startTurn != 0.0) {
            result.addDetail("Start facing turn", String.format(java.util.Locale.ROOT, "%+d deg", Math.round(startTurn)));
        }
        SolveRunRecord.Outcome smooth = new SolveRunRecord.Outcome();
        SolveRunRecord.smoothnessOf(smooth, yaws);
        if (smooth.yawTravelDeg != null) {
            result.addDetail("Yaw travel", Math.round(smooth.yawTravelDeg) + " deg");
            result.addDetail("Yaw reversals", Integer.toString(smooth.yawDirChanges));
            result.addDetail("Yaw jerk", Math.round(smooth.yawJerkDeg) + " deg");
        }
        if (job.spec.objective.smoothLambda > 0.0) {
            result.addDetail("Smooth lambda", Double.toString(job.spec.objective.smoothLambda));
        }
        return result;
    }

    /** The objective as the leading Solved-values row: axis @ tick, max/min as the relation, achieved value. */
    private static SolveResult.Outcome objectiveOutcome(SolveResult r, Objective o, int startTick) {
        if (o.isCustomAngle()) {
            String field = o.isMotion() ? "dAngle" : "Angle";
            return new SolveResult.Outcome(field, "T" + (startTick + o.tick + 1),
                    String.format(java.util.Locale.ROOT, "%.1f°", o.customYaw),
                    ConstraintText.fixedStat(r.getObjectiveValue()), o.isMotion() ? "b/t" : "");
        }
        String field = o.axis == JumpPhysicsInputs.Axis.X ? "X" : "Z";
        String sense = o.sense == Objective.Sense.MAX ? "max" : "min";
        return new SolveResult.Outcome(field, "T" + (startTick + o.tick + 1), sense,
                ConstraintText.fixedStat(r.getObjectiveValue()), "");
    }

    private SolveResult failureResult(Job job, JumpPhysicsInputs sc, GraphContext ctx, long solveNanos) {
        double[] yaws = ctx.closestMiss().yaws();
        double violation = ctx.closestMiss().violation();
        String source = "closest attempt";
        if (yaws != null && yaws.length != sc.numTicks) yaws = null;
        if (yaws == null) {
            yaws = currentRowYaws(job.startTick, job.numTicks);
            source = "current path";
            if (yaws != null) violation = ctx.violationOf(yaws);
        }
        if (yaws == null) {
            return new SolveResult(false, 0, job.uiConstraints.size(), job.startTick + 1, job.landingTick + 1);
        }
        double[] gameFacings = sc.toGameFacings(yaws);
        ForwardPath path = model.forward(sc, gameFacings);
        SolveResult r = buildResultWithObjective(job, yaws, gameFacings, path, false);
        r.setDurationNanos(solveNanos);
        r.setDurationMs(solveNanos / 1_000_000L);
        r.setFinishedAt(formatClock());
        addBaseDetails(r, solveNanos);
        r.addDetail("Values from", source);
        if (!Double.isNaN(violation) && !Double.isInfinite(violation)) {
            r.addDetail("Worst violation", ConstraintText.fixedStat(violation));
        }
        return r;
    }

    public static final class PathSnapshot {
        public final JumpSpec spec;
        public final double[] yaws;
        public final int startTick;
        public final boolean freeStartYaw;

        PathSnapshot(JumpSpec spec, double[] yaws, int startTick, boolean freeStartYaw) {
            this.spec = spec;
            this.yaws = yaws;
            this.startTick = startTick;
            this.freeStartYaw = freeStartYaw;
        }
    }

    private boolean rowsAsTyped;

    public PathSnapshot snapshotPath(int startTick, int landingTick) {
        Job job;
        rowsAsTyped = true;
        try {
            job = buildJob(state.getEffort(), null, false, startTick, landingTick);
        } finally {
            rowsAsTyped = false;
        }
        if (job == null) return null;
        double[] yaws = currentRowYaws(job.startTick, job.numTicks);
        if (yaws == null) return null;
        JumpSpec spec = job.spec;
        if (job.legalGoal != null && !spec.constraints.contains(job.legalGoal)) {
            List<JumpConstraint> judged = new ArrayList<>(spec.constraints);
            judged.add(job.legalGoal);
            spec = new JumpSpec(spec.asScenario(), judged, spec.objective);
        }
        return new PathSnapshot(spec, yaws, job.startTick, job.freeStartYaw);
    }

    public ExactJumpModel exactModel() {
        return model instanceof ExactJumpModel ? (ExactJumpModel) model : null;
    }

    public ForwardModel forwardModel() {
        return model;
    }

    public SolveResult diagnoseCurrentPath() {
        if (solving) return null;
        Job job = buildJob(state.getEffort());
        if (job == null) return null;
        double[] yaws = currentRowYaws(job.startTick, job.numTicks);
        if (yaws == null) return null;
        JumpPhysicsInputs sc = job.spec.asScenario();
        double[] gameFacings = sc.toGameFacings(yaws);
        SolveResult r = buildResultWithObjective(job, yaws, gameFacings, model.forward(sc, gameFacings), false);
        r.addDetail("Values from", "current path");
        return r;
    }

    private double[] currentRowYaws(int startTick, int numTicks) {
        List<InputRow> rows = inputs.getRows();
        if (startTick < 0 || numTicks <= 0 || startTick + numTicks > rows.size()) return null;
        if (startTick >= boxes.size()) return null;
        double[] out = new double[numTicks];
        double prevAbs = boxes.getYaw(startTick);
        for (int k = 0; k < numTicks; k++) {
            InputRow row = rows.get(startTick + k);
            Float yaw = row.getYaw();
            if (yaw != null) prevAbs = row.isYawLocked() ? yaw : prevAbs + yaw;
            out[k] = prevAbs;
        }
        return Angles.wrapAll(out);
    }

    // The solver chain is not a detail row: the UI lists it in its own numbered section from getSolver().
    private void addBaseDetails(SolveResult r, long solveNanos) {
        r.addDetail("Runtime", ConstraintText.duration(solveNanos));
        SolveClock clock = SolveClock.current();
        if (clock != null) {
            r.addDetail("Work time", ConstraintText.duration(clock.elapsedNanos())
                    + (clock.overran() ? " (safety stop, not repeatable)" : ""));
        }
        r.addDetail("Finished", r.getFinishedAt());
        r.addDetail("Model", model.getClass().getSimpleName());
    }

    private static String formatClock() {
        return new java.text.SimpleDateFormat("HH:mm:ss").format(new java.util.Date());
    }

    // ---- apply (main thread) --------------------------------------------------

    public void apply() {
        if (lastPlan == null) return;
        Plan p = lastPlan;
        List<InputRow> rows = inputs.getRows();
        if (p.startTick < 0 || p.startTick >= rows.size()) return;
        if (p.startTick == 0 && p.start != null && startMoved(p.start)) {
            onStartMoved.accept(p.start);
        }
        if (p.lockYaws) {
            for (int k = 0; k < p.yaws.length && p.startTick + k < rows.size(); k++) {
                rows.get(p.startTick + k).setYawLocked(true);
            }
        }
        writeYaws(rows, p.startTick, p.yaws, p.freeStartYaw,
                p.startTurnFree || p.freeStartYaw ? p.startYaw : (float) boxes.getYaw(p.startTick));
        boolean overridesChanged = false;
        boolean inputsChanged = false;
        for (int k = 0; k < p.yaws.length && p.startTick + k < rows.size(); k++) {
            TickInputs changed = p.inputsAt(k);
            if (changed != null) {
                writeInputs(rows.get(p.startTick + k), changed);
                inputsChanged = true;
            } else if (p.force45Mask[k]) {
                // A Force-45 tick realizes its solve assumption in the rows (gh-104): W + sprint held
                // on every tick, strafe per the mask (the grounded jump tick stays W-only). Keep ticks
                // are left alone; their keys ARE what the solve ran.
                rows.get(p.startTick + k).applyForce45(p.strafeMask[k], p.strafeSignAt(k));
            }
        }
        if (p.sprintKeyTicks != null) {
            for (int k : p.sprintKeyTicks) {
                if (p.startTick + k < rows.size()) rows.get(p.startTick + k).setKeyActive(InputRow.Key.SPRINT, true);
            }
        }
        if (inputsChanged) {
            for (int k = 0; k < p.yaws.length && p.startTick + k < rows.size(); k++) {
                if (p.force45Mask[k] && p.inputsAt(k) == null) {
                    rows.get(p.startTick + k).applyForce45(p.strafeMask[k], p.strafeSignAt(k));
                }
            }
            state.setDefaultInputs(AngleSolverState.InputMode.KEEP);
            state.setDefaultSprint(AngleSolverState.SprintMode.DERIVE);
            overridesChanged = true;
        }
        if (overridesChanged) state.pruneRedundantOverrides();
        onApplied.accept(p.startTick);
        checkApplyDeviation(p);
    }

    static void writeInputs(InputRow row, TickInputs in) {
        row.setKeyActive(InputRow.Key.W, in.w);
        row.setKeyActive(InputRow.Key.A, in.a);
        row.setKeyActive(InputRow.Key.S, in.s);
        row.setKeyActive(InputRow.Key.D, in.d);
        row.setKeyActive(InputRow.Key.SPRINT, in.sprint);
    }

    public void writeYaws(List<InputRow> rows, int startTick, double[] yaws, boolean freeStartYaw) {
        writeYaws(rows, startTick, yaws, freeStartYaw, (float) boxes.getYaw(startTick));
    }

    private void writeYaws(List<InputRow> rows, int startTick, double[] yaws, boolean freeStartYaw, float before) {
        if (freeStartYaw && yaws.length > 0) {
            float startYaw = (float) (yaws[0] + Angles.wholeTurns(before));
            if (startYaw != boxes.getYaw(startTick)) onStartYawChanged.accept(startYaw);
            InputRow first = rows.get(startTick);
            first.setYaw(first.isYawLocked() ? startYaw : 0f);
            writeYawRows(rows, startTick, yaws, 1, yaws[0]);
        } else {
            if (before != boxes.getYaw(startTick)) onStartYawChanged.accept(before);
            writeYawRows(rows, startTick, yaws, before);
        }
    }

    public static void writeYawRows(List<InputRow> rows, int startTick, double[] yaws, float startYaw) {
        writeYawRows(rows, startTick, yaws, 0, startYaw);
    }

    private static void writeYawRows(List<InputRow> rows, int startTick, double[] yaws, int from, double prevAbs) {
        for (int k = from; k < yaws.length && startTick + k < rows.size(); k++) {
            InputRow row = rows.get(startTick + k);
            double abs = yaws[k];
            if (row.isYawLocked()) {
                row.setYaw((float) abs);
            } else {
                double delta = abs - prevAbs;
                delta = Angles.wrapDelta(delta);
                row.setYaw((float) delta);
            }
            prevAbs = abs;
        }
    }

    private boolean startMoved(Vec3dCore start) {
        TickState s0 = boxes.getState(0);
        if (s0 == null || s0.position == null) return true;
        return Math.abs(start.x - s0.position.x) > 1.0e-9 || Math.abs(start.z - s0.position.z) > 1.0e-9;
    }

    /** Per-tick displacement tolerance. The modern model is bit-exact to the sim (a clean tick differs by
     *  exactly 0.0), so this only guards versions without a proven model; per-tick comparison localizes the
     *  offending tick. Tight enough to catch even soft (sprint-keeping) grazes. */
    private static final double APPLY_MATCH_TOL = 1.0e-9;

    /** The resim left the solved path, so the sim did something the collision-free model could not see
     *  (a wall hit, usually) and every outcome from that tick on is void. Publishes the message and its
     *  cause into the state; clears both when the resim matches the plan.
     *  X/Z only: the model's posY is not physical (never clamped onto a surface), so Y always drifts. */
    private void checkApplyDeviation(Plan p) {
        if (p.path != null) {
            for (int k = 1; k <= p.yaws.length; k++) {
                int t = p.startTick + k;
                if (t >= boxes.size()) break;
                TickState s = boxes.getState(t);
                TickState prev = boxes.getState(t - 1);
                if (s == null || prev == null) break;
                double dx = (s.position.x - prev.position.x) - (p.path.posX[k] - p.path.posX[k - 1]);
                double dz = (s.position.z - prev.position.z) - (p.path.posZ[k] - p.path.posZ[k - 1]);
                if (Math.abs(dx) <= APPLY_MATCH_TOL && Math.abs(dz) <= APPLY_MATCH_TOL) continue;
                publishDeviation(p.startTick, t);
                return;
            }
        }
        state.setApplyDeviation(null, null);
    }

    /** Ticks scanned back from the deviation for a SNEAK row: the slowdown lands a tick late and the
     *  forced-crouch pose can outlive the key by a few ticks. */
    private static final int SNEAK_DESYNC_LOOKBACK = 5;

    private void publishDeviation(int startTick, int t) {
        String head = "Sim left the solved path at T" + (t + 1);
        String tail = ". Re-solving from this run might fix it.";
        for (int i = startTick + 1; i <= t; i++) {
            TickState c = boxes.getState(i);
            if (c != null && c.wallCollision) {
                state.setApplyDeviation(head + ": it hit a wall the solve cannot see. Add a constraint to route around it.",
                        AngleSolverState.DeviationKind.WALL, t);
                return;
            }
        }
        List<InputRow> rows = inputs.getRows();
        for (int r = t; r >= Math.max(startTick, t - SNEAK_DESYNC_LOOKBACK); r--) {
            if (r < rows.size() && rows.get(r).isKeyActive(InputRow.Key.SNEAK)) {
                state.setApplyDeviation(head + ": the sneak at T" + (r + 1)
                        + " ran at a different position in the sampled run" + tail,
                        AngleSolverState.DeviationKind.SNEAK, t);
                return;
            }
        }
        state.setApplyDeviation(head + tail, AngleSolverState.DeviationKind.OTHER, t);
    }

    // ---- effective per-tick state (main thread, during snapshot) --------------

    private AngleSolverState.InputMode effInputs(int tick) {
        if (rowsAsTyped) return AngleSolverState.InputMode.KEEP;
        StateOverride ov = overrideAt(tick);
        if (ov != null && ov.overridesInputs()) return ov.getInputs();
        return state.getDefaultInputs();
    }

    private AngleSolverState.SprintMode effSprint(int tick) {
        if (rowsAsTyped) return AngleSolverState.SprintMode.DERIVE;
        StateOverride ov = overrideAt(tick);
        if (ov != null && ov.overridesSprint()) return ov.getSprint();
        return state.getDefaultSprint();
    }

    private Slipperiness effSlipperiness(int tick) {
        StateOverride ov = overrideAt(tick);
        if (ov != null && ov.overridesSlipperiness()) return ov.getSlipperiness();
        return state.getDefaultSlipperiness();
    }

    private Medium effMedium(int tick) {
        StateOverride ov = overrideAt(tick);
        if (ov != null && ov.overridesMedium()) return ov.getMedium();
        return Medium.NONE;
    }

    private boolean effDamage(int tick) {
        StateOverride ov = overrideAt(tick);
        return ov != null && ov.isDamage();
    }

    private FlowVector effFlow(int tick) {
        StateOverride ov = overrideAt(tick);
        return ov != null ? ov.getFlowVector() : FlowVector.NONE;
    }

    private FlowVector effEndFlow(int tick) {
        TickState startState = boxes.getState(tick);
        if (startState != null && startState.inWater) return FlowVector.NONE;
        StateOverride next = overrideAt(tick + 1);
        if (next != null && next.overridesFlow()) return next.getFlowVector();
        TickState endState = boxes.getState(tick + 1);
        return endState != null ? endState.flow : FlowVector.NONE;
    }

    private int effSoulsandCells(int tick) {
        StateOverride ov = overrideAt(tick);
        if (ov != null && ov.getMedium() == Medium.SOULSAND) return ov.getSoulsandCells();
        return 1;
    }

    /** Effective Speed amplifier at a tick: override added/removed over the TAS row's own amplifier. */
    private int effSpeedLevel(int tick, List<InputRow> rows) {
        return clientLevel(effPotionLevel(tick, Potion.SPEED, tick >= 0 && tick < rows.size() ? rows.get(tick).getSpeedAmplifier() : 0));
    }

    private int effSlownessLevel(int tick, List<InputRow> rows) {
        return clientLevel(effPotionLevel(tick, Potion.SLOWNESS, tick >= 0 && tick < rows.size() ? rows.get(tick).getSlownessAmplifier() : 0));
    }

    private int clientLevel(int level) {
        ExactJumpModel exact = exactModel();
        return MovementEffect.clientLevel(level, exact != null && exact.byteAmplifier());
    }

    private int effPotionLevel(int tick, Potion potion, int rowLevel) {
        StateOverride ov = overrideAt(tick);
        if (ov != null) {
            PotionDose added = ov.findAdded(potion);
            if (added != null) return added.level;
            if (ov.getRemoved().contains(potion)) return 0;
        }
        return rowLevel;
    }

    private StateOverride overrideAt(int tick) {
        TickConstraints tc = state.tickConstraintsOrNull(tick);
        return tc == null ? null : tc.getOverride();
    }

    // ---- constraint mapping (UI Constraint -> solver JumpConstraint) -----------

    private void addMapped(List<JumpConstraint> out, Constraint c, int absTick, int segTick, int numTicks, float seedYaw,
                           JumpPhysicsInputs phys) {
        String tag = (c.isVsDz() ? "dXvsdZ" : ConstraintText.fieldLabel(c)) + "@" + absTick;
        int startTick = absTick - segTick;
        switch (c.getField()) {
            case X:
                if (c.isRelative()) {
                    int refSeg = c.getRefTick() - startTick;
                    if (refSeg < 0 || refSeg > numTicks) break;
                    addRelative(out, JumpConstraint.Mode.X, segTick, refSeg, c, tag);
                } else {
                    addScalarOrRange(out, JumpConstraint.Mode.X, segTick, c, tag);
                }
                break;
            case Z:
                if (c.isRelative()) {
                    int refSeg = c.getRefTick() - startTick;
                    if (refSeg < 0 || refSeg > numTicks) break;
                    addRelative(out, JumpConstraint.Mode.Z, segTick, refSeg, c, tag);
                } else {
                    addScalarOrRange(out, JumpConstraint.Mode.Z, segTick, c, tag);
                }
                break;
            case F:
                if (segTick >= numTicks) break; // no facing for the post-final state
                if (!c.isRange() && c.getOp() == Constraint.Op.EQ && phys != null) {
                    addFacingCell(out, segTick, c.getValue(), tag, phys);
                    break;
                }
                addScalarOrRange(out, JumpConstraint.Mode.F, segTick, c, tag);
                break;
            case DX:
                if (segTick < 1) break; // velocity needs t-1
                addRelative(out, c.isVsOther() ? JumpConstraint.Mode.DXZ : JumpConstraint.Mode.X,
                        segTick, segTick - 1, c, tag);
                break;
            case DZ:
                if (segTick < 1) break;
                addRelative(out, c.isVsOther() ? JumpConstraint.Mode.DZX : JumpConstraint.Mode.Z,
                        segTick, segTick - 1, c, tag);
                break;
            case DF:
                if (segTick >= numTicks) break;
                if (segTick < 1) {
                    if (c.getOp() == Constraint.Op.EQ && !c.isRange() && phys != null) {
                        addFacingCell(out, 0, (double) seedYaw + c.getValue(), tag, phys);
                        break;
                    }
                    addSeamDeltaFacing(out, c, tag, seedYaw);
                    break;
                }
                addRelative(out, JumpConstraint.Mode.F, segTick, segTick - 1, c, tag);
                break;
            default:
                break;
        }
    }

    /** Scalar X/Z/F (one constraint) or a position range (a GE/LE pair). Single-tick, same-axis, additive. */
    private void addScalarOrRange(List<JumpConstraint> out, JumpConstraint.Mode mode, int t1, Constraint c, String tag) {
        if (c.isRange()) {
            out.add(new JumpConstraint(mode, t1, null, JumpConstraint.Op.PLUS, JumpConstraint.Cmp.GE, c.getLo(), tag + "lo"));
            out.add(new JumpConstraint(mode, t1, null, JumpConstraint.Op.PLUS, JumpConstraint.Cmp.LE, c.getHi(), tag + "hi"));
        } else if (c.getOp() == Constraint.Op.EQ) {
            // EQ as a +-MET_TOL corridor. A byte-exact equality to a typed target is unattainable on the
            // sine-bucket lattice, so a solver-side equality could never certify on the closed form nor
            // count as feasible for the polish (FEAS_TOL is 0), so EQ specs silently lost the fast path and
            // were never polished. The panel already reports EQ as met within MET_TOL, so enforce exactly
            // that band as two strict walls; the F-mode wrap in evaluate() keeps the corridor correct
            // across the +-180 seam.
            out.add(new JumpConstraint(mode, t1, null, JumpConstraint.Op.PLUS, JumpConstraint.Cmp.GE, c.getValue() - MET_TOL, tag + "eqLo"));
            out.add(new JumpConstraint(mode, t1, null, JumpConstraint.Op.PLUS, JumpConstraint.Cmp.LE, c.getValue() + MET_TOL, tag + "eqHi"));
        } else {
            out.add(new JumpConstraint(mode, t1, null, JumpConstraint.Op.PLUS, cmp(c.getOp()), c.getValue(), tag));
        }
    }

    /** Two-tick difference (dX/dZ/dXZ on positions, dF on facings, relative X/Z against a reference tick):
     *  v[t1]-v[t2] against a range (GE/LE pair), an equality (the same +-MET_TOL corridor as scalar
     *  fields, see addScalarOrRange), or a single comparison wall. */
    private void addRelative(List<JumpConstraint> out, JumpConstraint.Mode mode, int t1, int t2, Constraint c, String tag) {
        if (c.isRange()) {
            double lo = mode == JumpConstraint.Mode.F ? turnRangeLo(c) : c.getLo();
            double hi = mode == JumpConstraint.Mode.F ? turnRangeHi(c) : c.getHi();
            out.add(new JumpConstraint(mode, t1, t2, JumpConstraint.Op.MINUS, JumpConstraint.Cmp.GE, lo, tag + "lo"));
            out.add(new JumpConstraint(mode, t1, t2, JumpConstraint.Op.MINUS, JumpConstraint.Cmp.LE, hi, tag + "hi"));
        } else if (c.getOp() == Constraint.Op.EQ) {
            out.add(new JumpConstraint(mode, t1, t2, JumpConstraint.Op.MINUS, JumpConstraint.Cmp.GE, c.getValue() - MET_TOL, tag + "eqLo"));
            out.add(new JumpConstraint(mode, t1, t2, JumpConstraint.Op.MINUS, JumpConstraint.Cmp.LE, c.getValue() + MET_TOL, tag + "eqHi"));
        } else {
            out.add(new JumpConstraint(mode, t1, t2, JumpConstraint.Op.MINUS, cmp(c.getOp()), c.getValue(), tag));
        }
    }

    private void addFacingCell(List<JumpConstraint> out, int segTick, double targetDeg, String tag, JumpPhysicsInputs phys) {
        boolean modern = model instanceof ExactJumpModel && ((ExactJumpModel) model).modern();
        boolean sine262 = model instanceof ExactJumpModel && ((ExactJumpModel) model).sine262();
        boolean grounded = !Double.isNaN(phys.slipAt(segTick));
        boolean boostTick = !modern && grounded && phys.jumpAt(segTick) && phys.sprintAt(segTick);
        float[] cell = FacingLattice.jointCellInterval((float) targetDeg, modern, sine262, boostTick);
        double lo = cell[0];
        double hi = cell[1];
        out.add(new JumpConstraint(JumpConstraint.Mode.F, segTick, null, JumpConstraint.Op.PLUS, JumpConstraint.Cmp.GE, lo, tag + "eqLo", targetDeg));
        out.add(new JumpConstraint(JumpConstraint.Mode.F, segTick, null, JumpConstraint.Op.PLUS, JumpConstraint.Cmp.LE, hi, tag + "eqHi", targetDeg));
    }

    private void addSeamDeltaFacing(List<JumpConstraint> out, Constraint c, String tag, float seedYaw) {
        double base = seedYaw;
        if (c.isRange()) {
            out.add(new JumpConstraint(JumpConstraint.Mode.F, 0, null, JumpConstraint.Op.PLUS, JumpConstraint.Cmp.GE, base + turnRangeLo(c), tag + "lo"));
            out.add(new JumpConstraint(JumpConstraint.Mode.F, 0, null, JumpConstraint.Op.PLUS, JumpConstraint.Cmp.LE, base + turnRangeHi(c), tag + "hi"));
        } else if (c.getOp() == Constraint.Op.EQ) {
            out.add(new JumpConstraint(JumpConstraint.Mode.F, 0, null, JumpConstraint.Op.PLUS, JumpConstraint.Cmp.GE, base + c.getValue() - MET_TOL, tag + "eqLo"));
            out.add(new JumpConstraint(JumpConstraint.Mode.F, 0, null, JumpConstraint.Op.PLUS, JumpConstraint.Cmp.LE, base + c.getValue() + MET_TOL, tag + "eqHi"));
        } else {
            out.add(new JumpConstraint(JumpConstraint.Mode.F, 0, null, JumpConstraint.Op.PLUS, cmp(c.getOp()), base + c.getValue(), tag));
        }
    }

    static double turnRangeLo(Constraint c) {
        return Math.max(c.getLo(), c.getHi() - 180.0);
    }

    static double turnRangeHi(Constraint c) {
        return Math.min(c.getHi(), c.getLo() + 180.0);
    }

    private static JumpConstraint.Cmp cmp(Constraint.Op op) {
        switch (op) {
            case LT:
            case LE:
                return JumpConstraint.Cmp.LE;
            case EQ:
                return JumpConstraint.Cmp.EQ;
            default: // GT, GE
                return JumpConstraint.Cmp.GE;
        }
    }

    // ---- result panel (worker thread, from the Job snapshot) ------------------

    private SolveResult buildResult(Job job, double[] yaws, double[] gameFacings, ForwardPath path, boolean feasible) {
        int total = 0;
        int met = 0;
        List<SolveResult.Outcome> outs = new ArrayList<>();
        List<ConstraintAt> ordered = new ArrayList<>(job.uiConstraints);
        ordered.sort((a, b) -> Integer.compare(a.absTick, b.absTick));
        List<Integer> unmet = new ArrayList<>();
        float seedYaw = job.freeStartYaw && gameFacings.length > 0
                ? (float) gameFacings[0] : job.spec.asScenario().startYaw;
        for (ConstraintAt ca : ordered) {
            Double found = findValue(ca.c, ca.segTick, job.startTick, job.numTicks, gameFacings, path, seedYaw);
            if (found == null) continue; // unmappable, e.g. velocity on tick 0
            total++;
            boolean ok = satisfied(ca.c, found);
            if (ok) met++;
            else unmet.add(ca.absTick);
            outs.add(outcome(ca.c, ca.absTick, found, ok, objectiveSense(job.spec.objective, ca.c, ca.segTick)));
        }
        boolean success = feasible
                && JumpConstraintCompiler.compile(job.spec).maxViolation(gameFacings, path) <= FEAS_TOL;
        SolveResult r = new SolveResult(success, met, total, job.startTick + 1, job.landingTick + 1);
        r.getOutcomes().addAll(outs);
        for (int t : unmet) r.addUnmetTick(t);
        for (int k = 0; k < yaws.length; k++) {
            r.getYaws().add(new SolveResult.YawEntry(job.startTick + k + 1, yaws[k]));
        }
        return r;
    }

    /** The value a constraint is judged against. F reads the GAME facing (what the solver enforced and the
     *  sim runs), wrapped for display; the wrapped-abs plan yaw differs from it by float accumulation,
     *  which the strict wall gate would mis-report on a hugged facing wall. */
    private Double findValue(Constraint c, int segTick, int startTick, int numTicks, double[] gameFacings, ForwardPath path, float seedYaw) {
        Integer refSeg = null;
        if (c.isRelative()) {
            int r = c.getRefTick() - startTick;
            if (r < 0 || r > numTicks) return null;
            refSeg = r;
        }
        switch (c.getField()) {
            case X: return refSeg != null ? path.posX[segTick] - path.posX[refSeg] : path.posX[segTick];
            case Z: return refSeg != null ? path.posZ[segTick] - path.posZ[refSeg] : path.posZ[segTick];
            case Y: return simulatedY(startTick + segTick, refSeg != null ? startTick + refSeg : -1);
            case F: return segTick < numTicks ? Angles.wrap(gameFacings[segTick]) : null;
            case DX: return segTick >= 1
                    ? (c.isVsOther()
                    ? Math.abs(path.posX[segTick] - path.posX[segTick - 1])
                    - Math.abs(path.posZ[segTick] - path.posZ[segTick - 1])
                    : path.posX[segTick] - path.posX[segTick - 1]) : null;
            case DZ: return segTick >= 1
                    ? (c.isVsOther()
                    ? Math.abs(path.posZ[segTick] - path.posZ[segTick - 1])
                    - Math.abs(path.posX[segTick] - path.posX[segTick - 1])
                    : path.posZ[segTick] - path.posZ[segTick - 1]) : null;
            case DF:
                if (segTick >= numTicks) return null;
                return segTick >= 1
                        ? Angles.wrap(gameFacings[segTick] - gameFacings[segTick - 1])
                        : Angles.wrap(gameFacings[0] - seedYaw);
            default: return null;
        }
    }

    private Double simulatedY(int tick, int refTick) {
        TickState s = boxes.getState(tick);
        if (s == null) return null;
        if (refTick < 0) return s.position.y;
        TickState r = boxes.getState(refTick);
        return r == null ? null : s.position.y - r.position.y;
    }

    public static boolean satisfied(Constraint c, double found) {
        boolean angular = c.getField() == Constraint.Field.F || c.getField() == Constraint.Field.DF;
        if (c.isRange()) {
            double at = angular ? aroundRange(c, found) : found;
            boolean lo = c.isLoInclusive() ? at >= c.getLo() - FEAS_TOL : at > c.getLo() - FEAS_TOL;
            boolean hi = c.isHiInclusive() ? at <= c.getHi() + FEAS_TOL : at < c.getHi() + FEAS_TOL;
            return lo && hi;
        }
        double v = c.getValue();
        // Facings are angular: compare the wrapped difference so e.g. -179 satisfies a +179 target.
        double f = angular ? v + Angles.wrap(found - v) : found;
        // Walls (the inequalities) are gated strictly at FEAS_TOL, so "Solved" never counts a clip as met;
        // only the exact target (=) keeps MET_TOL, since a single facing/position bucket is never hit to the bit.
        switch (c.getOp()) {
            case GT: return f > v - FEAS_TOL;
            case GE: return f >= v - FEAS_TOL;
            case LT: return f < v + FEAS_TOL;
            case LE: return f <= v + FEAS_TOL;
            case EQ: return Math.abs(f - v) <= MET_TOL;
            default: return false;
        }
    }

    private static double aroundRange(Constraint c, double found) {
        double mid = 0.5 * (c.getLo() + c.getHi());
        return mid + Angles.wrap(found - mid);
    }

    private static Objective.Sense objectiveSense(Objective o, Constraint c, int segTick) {
        if (o.isCustomAngle() || !c.isRange() || segTick != o.tick) return null;
        JumpPhysicsInputs.Axis axis = c.getField() == Constraint.Field.X ? JumpPhysicsInputs.Axis.X
                : c.getField() == Constraint.Field.Z ? JumpPhysicsInputs.Axis.Z : null;
        return axis == o.axis ? o.sense : null;
    }

    private SolveResult.Outcome outcome(Constraint c, int absTick, double found, boolean met, Objective.Sense sense) {
        String field = ConstraintText.fieldLabel(c);
        String tickLabel = "T" + (absTick + 1);
        if (c.isRange()) {
            boolean angular = c.getField() == Constraint.Field.F || c.getField() == Constraint.Field.DF;
            double at = angular ? aroundRange(c, found) : found;
            double margin;
            if (sense == Objective.Sense.MAX) margin = found - c.getLo();
            else if (sense == Objective.Sense.MIN) margin = c.getHi() - found;
            else margin = Math.min(at - c.getLo(), c.getHi() - at);
            String marginStr = (margin >= 0 ? "+" : "") + ConstraintText.fixedStat(margin);
            return new SolveResult.Outcome(field, tickLabel, ConstraintText.chip(c), ConstraintText.fixedStat(found), marginStr, met);
        }
        double v = c.getValue();
        String relation = c.getOp().glyph + " " + (c.isVsDz() ? ConstraintText.chip(c) : ConstraintText.num(v));
        double diff = c.getField() == Constraint.Field.F || c.getField() == Constraint.Field.DF
                ? Angles.wrap(found - v) : (found - v);
        double margin;
        switch (c.getOp()) {
            case LT:
            case LE:
                margin = -diff;
                break;
            case EQ:
                margin = 0.0;
                break;
            default: // GT, GE
                margin = diff;
                break;
        }
        String marginStr = c.getOp() == Constraint.Op.EQ ? "" : (margin >= 0 ? "+" : "") + ConstraintText.fixedStat(margin);
        return new SolveResult.Outcome(field, tickLabel, relation, ConstraintText.fixedStat(found), marginStr, met);
    }

    // ---- helpers --------------------------------------------------------------

    private static int firstJumpTick(List<InputRow> rows, int startTick, int numTicks) {
        for (int k = 0; k < numTicks && startTick + k < rows.size(); k++) {
            if (rows.get(startTick + k).isKeyActive(InputRow.Key.JUMP)) return k;
        }
        return -1;
    }

    private static JumpPhysicsInputs.Axis axis(AngleSolverState.Axis a) {
        return a == AngleSolverState.Axis.X ? JumpPhysicsInputs.Axis.X : JumpPhysicsInputs.Axis.Z;
    }

    private static Objective.Sense sense(AngleSolverState.Goal g) {
        return g == AngleSolverState.Goal.MAX ? Objective.Sense.MAX : Objective.Sense.MIN;
    }
}
